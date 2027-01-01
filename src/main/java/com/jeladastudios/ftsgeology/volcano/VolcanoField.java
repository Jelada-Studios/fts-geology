// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import static com.jeladastudios.ftsgeology.util.SeedHash.hash;
import static com.jeladastudios.ftsgeology.util.SeedHash.mix;
import static com.jeladastudios.ftsgeology.util.SeedHash.rand01;

import com.jeladastudios.ftsgeology.worldgen.terrain.SiteWorld;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import org.apache.commons.lang3.mutable.MutableObject;
import java.util.function.Predicate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Where the large volcanoes stand.
 *
 * <p>Not a structure: a structure start reaches only eight chunks, and a large volcano's foot runs
 * 200 to 400 blocks out. So, like the hotspots, sites come from the world seed over a coarse grid,
 * and any chunk on any thread gets the same answer.</p>
 *
 * <p>A cell becomes a shield or caldera over a plume, a stratovolcano or now and then a caldera on a
 * subduction arc, and a fissure or a shield on a rift. It is refused on water, on ground too broken for it, and where a surface
 * structure is due, since that structure would be built inside the mountain. A shield or caldera turned down
 * for water or a structure is tried again on the ground around it, which the plume or arc covers as well.</p>
 */
public final class VolcanoField {

    private VolcanoField() {}

    /**
     * A planned large volcano.
     *
     * @param summitY      where the summit stands once built
     * @param reach        how far out it writes anything, apron included
     * @param edificeReach how far out the mountain itself goes; structures and later volcanoes keep
     *                     clear of this
     * @param roll         0..1, compared against the configured share each time it is asked, so a
     *                     change to the setting is not stuck behind the cache
     */
    public record Site(int x, int z, int baseY, int summitY, VolcanoType type, int magnitude,
                       long seed, int reach, int edificeReach, double roll, VolcanoSetting setting, double age) {
        public boolean chosen() {
            return GeyserConfig.LARGE_VOLCANOES.get() && roll < GeyserConfig.LARGE_VOLCANO_CHANCE.get()
                    && (!setting.ocean() || GeyserConfig.OCEAN_VOLCANOES.get());
        }

        /** How alive it is, from its seed and place alone; see {@link VolcanoActivity#of}. */
        public VolcanoActivity activity() {
            return VolcanoActivity.of(seed, x, z, type, setting);
        }

        /** The language key naming what this is: a stratovolcano, a shield island, an atoll. */
        public String kindKey() {
            String t = type.name().toLowerCase(java.util.Locale.ROOT);
            if (setting == VolcanoSetting.LAND && type == VolcanoType.STRATOVOLCANO && riftStrato(x, z)) return t + "_rift";
            return switch (setting) {
                case LAND -> t;
                case ISLAND -> t + "_island";
                default -> setting.name().toLowerCase(java.util.Locale.ROOT);
            };
        }
    }

    /**
     * A search result: the nearest chosen site or null, how many chosen sites the search passed, how many
     * of those were of each type, by {@link VolcanoType} ordinal, and how many candidates were turned
     * down, at type ordinal times {@link #REASONS} plus the reason; how many were in each setting; and how alive those
     * on land and live islands were.
     */
    public record Found(Site site, int count, int[] byType, int[] refused, int[] bySetting, int[] byActivity,
                        int ringsSearched) {}

    /**
     * A search's view of itself: whether it should give up, word of each ring of cells worked out, and a wait before each
     * cell while the game has fallen behind.
     */
    public interface Watch {
        boolean stopped();

        void ring(int done, int of);

        default void pace() {}
    }

    /**
     * The search this thread is working out cells for, if any: its probes are then read one by one, not side by side,
     * and before each the search may wait for the game.
     */
    private static final class Searching {
        boolean on;
        Watch watch;
        /** Whether the cell is only guessed at, no river asked about ({@link #guess}). */
        boolean guess;
    }

    private static final ThreadLocal<Searching> SEARCHING = ThreadLocal.withInitial(Searching::new);

    static boolean searching() {
        return SEARCHING.get().on;
    }

    /** Whether this thread only guesses at a cell, and so must not ask about a river. */
    static boolean guessing() {
        return SEARCHING.get().guess;
    }

    /**
     * Where a cell's volcano would stand if the land had no rivers, or null: nearly all of a cell's time goes into the
     * rivers its probes are cut by, and few volcanoes are moved or turned down by one, so a search can ask every cell
     * round this and work out only the promising ones. Never kept, and never an answer by itself.
     */
    private static Site guess(SiteWorld world, int cx, int cz, Watch watch) {
        Searching flag = SEARCHING.get();
        boolean was = flag.on, wasGuess = flag.guess;
        Watch wasWatch = flag.watch;
        flag.on = true;
        flag.guess = true;
        flag.watch = watch;
        try {
            return evaluate(world, cx, cz).site();
        } finally {
            flag.on = was;
            flag.guess = wasGuess;
            flag.watch = wasWatch;
        }
    }

    /**
     * Before a probe of a search's cell: a cell reads seventeen of them and takes seconds, so waiting only between cells
     * let a search run on through the half minute the server stood waiting for a chunk (round 204).
     */
    private static void paceSearch() {
        Searching s = SEARCHING.get();
        if (s.watch != null) s.watch.pace();
    }

    /** Thrown from {@link Watch#pace} to leave a cell half worked out: nothing of it is kept, and it can be asked for again. */
    public static final class GivenUp extends RuntimeException {
        public GivenUp() {
            super("search given up", null, false, false);
        }
    }

    /** {@link #paceSearch}, for the longer questions of a cell's check ({@link SiteCheck}). */
    static void pace() {
        paceSearch();
    }

    /** Why a candidate was turned down: water under it, broken ground, a structure due, anything else. */
    public static final int WATER = 0, RELIEF = 1, STRUCTURE = 2, OTHER = 3, REASONS = 4;

    /** A worked-out cell: its volcano, if any, and the candidates turned down on the way. */
    private record Cell(Site site, int[] refused) {}

    /** A cell the asking thread may not work out, read meanwhile: no volcano. */
    private static final Cell UNKNOWN = new Cell(null, new int[VolcanoType.values().length * REASONS]);

    /** One structure set's possible start chunk, whose answer is kept while a cell is worked out. */
    record StructureKey(int set, long chunk) {}

    /** Edge of a grid cell. Each cell holds at most one volcano. */
    static final int CELL_BASE = 2560;
    /**
     * How far a centre keeps from its cell's edge. Twice this is more than the widest footprint, so two
     * large volcanoes can never overlap and a chunk only has to ask the cells around its own.
     */
    private static final int MARGIN_BASE = 620;
    /** Points tried per cell on a plate boundary, which is a narrow thing to land on. */
    static final int TRIES = 12;
    /** How active the boundary has to be. The arc and the rift proper, not their faint outer edge. */
    static final double MIN_STRESS = 0.4;
    /** How far a plume's centre may be pulled to fit its cell: the dome is still strong there. */
    private static final int PLUME_PULL_BASE = 420;
    /** Ground tried around a refused shield or caldera: four bearings at half its foot, at the foot, and half as far again. */
    static final int SHIFTS = 12;

    /**
     * The cell, its margin and the plume pull in this world: the base sizes times the horizontal scale, since a
     * large volcano is built that much bigger ({@link VolcanoPlan#largeScale}) and the margin has to keep clear of it.
     */
    public static int cell() { return (int) Math.round(CELL_BASE * com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().horizontal()); }
    static int margin() { return (int) Math.round(MARGIN_BASE * com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().horizontal()); }
    static int plumePull() { return (int) Math.round(PLUME_PULL_BASE * com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().horizontal()); }

    private static final Map<Long, CompletableFuture<Cell>> CACHE = new ConcurrentHashMap<>();

    /** The chosen large volcanoes whose footprint reaches into this chunk. */
    public static List<Site> sitesTouching(ServerLevel level, ChunkPos cp) {
        List<Site> out = new ArrayList<>(1);
        int cx0 = Math.floorDiv(cp.getMiddleBlockX(), cell()), cz0 = Math.floorDiv(cp.getMiddleBlockZ(), cell());
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s == null || !s.chosen()) continue;
                // The chunk's nearest point to the centre, so a chunk the rim only clips still counts.
                long dx = Mth.clamp(s.x(), cp.getMinBlockX(), cp.getMaxBlockX()) - s.x();
                long dz = Mth.clamp(s.z(), cp.getMinBlockZ(), cp.getMaxBlockZ()) - s.z();
                if (dx * dx + dz * dz <= (long) (s.reach() + 1) * (s.reach() + 1)) out.add(s);
            }
        }
        return out;
    }

    /**
     * The chosen large volcanoes of the cells {@link #sitesTouching} reads for this chunk, however far their footprint
     * reaches: for what lies round a mountain past its foot (the ash beds, AshBeds). The same cells, so no cell is
     * worked out that the chunk's own volcanoes did not already ask for.
     */
    public static List<Site> sitesAround(ServerLevel level, ChunkPos cp) {
        List<Site> out = new ArrayList<>(2);
        int cx0 = Math.floorDiv(cp.getMiddleBlockX(), cell()), cz0 = Math.floorDiv(cp.getMiddleBlockZ(), cell());
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s != null && s.chosen()) out.add(s);
            }
        }
        return out;
    }

    /** Every chosen large volcano among the cells round this column (the nine cells, as {@link #nearestLarge} reads). */
    public static List<Site> largeAround(ServerLevel level, int x, int z) {
        int cx0 = Math.floorDiv(x, cell()), cz0 = Math.floorDiv(z, cell());
        List<Site> out = new ArrayList<>(2);
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s != null && s.chosen()) out.add(s);
            }
        }
        return out;
    }

    /** The chosen large volcano nearest this column among the cells round it, or null. */
    public static Site nearestLarge(ServerLevel level, int x, int z) {
        int cx0 = Math.floorDiv(x, cell()), cz0 = Math.floorDiv(z, cell());
        Site best = null;
        double bestD = Double.MAX_VALUE;
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s == null || !s.chosen()) continue;
                double d = Math.hypot(x - s.x(), z - s.z());
                if (d < bestD) { bestD = d; best = s; }
            }
        }
        return best;
    }

    /** Radius of a foot spring cluster: the springs of one group lie within this of its centre. */
    public static final int FOOT_CLUSTER_R = 30;

    /**
     * How far this column is from the nearest spring cluster at the foot of a chosen large land volcano, in blocks;
     * huge where there is none. A big mountain's springs come up in a few groups on the fan below its slopes
     * (Beppu, Hakone, Kusatsu): three centres a third of a circle apart, set from the site's seed on the apron,
     * between a bit over half its reach and nine tenths of it. The chunk pass fills each group as the ground loads.
     */
    public static double footCluster(ServerLevel level, int x, int z) {
        int cx0 = Math.floorDiv(x, cell()), cz0 = Math.floorDiv(z, cell());
        double best = Double.MAX_VALUE;
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s == null || !s.chosen() || s.setting() != VolcanoSetting.LAND || s.type() == VolcanoType.CALDERA) continue;
                double a0 = rand01(mix(s.seed() ^ 0x5F00D5L)) * Math.PI * 2;
                for (int k = 0; k < 3; k++) {
                    long h = mix(s.seed() ^ (0xC1A5L + k * 0x9E37L));
                    double a = a0 + k * Math.PI * 2 / 3 + (rand01(h) - 0.5) * Math.PI / 3;
                    // On the apron itself, the fan below the slopes, not out in the country past it.
                    double r = s.reach() * 0.55 + rand01(mix(h)) * (s.reach() * 0.35);
                    best = Math.min(best, Math.hypot(x - (s.x() + Math.cos(a) * r), z - (s.z() + Math.sin(a) * r)));
                }
            }
        }
        return best;
    }

    /** Whether an ocean monument is due within {@code radius} blocks, its chunks made or not. Off the server thread. */
    public static boolean monumentDue(ServerLevel level, int x, int z, int radius) {
        SiteWorld world = SiteWorld.of(level);
        return SiteCheck.structureInTheWay(world, world.getGenerator(), world.randomState(), x, z, radius, new java.util.HashMap<>(), true);
    }

    /** True when a chosen large volcano's mountain stands within {@code margin} blocks of here. */
    public static boolean nearLarge(ServerLevel level, int x, int z, int margin) {
        return largeMargin(level, x, z) <= margin;
    }

    /**
     * How far outside the nearest chosen large volcano's mountain this column lies, in blocks: negative inside it,
     * huge where there is none. Cheap enough to ask for every column, so ground painted round a volcano can fade
     * out along its circle instead of stopping on a chunk edge.
     */
    public static double largeMargin(ServerLevel level, int x, int z) {
        int cx0 = Math.floorDiv(x, cell()), cz0 = Math.floorDiv(z, cell());
        double best = Double.MAX_VALUE;
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s == null || !s.chosen()) continue;
                best = Math.min(best, Math.hypot(x - s.x(), z - s.z()) - s.reach());
            }
        }
        return best;
    }

    /**
     * How far outside the nearest chosen large volcano's body this column lies, apron not counted: negative on
     * the mountain itself, huge where there is none. Springs are kept off the body and let onto the apron.
     */
    public static double bodyMargin(ServerLevel level, int x, int z) {
        int cx0 = Math.floorDiv(x, cell()), cz0 = Math.floorDiv(z, cell());
        double best = Double.MAX_VALUE;
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s == null || !s.chosen()) continue;
                best = Math.min(best, Math.hypot(x - s.x(), z - s.z()) - s.edificeReach());
            }
        }
        return best;
    }

    /**
     * How far up the nearest chosen large volcano's body this column lies, as a share of the body's reach: 0 at the
     * centre, 1 at its foot, more outside it, huge where there is none.
     */
    public static double bodyShare(ServerLevel level, int x, int z) {
        int cx0 = Math.floorDiv(x, cell()), cz0 = Math.floorDiv(z, cell());
        double best = Double.MAX_VALUE;
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s == null || !s.chosen() || s.edificeReach() <= 0) continue;
                best = Math.min(best, Math.hypot(x - s.x(), z - s.z()) / s.edificeReach());
            }
        }
        return best;
    }

    /** The chosen large volcanoes whose mountain reaches into this box of blocks. */
    public static List<Site> sitesInBox(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        return sites(level, minX, minZ, maxX, maxZ, false);
    }

    /**
     * The same for the mountains whose skirt may reach the box (VOLCANO_SKIRTS): out to the last column the chunks lay
     * anything on, not to the cone's foot alone. In an older world the foot, as ever: the half steps stopped along a
     * straight line where the box round the foot ended, and the far view's skirts with them.
     */
    public static List<Site> skirtsInBox(ServerLevel level, int minX, int minZ, int maxX, int maxZ) {
        return sites(level, minX, minZ, maxX, maxZ, com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.VOLCANO_SKIRTS));
    }

    private static List<Site> sites(ServerLevel level, int minX, int minZ, int maxX, int maxZ, boolean skirts) {
        List<Site> out = new ArrayList<>(1);
        for (int cx = Math.floorDiv(minX, cell()) - 1; cx <= Math.floorDiv(maxX, cell()) + 1; cx++) {
            for (int cz = Math.floorDiv(minZ, cell()) - 1; cz <= Math.floorDiv(maxZ, cell()) + 1; cz++) {
                Site s = site(level, cx, cz);
                if (s == null || !s.chosen()) continue;
                int r = skirts ? Math.max(s.reach(), s.edificeReach()) : s.edificeReach();
                if (s.x() + r < minX || s.x() - r > maxX || s.z() + r < minZ || s.z() - r > maxZ) continue;
                out.add(s);
            }
        }
        return out;
    }

    /**
     * True on the upper half of a chosen large volcano's body, its summit and crater with it; never on a caldera's
     * floor, which is a basin. Where the mountain's cells are not worked out yet it reads as no mountain.
     */
    public static boolean onUpperBody(ServerLevel level, int x, int z) {
        return bodyMargin(level, x, z) < 0 && bodyShare(level, x, z) < 0.5 && !onCalderaFloor(level, x, z);
    }

    /** True on the floor of a chosen large caldera, where hot ground and springs belong. */
    public static boolean onCalderaFloor(ServerLevel level, int x, int z) {
        int cx0 = Math.floorDiv(x, cell()), cz0 = Math.floorDiv(z, cell());
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s == null || !s.chosen() || s.type() != VolcanoType.CALDERA) continue;
                // Well inside the ring fault, clear of the inner wall at any bearing.
                if (Math.hypot(x - s.x(), z - s.z()) < s.edificeReach() * 0.3) return true;
            }
        }
        return false;
    }

    /**
     * The site centred exactly on this column, or null. Chosen or not: a volcano whose body was
     * generated before the setting changed still deserves its summit.
     */
    public static Site siteAt(ServerLevel level, int x, int z) {
        Site s = site(level, Math.floorDiv(x, cell()), Math.floorDiv(z, cell()));
        return s != null && s.x() == x && s.z() == z ? s : null;
    }

    /**
     * The chosen site nearest to a point within {@code rings} cells, of one type or of any when
     * {@code only} is null. Safe off the server thread.
     */
    public static Found nearest(ServerLevel level, int x, int z, int rings, VolcanoType only) {
        return nearest(level, x, z, rings, only, null);
    }

    /** {@link #nearest}, also limited to one setting when {@code onlySetting} is not null. */
    public static Found nearest(ServerLevel level, int x, int z, int rings, VolcanoType only,
                                VolcanoSetting onlySetting) {
        return nearest(level, x, z, rings, only, onlySetting, null);
    }

    /**
     * {@link #nearest}, also limited to one activity when {@code onlyActivity} is not null. An activity is asked of
     * volcanoes on land and live islands, where it shows; an old island is extinct by what it is.
     */
    public static Found nearest(ServerLevel level, int x, int z, int rings, VolcanoType only,
                                VolcanoSetting onlySetting, VolcanoActivity onlyActivity) {
        return nearest(level, x, z, rings, only, onlySetting, onlyActivity, null);
    }

    /**
     * {@link #nearest}, ring by ring out from the point's own cell, stopping once no cell further out can hold a site
     * nearer than the one found. A ring of cells is worked out on the search's own threads, so a search never holds up
     * the game's workers, and the watch hears of each ring and can call the search off: then the answer is null.
     *
     * <p>The answer is the one the whole square would give. The counts are of the rings searched: all of them when
     * nothing was found near.</p>
     */
    public static Found nearest(ServerLevel level, int x, int z, int rings, VolcanoType only,
                                VolcanoSetting onlySetting, VolcanoActivity onlyActivity, Watch watch) {
        int size = cell();
        int cx0 = Math.floorDiv(x, size), cz0 = Math.floorDiv(z, size);
        Site best = null;
        double bestD = Double.MAX_VALUE;
        int count = 0;
        int[] byType = new int[VolcanoType.values().length];
        int[] bySetting = new int[VolcanoSetting.values().length];
        int[] byActivity = new int[VolcanoActivity.values().length];
        int[] refused = new int[VolcanoType.values().length * REASONS];
        // A cell is slow to work out the first time and needs no other, so off the server thread a search spreads them
        // over its two threads. Over the game's own workers, all of them on a small server, the chunks the players
        // waited for queued behind it, and the game seemed to stop for minutes. A cell's probes are read one by one on
        // a search's thread (SiteCheck): side by side, on a four-core server, the search took two of the cores, and
        // the server, held up for a chunk the workers were slow with, stood still for half a minute (round 204).
        int workers = level.getServer().isSameThread() || Runtime.getRuntime().availableProcessors() <= 4 ? 1 : 2;
        int searched = 0;
        for (int r = 0; r <= rings; r++) {
            int[] ring = ring(r);
            int n = ring.length / 2;
            Cell[] cells = new Cell[n];
            CompletableFuture<?>[] parts = new CompletableFuture<?>[workers];
            for (int w = 0; w < workers; w++) {
                int first = w;
                Runnable part = () -> {
                    Searching flag = SEARCHING.get();
                    boolean was = flag.on;
                    Watch wasWatch = flag.watch;
                    flag.on = true;
                    flag.watch = watch;
                    try {
                        for (int i = first; i < n; i += workers) {
                            if (watch != null) {
                                watch.pace();
                                if (watch.stopped()) return;
                            }
                            cells[i] = cell(level, cx0 + ring[2 * i], cz0 + ring[2 * i + 1]);
                        }
                    } finally {
                        flag.on = was;
                        flag.watch = wasWatch;
                    }
                };
                parts[w] = w == workers - 1 ? run(part) : CompletableFuture.runAsync(part, SEARCH_CELLS);
            }
            CompletableFuture.allOf(parts).join();
            if (watch != null && watch.stopped()) return null;
            for (Cell cell : cells) {
                for (int i = 0; i < refused.length; i++) refused[i] += cell.refused()[i];
                Site s = cell.site();
                if (s == null || !s.chosen()) continue;
                count++;
                byType[s.type().ordinal()]++;
                bySetting[s.setting().ordinal()]++;
                if (s.setting() == VolcanoSetting.LAND || s.setting() == VolcanoSetting.ISLAND) byActivity[s.activity().ordinal()]++;
                if (only != null && s.type() != only) continue;
                if (onlySetting != null && s.setting() != onlySetting) continue;
                if (onlyActivity != null && (s.activity() != onlyActivity
                        || (s.setting() != VolcanoSetting.LAND && s.setting() != VolcanoSetting.ISLAND))) continue;
                double d = Math.hypot(x - s.x(), z - s.z());
                if (d < bestD) { bestD = d; best = s; }
            }
            searched = r;
            if (watch != null) watch.ring(r, rings);
            // Every cell further out lies past this ring's square, and its site at least a margin inside it.
            double beyond = Math.min(Math.min(x - (cx0 - r) * (double) size, (cx0 + r + 1) * (double) size - x),
                    Math.min(z - (cz0 - r) * (double) size, (cz0 + r + 1) * (double) size - z)) + margin();
            if (best != null && bestD <= beyond) break;
        }
        return new Found(best, count, byType, refused, bySetting, byActivity, searched);
    }

    /**
     * The chosen large volcano of a cell, or null, for a world with no level yet (the map on the world creation screen):
     * worked out on the asking thread, its probes one by one, the watch asked before each. Not for a running level, whose
     * server thread has its own rules ({@link #cell}).
     */
    public static Site siteOf(SiteWorld world, int cx, int cz, Watch watch) {
        Cell c = watched(world, cx, cz, watch, true);
        return c.site() != null && c.site().chosen() ? c.site() : null;
    }

    private static Cell watched(SiteWorld world, int cx, int cz, Watch watch, boolean oneByOne) {
        Searching flag = SEARCHING.get();
        boolean was = flag.on;
        Watch wasWatch = flag.watch;
        flag.on = oneByOne;
        flag.watch = watch;
        try {
            long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
            return joined(world, cx, cz, key, CACHE.get(key));
        } finally {
            flag.on = was;
            flag.watch = wasWatch;
        }
    }

    /**
     * How near a point a cell's volcano could stand at the least, in blocks: a site keeps a margin off its cell's edges.
     */
    static double nearestPossible(int cx, int cz, int x, int z) {
        double size = cell(), in = margin();
        double dx = Math.max(0, Math.max(cx * size + in - x, x - ((cx + 1) * size - in)));
        double dz = Math.max(0, Math.max(cz * size + in - z, z - ((cz + 1) * size - in)));
        return Math.hypot(dx, dz);
    }

    /**
     * How many promising cells a start place search works out at once, and how long after the nearer one a farther one is
     * begun, milliseconds: the nearest has the processor to itself first.
     */
    private static final int AT_ONCE = 3, STAGGER_MS = 2_500;

    /**
     * The nearest large land volcano to a new world's middle, for its start place, while nothing else is being made. The
     * cells within {@code rings} of the point's own are guessed at first ({@link #guess}), all together on threads of the
     * search's own; the promising ones are then worked out in full, the nearest first and a few more beside it, until none
     * left could be nearer than the best found. Past {@code soft} (nanoTime) the best found so far is taken; with none by
     * then the first to come is waited for, until {@code last}: the new world needs that cell for the chunks round its
     * spawn anyhow. What is left open is given up; the cells worked out are kept, and are the ones the
     * chunks read.
     */
    public static Site nearestOnLand(SiteWorld world, int x, int z, int rings, long soft, long last) {
        long began = System.nanoTime();
        int size = cell(), cx0 = Math.floorDiv(x, size), cz0 = Math.floorDiv(z, size);
        List<int[]> cells = new ArrayList<>();
        for (int i = -rings; i <= rings; i++) for (int j = -rings; j <= rings; j++) cells.add(new int[] {cx0 + i, cz0 + j});
        cells.sort(java.util.Comparator.comparingDouble(c -> nearestPossible(c[0], c[1], x, z)));
        int threads = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors() - 2));
        var pool = java.util.concurrent.Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "FTs Geology start place");
            t.setDaemon(true);
            return t;
        });
        List<Try> open = new ArrayList<>();
        try {
            for (int[] c : cells) {
                Try t = new Try(c[0], c[1]);
                t.answer = pool.submit(() -> guess(world, c[0], c[1], t));
                open.add(t);
            }
            List<Try> tries = new ArrayList<>();
            for (Try t : open) {
                Site s = answer(t, last);
                if (s == null || !s.chosen() || s.setting() != VolcanoSetting.LAND) continue;
                t.far = Math.hypot(x - s.x(), z - s.z());
                tries.add(t);
            }
            tries.sort(java.util.Comparator.comparingDouble(t -> t.far));
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("Start place: {} of {} volcano cells promising after {} ms",
                    tries.size(), cells.size(), (System.nanoTime() - began) / 1_000_000);
            long tried = System.nanoTime();
            while (true) {
                Site best = null;
                double bestD = Double.MAX_VALUE;
                for (Try t : tries) {
                    if (!t.begun || !t.answer.isDone()) continue;
                    Site s = answer(t, 0);
                    if (s == null || !s.chosen() || s.setting() != VolcanoSetting.LAND) continue;
                    double d = Math.hypot(x - s.x(), z - s.z());
                    if (d < bestD) {
                        bestD = d;
                        best = s;
                    }
                }
                int running = 0;
                for (Try t : tries) {
                    if (t.far >= bestD || running == AT_ONCE) break;
                    if (t.begun && t.answer.isDone()) continue;
                    running++;
                    if (t.begun || running > 1 && System.nanoTime() - tried < (running - 1) * STAGGER_MS * 1_000_000L) continue;
                    t.begun = true;
                    t.answer = pool.submit(() -> watched(world, t.cx, t.cz, t, false).site());
                }
                long now = System.nanoTime();
                if (running == 0 || now >= (best != null ? soft : last)) return best;
                Thread.sleep(10);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            for (Try t : open) t.over = true;
            pool.shutdown();
        }
    }

    /** A cell a start place search is trying, and the word to leave it. */
    private static final class Try implements Watch {
        final int cx, cz;
        java.util.concurrent.Future<Site> answer;
        double far;
        boolean begun;
        volatile boolean over;

        Try(int cx, int cz) {
            this.cx = cx;
            this.cz = cz;
        }

        @Override
        public boolean stopped() {
            return over;
        }

        @Override
        public void ring(int done, int of) {}

        @Override
        public void pace() {
            if (over) throw new GivenUp();
        }
    }

    /** A try's answer, or null where it has none or is not done by {@code until} (nanoTime). */
    private static Site answer(Try t, long until) throws InterruptedException {
        try {
            return t.answer.get(Math.max(0, until - System.nanoTime()), java.util.concurrent.TimeUnit.NANOSECONDS);
        } catch (java.util.concurrent.TimeoutException e) {
            return null;
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable why = e.getCause() instanceof java.util.concurrent.CompletionException c && c.getCause() != null ? c.getCause() : e.getCause();
            if (!(why instanceof GivenUp)) {
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("Start place: a volcano cell could not be worked out ({})", why.toString());
            }
            return null;
        }
    }

    /** Whether no volcano of a cell, wherever in it, could reach within {@code past} blocks of a column. */
    public static boolean tooFar(int cx, int cz, int x, int z, int past) {
        return nearestPossible(cx, cz, x, z) > margin() + past;
    }

    /**
     * The chosen large volcanoes whose reach could come within {@code past} blocks of a column: {@link #largeAround}
     * without the cells no volcano of which stands near enough, which are slow to work out for nothing. A site's reach
     * is less than the margin it keeps from its cell's edge.
     */
    public static List<Site> largeWithin(ServerLevel level, int x, int z, int past) {
        List<Site> out = new ArrayList<>(2);
        int cx0 = Math.floorDiv(x, cell()), cz0 = Math.floorDiv(z, cell());
        for (int ox = -1; ox <= 1; ox++) {
            for (int oz = -1; oz <= 1; oz++) {
                if (tooFar(cx0 + ox, cz0 + oz, x, z, past)) continue;
                Site s = site(level, cx0 + ox, cz0 + oz);
                if (s != null && s.chosen()) out.add(s);
            }
        }
        return out;
    }

    /** The cell offsets at a ring's square, x and z in turn; ring 0 is the cell itself. */
    private static int[] ring(int r) {
        if (r == 0) return new int[] {0, 0};
        int[] out = new int[16 * r];
        int k = 0;
        for (int i = -r; i < r; i++) {
            out[k++] = i;      out[k++] = -r;
            out[k++] = r;      out[k++] = i;
            out[k++] = -i;     out[k++] = r;
            out[k++] = -r;     out[k++] = -i;
        }
        return out;
    }

    private static CompletableFuture<?> run(Runnable part) {
        part.run();
        return CompletableFuture.completedFuture(null);
    }

    /** The second thread a search works its cells out on; the first is the search's own. */
    private static final java.util.concurrent.ExecutorService SEARCH_CELLS =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "FTs Geology volcano search");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });

    public static void clearCache() {
        CACHE.clear();
        COAST_LAND.clear();
        ConeGround.clear();
    }

    /** Per island, {@link OceanEdifice.Isle#coastLand}: the generator is asked once, not once a chunk. */
    private static final Map<Long, Long> COAST_LAND = new java.util.concurrent.ConcurrentHashMap<>();

    /** Where the generator's own land meets an island's coast, a bit a bearing; see {@link OceanEdifice#landAtCoast}. */
    public static long coastLand(ServerLevel level, VolcanoPlan.Ctx c) {
        if (c.isle == null || c.isle.setting == VolcanoSetting.GUYOT) return 0L;
        long key = ((long) c.x << 32) ^ (c.z & 0xFFFFFFFFL);
        Long hit = COAST_LAND.get(key);
        if (hit != null) return hit;
        // Read on the relief world's server thread (a summit finished there), the ground is blunt: used, not kept.
        boolean blunt = com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntInRelief();
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        RandomState rs = level.getChunkSource().randomState();
        int sea = gen.getSeaLevel();
        long bits = 0L;
        for (int i = 0; i < OceanEdifice.COAST_BEARINGS; i++) {
            double a = Math.PI * 2 * i / OceanEdifice.COAST_BEARINGS;
            double r = OceanEdifice.coastAt(c, a) + 4;
            int px = c.x + (int) Math.round(Math.cos(a) * r), pz = c.z + (int) Math.round(Math.sin(a) * r);
            int[] hs = heights(gen, px, pz, level, rs);
            int surface = hs[0], floor = hs[1];
            if (surface <= floor || floor >= sea) bits |= 1L << i;
        }
        if (!blunt) COAST_LAND.put(key, bits);
        return bits;
    }

    private static Site site(ServerLevel level, int cx, int cz) {
        return cell(level, cx, cz).site();
    }

    /** How far into the relief world's arc or graben a column has to lie for its volcanoes (the kernel, 0 to 1). */
    private static final double BELT_ON = 0.45;

    /**
     * Which boundary's volcanoes may stand at a column, or null: a subduction zone's on its arc, which stands on the
     * plate that rides over, back from the trench (the plate going under has none); a rift's in its graben; a
     * transform's nowhere. In the relief world by that world's own arc and graben fields: it raises its arcs
     * kilometres behind the trench and lays its rifts wider than the plate model's fault zone, and sited by the fault
     * zone the volcanoes stood at the trench's foot, in front of the range, while the range itself had none. The
     * fields alone say, not the sample's own boundary: two and a half kilometres behind the trench the nearest
     * boundary is often another one. Elsewhere by the plate sample, as before.
     */
    /**
     * The band a rift's stratovolcanoes stand in, blocks from its axis (times the world's horizontal scale): on the
     * shoulder, past the graben's walls, as Kilimanjaro and Mount Kenya stand beside the East African rift.
     */
    static final double RIFT_SHOULDER_MIN = 760.0, RIFT_SHOULDER_MAX = 1500.0;
    /** How far a rift stratovolcano's apron keeps from the rift's axis, blocks: past the trough's heat (TROUGH_FAR 150). */
    static final double RIFT_AXIS_CLEAR = 174.0;
    /** The chance a try on a rift's shoulder is a stratovolcano (one per cell at most). */
    static final double RIFT_STRATO_TRY = 0.12;

    /**
     * Whether a large stratovolcano planned at this point is a rift's (RIFT_STRATO): a relief world's own belts, no arc
     * or graben under it (an arc's volcano stands where the arc is), and a rift's shoulder band, with the rift still
     * there (not past a junction where it fades). A pure function of the place, so the plan, its activity, its footprint
     * and the far view all agree on it.
     */
    public static boolean riftStrato(int x, int z) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RIFT_STRATO)
                || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) return false;
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.graben(x, z) >= BELT_ON
                || com.jeladastudios.ftsgeology.worldgen.relief.Relief.arc(x, z) >= BELT_ON) return false;
        PlateSample r = com.jeladastudios.ftsgeology.worldgen.relief.Relief.rift(x, z);
        if (r == null || r.beyond() > 0) return false;
        double h = com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().horizontal();
        double d = r.faultDistance();
        return d >= RIFT_SHOULDER_MIN * h && d <= RIFT_SHOULDER_MAX * h;
    }

    static FaultType beltAt(PlateSample s, int x, int z) {
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) {
            if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.graben(x, z) >= BELT_ON) return FaultType.DIVERGENT;
            if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.arc(x, z) >= BELT_ON) return FaultType.CONVERGENT_SUBDUCTION;
            return null;
        }
        if (s.stress() < MIN_STRESS) return null;
        if (s.faultType() == FaultType.CONVERGENT_SUBDUCTION
                && !s.onArc(com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().faultWidth())) return null;
        return s.faultType();
    }

    /**
     * The generator's surface and sea floor at a column in one pass, {@code {surface, floor}}: the same numbers
     * {@code getBaseHeight} gives for WORLD_SURFACE_WG and OCEAN_FLOOR_WG. Each of those walks the noise column from
     * the top and stops at its own block, so asked separately the column is walked twice; here it is walked once, to
     * the sea floor, and the surface is picked out of what was walked. The noise generator's walk is opened by
     * META-INF/accesstransformer.cfg; any other generator is asked twice, as before.
     */
    static int[] heights(ChunkGenerator gen, int x, int z, LevelHeightAccessor level, RandomState rs) {
        paceSearch();
        // The relief generator's noise column has no sea in it (its fill lays the sea from the ground, with no aquifer):
        // walked, the sea floor came out as dry land, and a land volcano was sited under a hundred blocks of water.
        if (gen instanceof NoiseBasedChunkGenerator noise
                && !(gen instanceof com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator)) {
            MutableObject<NoiseColumn> column = new MutableObject<>();
            int floor = noise.iterateNoiseColumn(level, rs, x, z, column, Heightmap.Types.OCEAN_FLOOR_WG.isOpaque())
                    .orElse(level.getMinBuildHeight());
            int surface = level.getMinBuildHeight();
            NoiseColumn col = column.getValue();
            if (col != null) {
                Predicate<net.minecraft.world.level.block.state.BlockState> notAir = Heightmap.Types.WORLD_SURFACE_WG.isOpaque();
                // Filled from the top down to the block the walk stopped at; nothing below it was read.
                for (int y = level.getMaxBuildHeight() - 1; y >= floor - 1 && y >= level.getMinBuildHeight(); y--) {
                    if (notAir.test(col.getBlock(y))) {
                        surface = y + 1;
                        break;
                    }
                }
            }
            return new int[] {surface, floor};
        }
        if (guessing() && gen instanceof com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator) {
            int t = (int) Math.floor(com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundAt(x, z));
            return new int[] {Math.max(t, gen.getSeaLevel() - 1) + 1, t + 1};
        }
        return new int[] {gen.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level, rs),
                gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, rs)};
    }

    /** Whether a cell is worked out already, or being worked out. */
    static boolean known(int cx, int cz) {
        return CACHE.containsKey(((long) cx << 32) ^ (cz & 0xFFFFFFFFL));
    }

    /**
     * Whether the cells every question within {@code reach} blocks of a column reads are worked out: a site's questions
     * (springs, vents, a volcano's margins) read the cell they fall in and the ones round it. The missing ones are
     * queued for the cells' own thread, and the caller comes back later.
     */
    public static boolean readyAround(ServerLevel level, int x, int z, int reach) {
        if (!GeyserConfig.LARGE_VOLCANOES.get()) return true;
        int size = cell();
        boolean ready = true;
        for (int cx = Math.floorDiv(x - reach, size) - 1; cx <= Math.floorDiv(x + reach, size) + 1; cx++) {
            for (int cz = Math.floorDiv(z - reach, size) - 1; cz <= Math.floorDiv(z + reach, size) + 1; cz++) {
                CompletableFuture<Cell> hit = CACHE.get(((long) cx << 32) ^ (cz & 0xFFFFFFFFL));
                if (hit != null && hit.isDone()) continue;
                ready = false;
                if (hit == null) VolcanoCellPrewarm.queue(level, cx, cz);
            }
        }
        return ready;
    }

    /** Works a cell out now, on the thread asking, so that it is there when a chunk wants it. See VolcanoCellPrewarm. */
    static void warm(ServerLevel level, int cx, int cz) {
        cell(level, cx, cz);
    }

    private static Cell cell(ServerLevel level, int cx, int cz) {
        long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        CompletableFuture<Cell> hit = CACHE.get(key);
        // The server's thread outside the mod's commands reads no river it would have to wait for (RiverNetwork) and, in
        // the relief world, blunt ground (ServerThreadGround): a cell worked out there -- a geology map, a lightning
        // strike, an addon asking -- set its volcano down somewhere else than a worker would, and was kept for every
        // chunk after, so the volcano could change place between one session and the next. It is worked out on the
        // cells' own thread instead, and reads as empty until then. Retrogen may wait for rivers but still reads the
        // light ground, so it counts as blunt too; it holds a chunk back until its cells are in (readyAround).
        boolean blunt = level.getServer().isSameThread() && (com.jeladastudios.ftsgeology.hydrology.RiverNetwork.serverThread()
                || com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntHere());
        if (blunt && (hit == null || !hit.isDone())) {
            if (hit == null) VolcanoCellPrewarm.queue(level, cx, cz);
            return UNKNOWN;
        }
        if (hit == null) hit = work(SiteWorld.of(level), cx, cz, key);
        // The server thread never waits on another thread: it works a cell still in progress out itself.
        // Waiting would stall the game, and hang it for good if that thread ever needed the server.
        if (!hit.isDone() && level.getServer().isSameThread()) return evaluate(SiteWorld.of(level), cx, cz);
        if (!hit.isCompletedExceptionally() && hit.isDone()) return hit.join();
        return joined(SiteWorld.of(level), cx, cz, key, hit);
    }

    /**
     * The volcano of a cell for the rivers traced round it ({@link ConeGround}), chosen or not, null where none stands:
     * the same cell every chunk reads, or the start map's own in a world not made yet. Off the server's thread only.
     */
    static Site coneSite(SiteWorld world, int cx, int cz) {
        if (world.level() != null) return cell(world.level(), cx, cz).site();
        long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
        return joined(world, cx, cz, key, CACHE.get(key)).site();
    }

    /**
     * A cell worked out. Where the rivers go round the volcanoes (CONE_RIVERS) no river is there to be asked about
     * anywhere on the way: the rivers are traced on these answers.
     */
    private static Cell evaluate(SiteWorld level, int cx, int cz) {
        return ConeGround.on()
                ? com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.withoutRivers(() -> workOut(level, cx, cz))
                : workOut(level, cx, cz);
    }

    /** For the stall report: how many are being worked out now. */
    public static String pending() {
        return CACHE.values().stream().filter(c -> !c.isDone()).count() + " cells, " + VolcanoGorge.pending() + " river courses";
    }

    /** A cell not worked out yet, worked out on this thread, or left to the thread that has begun on it meanwhile. */
    private static CompletableFuture<Cell> work(SiteWorld world, int cx, int cz, long key) {
        if (CACHE.size() > 50_000) CACHE.clear();
        CompletableFuture<Cell> mine = new CompletableFuture<>();
        CompletableFuture<Cell> theirs = CACHE.putIfAbsent(key, mine);
        if (theirs != null) return theirs;
        // This thread works the cell out. A cell that tries the ground round a refused site is slow,
        // so any other thread asking meanwhile waits for this answer instead of repeating the work.
        long started = System.nanoTime();
        try {
            mine.complete(evaluate(world, cx, cz));
        } catch (RuntimeException | Error e) {
            CACHE.remove(key, mine);
            mine.completeExceptionally(e);
            throw e;
        }
        long took = System.nanoTime() - started;
        com.jeladastudios.ftsgeology.worldgen.GenCost.cell(took);
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Large volcano cell {},{} worked out in {} ms",
                cx, cz, took / 1_000_000);
        return mine;
    }

    /** A cell's answer once it is there; one given up by the search that had begun on it is worked out here instead. */
    private static Cell joined(SiteWorld world, int cx, int cz, long key, CompletableFuture<Cell> hit) {
        while (true) {
            if (hit == null) hit = work(world, cx, cz, key);
            try {
                // A new country's first cell reads its valleys and hollows, and every worker comes to wait for it.
                // Asked for in the middle of a line of the rivers' tiles, so nothing of the rivers' is taken meanwhile.
                com.jeladastudios.ftsgeology.util.IdleHands.meanwhile(hit, com.jeladastudios.ftsgeology.util.IdleHands.GROUND);
                return hit.join();
            } catch (java.util.concurrent.CompletionException e) {
                if (!(e.getCause() instanceof GivenUp)) throw e;
                hit = CACHE.get(key);
                if (hit != null && hit.isCompletedExceptionally()) hit = null;
            }
        }
    }

    private static Cell workOut(SiteWorld level, int cx, int cz) {
        long seed = hash(level.getSeed(), cx, cz, 0x5EED1L);
        int[] refused = new int[VolcanoType.values().length * REASONS];
        int span = cell() - 2 * margin();
        int minX = cx * cell() + margin(), minZ = cz * cell() + margin();
        int maxX = minX + span, maxZ = minZ + span;
        // Nearby candidates ask after the same structure starts over and over; each is worked out once.
        Map<StructureKey, Boolean> structures = new HashMap<>();

        boolean ocean = GeyserConfig.OCEAN_VOLCANOES.get();
        // The land caldera is out: its 300-block columns stalled the generator's workers under a terrain mod. The
        // code stays; the sites that would have been calderas on land are shields over plumes and stratovolcanoes on
        // arcs. In the sea a caldera is a flooded one, an island ring a quarter of that across.
        boolean landCalderas = false;
        // A really large hotspot volcano has often emptied its chamber and fallen in.
        boolean fallen = rand01(hash(seed, 0, 0, 0xCA1DL)) < 0.34;
        // A plume first: fewer of them, and the grander sight. A centre just outside the usable part
        // of the cell is pulled in.
        for (int[] p : HotspotMap.plumeCentres(level.getSeed(), minX - plumePull(), minZ - plumePull(),
                maxX + plumePull(), maxZ + plumePull())) {
            int x = Mth.clamp(p[0], minX, maxX), z = Mth.clamp(p[1], minZ, maxZ);
            if (HotspotMap.plumeStrength(level, x, z) < 0.4) continue;
            // Under the open sea a plume builds an island up from the sea floor, as at Hawaii, and one that has fallen
            // in is a ring of island round a drowned floor.
            if (ocean && oceanDepth(level, x, z) >= SiteCheck.ISLAND_DEPTH) {
                VolcanoType isle = fallen ? VolcanoType.CALDERA : VolcanoType.SHIELD;
                Site s = SiteCheck.checkOcean(level, x, z, isle, VolcanoSetting.ISLAND, 0.0, seed, refused, structures);
                // An island needs open sea round it as well; the plume's dome is wide, so the sea round it is tried.
                int[] uncounted = new int[refused.length];
                for (int i = 0; s == null && i < 8; i++) {
                    double a = rand01(hash(seed, x, z, 0x15A1L)) * Math.PI * 2 + Math.PI * 0.25 * i;
                    double r = 180.0 * (1 + i % 2);
                    int sx = x + (int) Math.round(Math.cos(a) * r), sz = z + (int) Math.round(Math.sin(a) * r);
                    if (sx < minX || sx > maxX || sz < minZ || sz > maxZ) continue;
                    if (HotspotMap.plumeStrength(level, sx, sz) < 0.4 || oceanDepth(level, sx, sz) < SiteCheck.ISLAND_DEPTH) continue;
                    s = SiteCheck.checkOcean(level, sx, sz, isle, VolcanoSetting.ISLAND, 0.0, seed, uncounted, structures);
                }
                if (s != null && !nearNamed(s)) return new Cell(s, refused);
            }
            VolcanoType type = landCalderas && fallen ? VolcanoType.CALDERA : VolcanoType.SHIELD;
            Site s = SiteCheck.checkNear(level, x, z, type, seed, refused, null, minX, minZ, maxX, maxZ, structures);
            if (s != null && !nearNamed(s)) return new Cell(s, refused);
        }

        // Then the islands a plume left behind as the plate carried them off it.
        if (ocean) {
            Site s = SiteCheck.trailSite(level, seed, refused, minX, minZ, maxX, maxZ, structures);
            if (s != null && !nearNamed(s)) return new Cell(s, refused);
        }

        boolean riftTried = false;
        for (int i = 0; i < TRIES; i++) {
            int x = minX + (int) (rand01(hash(seed, i, 1, 0x71A1L)) * span);
            int z = minZ + (int) (rand01(hash(seed, i, 2, 0x71A2L)) * span);
            PlateSample s = TectonicMap.sampleCached(level, x, z);
            FaultType belt = beltAt(s, x, z);
            if (belt == null) {
                // A try on a rift's shoulder may be a stratovolcano of the rift (RIFT_STRATO), one per cell at most.
                if (!riftTried && riftStrato(x, z) && rand01(hash(seed, i, 7, 0x51A7EL)) < RIFT_STRATO_TRY) {
                    riftTried = true;
                    Site site = SiteCheck.checkRift(level, x, z, seed, refused, minX, minZ, maxX, maxZ, structures);
                    if (site != null && !nearNamed(site)) return new Cell(site, refused);
                }
                continue;
            }
            VolcanoType type = switch (belt) {
                // A quarter of the arc volcanoes have blown their tops off, as at Crater Lake or Aso.
                case CONVERGENT_SUBDUCTION -> rand01(hash(seed, i, 4, 0xCA2DL)) < 0.25
                        ? VolcanoType.CALDERA : VolcanoType.STRATOVOLCANO;
                // A third of the rift volcanoes have built a broad basalt shield, as many in Iceland have.
                case DIVERGENT -> rand01(hash(seed, i, 5, 0x5E1DL)) < 0.35
                        ? VolcanoType.SHIELD : VolcanoType.FISSURE;
                default -> null;
            };
            if (type == null) continue;
            // Rifts run long and largely over land, so left alone they out-numbered the arcs four to
            // one in testing. A flood-basalt fissure this size is the rarer sight in the real world.
            if (type == VolcanoType.FISSURE && rand01(hash(seed, i, 3, 0xF155L)) < 0.6) continue;
            // An arc out in the sea is a string of volcanic islands, as the Aleutians are; the cones that died long
            // ago are worn down to old islands, valleyed and cliffed, with a reef in a warm sea.
            if (ocean && type != VolcanoType.FISSURE && type != VolcanoType.SHIELD
                    && oceanDepth(level, x, z) >= SiteCheck.ISLAND_DEPTH) {
                boolean dead = type == VolcanoType.STRATOVOLCANO
                        && VolcanoActivity.of(seed, x, z, type, VolcanoSetting.ISLAND) == VolcanoActivity.EXTINCT;
                double ageRoll = rand01(hash(seed, x, z, 0xA6EDL));
                // Younger than a plume's track: an old arc island is worn and cliffed but still stands well out of the sea.
                double age = 0.1 + 0.3 * ageRoll;
                // The oldest, in a warm sea, have sunk under their reef: Darwin's atoll, on an arc as on a plume.
                VolcanoSetting old = ageRoll >= 0.55 && seaTemperature(level, x, z) > OceanEdifice.ATOLL_TEMPERATURE
                        ? VolcanoSetting.ATOLL : VolcanoSetting.ERODED;
                Site island = dead
                        ? SiteCheck.checkOcean(level, x, z, type, old, old == VolcanoSetting.ATOLL ? 0.4 + age : age, seed,
                                refused, structures)
                        : SiteCheck.checkOcean(level, x, z, type, VolcanoSetting.ISLAND, 0.0, seed, refused, structures);
                // A sea too shallow for an atoll still holds the old island itself.
                if (island == null && dead && old == VolcanoSetting.ATOLL) {
                    island = SiteCheck.checkOcean(level, x, z, type, VolcanoSetting.ERODED, age, seed, new int[refused.length],
                            structures);
                }
                if (island != null && !nearNamed(island)) return new Cell(island, refused);
            }
            if (type == VolcanoType.CALDERA && !landCalderas) type = VolcanoType.STRATOVOLCANO;
            Site site = SiteCheck.checkNear(level, x, z, type, seed, refused, belt, minX, minZ, maxX, maxZ,
                    structures);
            if (site != null && !nearNamed(site)) return new Cell(site, refused);
        }
        return new Cell(null, refused);
    }

    /** How far past a named mountain's crop and a volcano's own reach the two keep apart (NAMED_QUIET), in blocks. */
    private static final int QUIET_MARGIN = 1000;

    /**
     * From NAMED_QUIET on, whether a volcano here would stand within reach of a named mountain. The Alps, the Himalaya
     * and the Karakoram are collision ranges with no live arc in them; the nearest volcanoes are hundreds of kilometres
     * off. Laid on the relief world's arcs as they fall, a stratovolcano taller than the Matterhorn rose four
     * kilometres from it.
     */
    private static boolean nearNamed(Site site) {
        // Yellowstone's swell is its own volcano's: no other stands on it.
        var yellowstone = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.site();
        if (yellowstone != null) {
            double keep = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.SWELL
                    + com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.SWELL_FADE
                    + Math.max(site.reach(), site.edificeReach()) + QUIET_MARGIN;
            double dx = site.x() - yellowstone.x(), dz = site.z() - yellowstone.z();
            if (dx * dx + dz * dz < keep * keep) return true;
        }
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.NAMED_QUIET)) return false;
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary.landmarksReady()) return false;
        com.jeladastudios.ftsgeology.tectonics.GeologyParams p = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
        boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        double mpb = relief ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.METRES_PER_BLOCK
                : com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.METRES_PER_BLOCK / p.horizontal();
        for (com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.Site m
                : com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.all(
                        com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(), p)) {
            double crop = Math.hypot(com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary.landmarkHalfAlong(m.which()),
                    com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary.landmarkHalfAcross(m.which())) / mpb;
            double keep = crop + Math.max(site.reach(), site.edificeReach()) + QUIET_MARGIN;
            double dx = site.x() - m.x(), dz = site.z() - m.z();
            if (dx * dx + dz * dz < keep * keep) return true;
        }
        return false;
    }

    /** Water over the generator's sea floor at a column, or -1 where the column is dry. */
    public static int oceanDepth(ServerLevel level, int x, int z) {
        return oceanDepth(SiteWorld.of(level), x, z);
    }

    static int oceanDepth(SiteWorld level, int x, int z) {
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        RandomState rs = level.getChunkSource().randomState();
        int[] hs = heights(gen, x, z, level, rs);
        int surface = hs[0], floor = hs[1];
        return surface > floor ? gen.getSeaLevel() - floor : -1;
    }

    /**
     * The climate temperature at a column at sea level: the parameter that picks vanilla's frozen, cold, temperate,
     * lukewarm and warm seas, and the same under any biome mod that keeps the climate noise. In a world with its own
     * climate (OWN_CLIMATE) that is the sea's own warmth, as the biomes' seas are chosen, not the land's temperature.
     */
    public static double seaTemperature(ServerLevel level, int x, int z) {
        return seaTemperature(SiteWorld.of(level), x, z);
    }

    static double seaTemperature(SiteWorld level, int x, int z) {
        net.minecraft.world.level.biome.Climate.Sampler sampler = level.getChunkSource().randomState().sampler();
        int qx = QuartPos.fromBlock(x), qz = QuartPos.fromBlock(z);
        return com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.seaWarmth(sampler, sampler.sample(qx, QuartPos.fromBlock(level.getSeaLevel()), qz), qx, qz);
    }

}
