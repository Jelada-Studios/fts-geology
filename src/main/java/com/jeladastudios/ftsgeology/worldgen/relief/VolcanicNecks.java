// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Volcanic necks and their dikes on the relief world's dry plains (DIKES, round 378): where an old volcano's cone has
 * long since worn away, the hard lava that set in its pipe stands on as a tower of columnar basalt a few dozen blocks
 * across and up to a hundred and fifty high, rising out of a broad apron of its own talus (Shiprock), and the sheets of
 * the same rock that filled the cracks running out from the pipe stand out of the softer plain: three large ones and a
 * few short ones, mostly sheer walls on a ridge of their own talus, one often a low rounded ridge, jagged along their
 * crest, here standing, there fallen to a heap of rubble or gone, sinking down to the valleys and rivers that cut them
 * (Ship Rock and the Spanish Peaks; the shape is {@link NeckShape}'s).
 *
 * <p>Where: one candidate at most to a cell of {@link NeckShape#CELL} blocks, from the seed; it stands only in dry
 * country (the dryness its biomes, dunes and salt have, {@link #dryness}), on low, nearly level ground well clear of the rivers, the
 * lakes, a rift's graben, Yellowstone and the large volcanoes. All of it is asked of the generator's own functions,
 * never of blocks, so every chunk decides alike whichever is made first, and a chunk lays only its own columns from
 * its own ground (the fill's {@code top}): nothing is read out of another chunk.</p>
 *
 * <p>Laid in the fill, after the rock is chosen, so the basalt is not taken for country rock. A structure that would
 * stand on a neck is not started there (GeologyChunkGenerator); a dike's ridge is left out of a chunk a structure
 * reaches into, off a valley's sides and the sea, and sinks down to nothing towards a river's channel and a valley's
 * floor. New worlds only.</p>
 */
public final class VolcanicNecks {

    private VolcanicNecks() {}

    /** How dry the country has to be: savanna's driest and drier (0 to 1). */
    static final double ARID = 0.45;
    /** The plain's height a neck may stand on, over the sea's level, in blocks. */
    static final int LOW = 3, HIGH = 150;
    /**
     * How far the ground round the middle may rise or fall: halfway out across the talus, at the talus's edge, and
     * farther out.
     */
    static final double NEAR_RISE = 12.0, FOOT_RISE = 18.0, FAR_RISE = 40.0, FAR_RING = 400.0;
    /** How far a neck keeps from a river's or a lake's water past its scree, in blocks. */
    static final int WATER_CLEAR = 16;
    /** How far a neck keeps from a large volcano's mountain past its foot, in blocks. */
    static final int VOLCANO_CLEAR = 400;
    /** How far a neck keeps from Yellowstone's middle, in blocks. */
    static final int YELLOWSTONE_CLEAR = 9000;
    /** How far past its banks a river breaks a dike, in blocks, and over how many more the ridge sinks down to it. */
    static final double RIVER_BREAK = 3.0, RIVER_FADE = 14.0;
    /** The share of the talus, from the column out, that must stand clear of the water; the rest sinks down to it. */
    static final double STEEP_SHARE = 0.35;
    /** How far apart the points round a neck are that the rivers are asked at, in blocks, at most. */
    static final double WATER_STEP = 24.0;
    /** The steepest step between two columns side by side a dike still stands on: steeper is a valley's side. */
    static final int VALLEY_SIDE = 3;
    /**
     * How far under the plain's broad level a column lies on a valley's floor, where the dike has been worn away, and
     * over how many blocks above that the ridge sinks down to it.
     */
    static final double VALLEY_FLOOR = 6.0, VALLEY_FADE = 4.0;

    /** Whether the running world lays them: the relief world, made with them. */
    public static boolean on() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.DIKES);
    }

    // === The sites ===========================================================

    /** A candidate and, once it is asked, whether the country lets it stand and the plain's level it stands on. */
    private static final class Entry {
        final NeckShape.Candidate c;
        /** 0 not yet asked, 1 stands, 2 does not. */
        volatile int state;
        volatile int base;

        Entry(NeckShape.Candidate c) {
            this.c = c;
        }
    }

    /** A neck that stands: its shape and the plain's level its heights are counted from. */
    public record Site(NeckShape.Candidate shape, int base) {
        public int x() {
            return shape.x();
        }

        public int z() {
            return shape.z();
        }

        /** The neck's highest possible top. */
        public int top() {
            return base + shape.height();
        }
    }

    private static final Entry EMPTY = new Entry(null);
    private static final ConcurrentHashMap<Long, Entry> CELLS = new ConcurrentHashMap<>();
    private static volatile long cellsSeed = Long.MIN_VALUE;

    /** Forgets every site: as a world opens and closes, so the next world, even with the same seed, is asked anew. */
    static void clear() {
        synchronized (CELLS) {
            CELLS.clear();
            cellsSeed = Long.MIN_VALUE;
        }
    }

    private static Entry entry(long seed, int cellX, int cellZ) {
        if (seed != cellsSeed) {
            synchronized (CELLS) {
                if (seed != cellsSeed) {
                    CELLS.clear();
                    cellsSeed = seed;
                }
            }
        }
        long key = ((long) cellX << 32) ^ (cellZ & 0xFFFFFFFFL);
        Entry e = CELLS.get(key);
        if (e != null) return e;
        NeckShape.Candidate c = NeckShape.candidate(seed, cellX, cellZ);
        Entry made = c == null ? EMPTY : new Entry(c);
        // Never computeIfAbsent: the work under it is plain arithmetic, but a map's own lock is no place for it either.
        Entry other = CELLS.putIfAbsent(key, made);
        return other != null ? other : made;
    }

    /** The neck that stands in a cell, or null: the country asked once, the answer kept. */
    public static Site site(int cellX, int cellZ) {
        Entry e = entry(Relief.seed(), cellX, cellZ);
        if (e.c == null) return null;
        int s = e.state;
        // Not decided before the climate and the rivers are known: an answer then would be kept, and differ from later.
        // Switched off, the rivers never open and are known at once: waited for, no neck stood in a world without them.
        if (s == 0 && (!Relief.climateKnown() || !com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.riversSettled())) return null;
        if (s == 0) {
            // Two threads asking at once both work it out; the answer is the same, from the generator's functions alone.
            int[] base = new int[1];
            boolean[] yes = new boolean[1];
            RiverNetwork.mayWait(() -> yes[0] = decide(e.c, base));
            // On the server's thread outside a command the volcanoes are not asked: such an answer is given, not kept.
            if (ServerThreadGround.bluntHere()) return yes[0] ? new Site(e.c, base[0]) : null;
            e.base = base[0];
            e.state = s = yes[0] ? 1 : 2;
        }
        return s == 1 ? new Site(e.c, e.base) : null;
    }

    /**
     * How dry the country is a neck may stand in. In a world whose climate is its own (OWN_CLIMATE) it is the dryness its
     * deserts, dunes and salt go by ({@link Relief#aridityShown}): by the noises alone a neck stood in a cold, wet country.
     * That climate reads the wind and the plates' broad forms only, never the ground a neck is part of. In any other
     * world it is the noises' own, as it was.
     */
    private static double dryness(int x, int z) {
        return ClimateDensity.zones() ? Relief.aridityShown(x, z) : Relief.aridity(x, z);
    }

    /**
     * Whether the country lets a candidate stand, asked of the generator's functions alone, and the plain's level it
     * stands on into {@code base[0]}.
     */
    private static boolean decide(NeckShape.Candidate c, int[] base) {
        int x = c.x(), z = c.z();
        if (dryness(x, z) < ARID) return no(0);
        double g = ReliefGround.coarseAt(x, z);
        if (g < ReliefGround.SEA + LOW || g > ReliefGround.SEA + HIGH) return no(1);
        int foot = c.footReach();
        double mid = c.radius() + 0.5 * c.screeReach();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI * 2 * i / 8;
            int nx = x + (int) Math.round(Math.cos(a) * mid), nz = z + (int) Math.round(Math.sin(a) * mid);
            if (Math.abs(ReliefGround.coarseAt(nx, nz) - g) > NEAR_RISE) return no(2);
            int ex = x + (int) Math.round(Math.cos(a) * foot), ez = z + (int) Math.round(Math.sin(a) * foot);
            if (Math.abs(ReliefGround.coarseAt(ex, ez) - g) > FOOT_RISE) return no(2);
            int fx = x + (int) Math.round(Math.cos(a) * FAR_RING), fz = z + (int) Math.round(Math.sin(a) * FAR_RING);
            if (Math.abs(ReliefGround.coarseAt(fx, fz) - g) > FAR_RISE) return no(3);
        }
        if (Relief.graben(x, z) > 0.02) return no(4);
        var y = ReliefYellowstone.site();
        if (y != null && Math.hypot(y.x() - x, y.z() - z) < YELLOWSTONE_CLEAR) return no(5);
        ServerLevel level = overworld();
        if (level != null && com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(level, x, z)
                < c.footReach() + VOLCANO_CLEAR) return no(6);
        // The column and the steep talus under it never stand in water; the gentle outer talus sinks down to a river
        // or a lake beside it as a dike's ridge does (lay). The rivers see a channel only a few dozen blocks out from
        // its middle: asked at the middle and at points round circles out to past the steep talus, close enough
        // together that no channel slips between two of them.
        double rim = c.radius() * (1.0 + NeckShape.LOBE_MAX), steep = rim + STEEP_SHARE * c.screeReach();
        int clear = (int) Math.ceil(steep) + WATER_CLEAR;
        double[] rings = {0.0, rim, steep, steep + WATER_CLEAR / 2.0};
        for (double ring : rings) {
            int n = ring == 0.0 ? 1 : Math.max(8, (int) Math.ceil(Math.PI * 2 * ring / WATER_STEP));
            for (int i = 0; i < n; i++) {
                double a = Math.PI * 2 * i / n;
                RiverNetwork.At w = RiverNetwork.at(x + (int) Math.round(Math.cos(a) * ring), z + (int) Math.round(Math.sin(a) * ring));
                if (w.distance() == Double.MAX_VALUE) continue;
                double edge = w.lake() ? w.distance() : w.distance() - w.halfWidth();
                if (edge < WATER_CLEAR) return no(7);
            }
        }
        if (RiverNetwork.lakeNear(x, z, clear)) return no(7);
        if (RiverNetwork.offWater(x, z, 0.0) < clear) return no(7);
        base[0] = (int) Math.floor(g);
        WHY[8].increment();
        return true;
    }

    /** Why the candidates asked so far did not stand, by the test that turned them down, and how many stood (the last). */
    private static final LongAdder[] WHY = new LongAdder[9];
    private static final String[] WHY_NAMES = {"wet", "too low or high", "uneven near", "uneven far", "rift", "yellowstone",
            "volcano", "water", "stood"};

    static {
        for (int i = 0; i < WHY.length; i++) WHY[i] = new LongAdder();
    }

    private static boolean no(int why) {
        WHY[why].increment();
        return false;
    }

    /** The candidates asked since the game started, by what turned them down (/geology terrain necks). */
    public static String reasons() {
        StringBuilder b = new StringBuilder("candidates asked:");
        for (int i = 0; i < WHY.length; i++) b.append(' ').append(WHY_NAMES[i]).append(' ').append(WHY[i].sum()).append(i < WHY.length - 1 ? "," : "");
        return b.toString();
    }

    private static ServerLevel overworld() {
        MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server == null ? null : server.overworld();
    }

    /** The candidates whose parts may reach into a box, not yet asked whether they stand. */
    private static List<Entry> candidatesNear(long seed, int minX, int minZ, int maxX, int maxZ, int reach) {
        List<Entry> out = new ArrayList<>(2);
        int c = NeckShape.CELL;
        for (int i = Math.floorDiv(minX - reach, c); i <= Math.floorDiv(maxX + reach, c); i++) {
            for (int j = Math.floorDiv(minZ - reach, c); j <= Math.floorDiv(maxZ + reach, c); j++) {
                Entry e = entry(seed, i, j);
                if (e.c != null) out.add(e);
            }
        }
        return out;
    }

    /** The necks standing within {@code half} blocks of a column (a square), nearest first. */
    public static List<Site> within(int x, int z, int half) {
        List<Site> out = new ArrayList<>();
        int c = NeckShape.CELL;
        for (int i = Math.floorDiv(x - half, c); i <= Math.floorDiv(x + half, c); i++) {
            for (int j = Math.floorDiv(z - half, c); j <= Math.floorDiv(z + half, c); j++) {
                Site s = site(i, j);
                if (s != null && Math.abs(s.x() - x) <= half && Math.abs(s.z() - z) <= half) out.add(s);
            }
        }
        out.sort(java.util.Comparator.comparingDouble(s -> Math.hypot(s.x() - x, s.z() - z)));
        return out;
    }

    /** The nearest neck to a column, searched out ring by ring of cells up to {@code rings} out; null if none. */
    public static Site nearest(int x, int z, int rings) {
        if (!on()) return null;
        int c = NeckShape.CELL, ci = Math.floorDiv(x, c), cj = Math.floorDiv(z, c);
        Site best = null;
        double bestD = Double.MAX_VALUE;
        for (int r = 0; r <= rings; r++) {
            // A ring farther out than the best found so far cannot hold a nearer one.
            if (best != null && (r - 1) * (double) c > bestD) break;
            for (int i = ci - r; i <= ci + r; i++) {
                for (int j = cj - r; j <= cj + r; j++) {
                    if (Math.max(Math.abs(i - ci), Math.abs(j - cj)) != r) continue;
                    Site s = site(i, j);
                    if (s == null) continue;
                    double d = Math.hypot(s.x() - x, s.z() - z);
                    if (d < bestD) {
                        bestD = d;
                        best = s;
                    }
                }
            }
        }
        return best;
    }

    /**
     * Whether a structure's box would stand on a neck or its scree: such a start is not made (GeologyChunkGenerator).
     * The structures of a world made without the necks are as they were.
     */
    public static boolean onNeck(BoundingBox box) {
        if (!on()) return false;
        long seed = Relief.seed();
        int pad = NeckShape.FOOT_MAX + 8;
        for (Entry e : candidatesNear(seed, box.minX(), box.minZ(), box.maxX(), box.maxZ(), pad)) {
            int r = e.c.footReach() + 4;
            int nx = Math.max(box.minX(), Math.min(box.maxX(), e.c.x())), nz = Math.max(box.minZ(), Math.min(box.maxZ(), e.c.z()));
            if (Math.hypot(nx - e.c.x(), nz - e.c.z()) > r) continue;
            Site s = site(Math.floorDiv(e.c.x(), NeckShape.CELL), Math.floorDiv(e.c.z(), NeckShape.CELL));
            if (s == null) continue;
            // A structure wholly under the plain (a mineshaft) is left be.
            if (box.maxY() < s.base() - 12) continue;
            return true;
        }
        return false;
    }

    // === The far view's map ==================================================

    /** The necks standing whose column or talus may reach into a box, for the terrain map; empty in a world without them. */
    public static List<Site> inBox(int minX, int minZ, int maxX, int maxZ) {
        if (!on()) return List.of();
        List<Site> out = new ArrayList<>(1);
        for (Entry e : candidatesNear(Relief.seed(), minX, minZ, maxX, maxZ, NeckShape.FOOT_MAX)) {
            int nx = Math.max(minX, Math.min(maxX, e.c.x())), nz = Math.max(minZ, Math.min(maxZ, e.c.z()));
            if (Math.hypot(nx - e.c.x(), nz - e.c.z()) > e.c.footReach() + 12) continue;
            Site s = site(Math.floorDiv(e.c.x(), NeckShape.CELL), Math.floorDiv(e.c.z(), NeckShape.CELL));
            if (s != null) out.add(s);
        }
        return out;
    }

    /**
     * What a neck makes of a column on the terrain map: how far it raises the ground there, in blocks, whether the column
     * is the neck's own and not its talus's, and the block its top shows; null for the outer talus, where the
     * country's own ground carries on up the slope.
     */
    public record MapColumn(double rise, boolean neck, BlockState face) {}

    /**
     * A neck's column or talus over ground {@code ground} (its top, fractional), as {@link #lay} lays it, for the far
     * view; null where it lays nothing. The dikes are left out: a wall a block or three thick falls between the map's
     * samples. The map had no neck in it: the far view showed a flat plain where a tower of up to a hundred and fifty
     * blocks stood, and it came up out of nothing as its chunks were made.
     */
    public static MapColumn mapColumn(Site s, long seed, int x, int z, double ground) {
        int t = (int) Math.floor(ground);
        if (t <= ReliefGround.SEA - 1) return null;
        long salt = saltOf(seed);
        double nh = NeckShape.neckHeight(s.shape(), x, z);
        if (nh >= 1.0) {
            int y = s.base() + (int) Math.round(nh);
            return y > t ? new MapColumn(y + 0.5 - ground, true, neckBlock(NeckShape.roll(salt, x, 0, z))) : null;
        }
        double[] share = new double[1];
        double th = NeckShape.talus(s.shape(), x, z, share);
        if (th < 0.5) return null;
        if (share[0] > STEEP_SHARE * 0.8) th *= riverFade(x, z);
        if (th < 0.5) return null;
        int y = t + (int) Math.round(th);
        return new MapColumn(th, false, looseTalus(salt, share[0], x, z) ? screeBlock(NeckShape.roll(salt + 7, x, y, z)) : null);
    }

    private static long saltOf(long seed) {
        return 0x6E65636BL ^ seed;
    }

    /** The block a neck's column is of, by the column's own roll. */
    private static BlockState neckBlock(double r) {
        return r < 0.62 ? BASALT : r < 0.9 ? POLISHED : SMOOTH;
    }

    /** Whether the talus {@code share} of the way out from the column is loose rock, and not the plain's own ground again. */
    private static boolean looseTalus(long salt, double share, int x, int z) {
        return share < 0.42 + 0.2 * (NeckShape.roll(salt + 11, x, 0, z) - 0.5);
    }

    // === Laying a chunk ======================================================

    private static final LongAdder CHUNKS = new LongAdder(), NECK_CHUNKS = new LongAdder(), NECK_COLUMNS = new LongAdder(),
            DIKE_COLUMNS = new LongAdder(), APRON_COLUMNS = new LongAdder(), NANOS = new LongAdder(),
            BODY_COLUMNS = new LongAdder(), DROWNED_COLUMNS = new LongAdder();

    private static final BlockState BASALT = Blocks.BASALT.defaultBlockState();
    private static final BlockState POLISHED = Blocks.POLISHED_BASALT.defaultBlockState();
    private static final BlockState SMOOTH = Blocks.SMOOTH_BASALT.defaultBlockState();
    private static final BlockState BASALT_X = BASALT.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
    private static final BlockState BASALT_Z = BASALT.setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z);
    private static final BlockState GRAVEL = Blocks.GRAVEL.defaultBlockState();
    private static final BlockState COBBLE = Blocks.COBBLESTONE.defaultBlockState();
    private static final BlockState TUFF = Blocks.TUFF.defaultBlockState();

    /**
     * What a column takes, in the order a tie in height is settled: nothing, the ground's own surface raised (the gentle
     * outer talus and a ridge's lower flanks, where grass grows again), loose rock (the talus under the column and a
     * ridge's upper flanks), a dike's core, the neck.
     */
    private static final byte NONE = 0, SURFACE = 1, SCREE = 2, WALL = 3, NECK = 4;

    /** A column's top and what it takes, offered: the higher wins, and at the same height the harder rock. */
    private static void offer(byte[] kind, int[] upTo, BlockState[] state, int k, byte what, int y, BlockState s) {
        if (kind[k] == NONE || y > upTo[k] || (y == upTo[k] && what > kind[k])) {
            kind[k] = what;
            upTo[k] = y;
            state[k] = s;
        }
    }

    /** Whether a dike's ridge, its flanks and its wander with it, may reach into the chunk whose middle lies at dx, dz. */
    private static boolean touches(NeckShape.Dike k, double dx, double dz) {
        double along = dx * k.dirX() + dz * k.dirZ(), across = -dx * k.dirZ() + dz * k.dirX();
        return along >= k.start() - 12 && along <= k.length() + 12 && Math.abs(across) <= NeckShape.reachAcross(k) + 12;
    }

    /**
     * Lays the necks' and the dikes' columns in a chunk, from the fill's own ground ({@code top}, the top block of each
     * column, x * 16 + z), its own blocks and the generator's functions; reads no block outside the chunk.
     */
    public static void lay(ChunkAccess chunk, int[] top,
                           net.minecraft.world.level.StructureManager structures) {
        if (!on()) return;
        long t0 = System.nanoTime();
        CHUNKS.increment();
        long seed = Relief.seed();
        int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
        List<Entry> near = candidatesNear(seed, minX, minZ, minX + 15, minZ + 15, NeckShape.REACH);
        if (near.isEmpty()) {
            NANOS.add(System.nanoTime() - t0);
            return;
        }
        byte[] kind = null;
        int[] upTo = null;
        BlockState[] state = null;
        // The dikes' bodies under the ground: the core's block, the dike and how far along it the column lies.
        BlockState[] body = null;
        NeckShape.Dike[] bodyOf = null;
        double[] bodyAlong = null;
        // Which columns the neck's talus lies on: a dike's core runs on through the loose rock there to the neck.
        boolean[] onTalus = null;
        float[] fade = null, stand = null;
        double[] plain = null;
        double cxm = minX + 8.0, czm = minZ + 8.0;
        double[] at = new double[2], share = new double[1], sec = new double[2];
        Boolean dikesHere = null;
        int neckCols = 0, dikeCols = 0, apronCols = 0, bodyCols = 0, drownedCols = 0;
        long salt = saltOf(seed);
        for (Entry e : near) {
            NeckShape.Candidate c = e.c;
            double dx = cxm - c.x(), dz = czm - c.z(), dist = Math.sqrt(dx * dx + dz * dz);
            boolean neckNear = dist <= c.footReach() + 12;
            boolean dikeNear = false;
            for (NeckShape.Dike k : c.dikes()) {
                if (touches(k, dx, dz)) {
                    dikeNear = true;
                    break;
                }
            }
            if (!neckNear && !dikeNear) continue;
            Site s = site(Math.floorDiv(c.x(), NeckShape.CELL), Math.floorDiv(c.z(), NeckShape.CELL));
            if (s == null) continue;
            if (kind == null) {
                kind = new byte[256];
                upTo = new int[256];
                state = new BlockState[256];
                body = new BlockState[256];
                bodyOf = new NeckShape.Dike[256];
                bodyAlong = new double[256];
                onTalus = new boolean[256];
            }
            if (neckNear) {
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        int k = lx * 16 + lz, x = minX + lx, z = minZ + lz;
                        double nh = NeckShape.neckHeight(c, x, z);
                        if (nh >= 1.0) {
                            int y = s.base() + (int) Math.round(nh);
                            if (y > top[k]) offer(kind, upTo, state, k, NECK, y, null);
                            continue;
                        }
                        double th = NeckShape.talus(c, x, z, share);
                        if (th < 0.5) continue;
                        if (share[0] > STEEP_SHARE * 0.8) th *= riverFade(x, z);
                        if (th < 0.5) continue;
                        int y = top[k] + (int) Math.round(th);
                        onTalus[k] = true;
                        // Loose rock under the column, the plain's own ground again as the talus flattens out.
                        boolean loose = looseTalus(salt, share[0], x, z);
                        offer(kind, upTo, state, k, loose ? SCREE : SURFACE, y, null);
                    }
                }
            }
            if (!dikeNear) continue;
            if (dikesHere == null) {
                // A rift's graben is told by its tiles, whose edges are chunks' edges; a structure and a large volcano
                // column by column (standShares), so a wall is never cut off square along a chunk's edge.
                dikesHere = !ReliefGround.tileAt(minX, minZ).rift();
                if (dikesHere) {
                    // The plain's broad level at the chunk's corners, shared with the chunks beside it, so a valley's
                    // floor is told alike on both sides of a chunk's edge.
                    plain = new double[]{ReliefGround.coarseAt(minX, minZ), ReliefGround.coarseAt(minX + 16, minZ),
                            ReliefGround.coarseAt(minX, minZ + 16), ReliefGround.coarseAt(minX + 16, minZ + 16)};
                    fade = new float[256];
                    java.util.Arrays.fill(fade, Float.NaN);
                    stand = standShares(chunk, structures, minX, minZ, top);
                }
            }
            for (NeckShape.Dike d : c.dikes()) {
                if (!touches(d, dx, dz)) continue;
                // Horizontal columns, across the core, as a sheet of lava cools from its two sides.
                BlockState core = Math.abs(d.dirX()) > Math.abs(d.dirZ()) ? BASALT_Z : BASALT_X;
                double span = NeckShape.reachOffLine(d);
                // How far along the line to the nearest water, by the generator's own water, worked out when first
                // needed: the same in the chunks on both sides of an edge.
                int[] shore = null;
                int shoreFrom = 0;
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        int k = lx * 16 + lz, x = minX + lx, z = minZ + lz;
                        NeckShape.place(c, d, x, z, at);
                        if (Math.abs(at[1]) > span || at[0] < 0 || at[0] > d.length() + 1) continue;
                        // The body runs on under the ground wherever the dike's line does, through its gaps and
                        // wherever its ridge may not stand.
                        if (body[k] == null && NeckShape.inBody(d, at[0], at[1])) {
                            body[k] = core;
                            bodyOf[k] = d;
                            bodyAlong[k] = at[0];
                        }
                        if (!dikesHere) continue;
                        NeckShape.section(d, at[0], at[1], NeckShape.roll(d.salt() + 1, x, 0, z), sec);
                        double h = sec[0];
                        if (sec[1] == NeckShape.NOTHING || h < 0.5) continue;
                        if (Float.isNaN(fade[k])) fade[k] = (float) fade(top, lx, lz, plain, minX, minZ);
                        h *= fade[k];
                        if (stand != null) h *= stand[k];
                        if (h < 0.5) continue;
                        if (shore == null) {
                            shoreFrom = alongFrom(c, d, minX, minZ) - SHORE_REACH;
                            shore = shoreRun(c, d, shoreFrom, alongTo(c, d, minX, minZ) + SHORE_REACH);
                        }
                        int si = (int) Math.floor(at[0]) - shoreFrom;
                        if (si >= 0 && si < shore.length && shore[si] <= SHORE_REACH) {
                            h = Math.min(h, NeckShape.shoreCap(shore[si]));
                            if (h < 0.5) continue;
                        }
                        int y = top[k] + (int) Math.round(h);
                        if (sec[1] == NeckShape.CORE) {
                            offer(kind, upTo, state, k, WALL, y, NeckShape.roll(d.salt(), x, 0, z) < 0.15 ? SMOOTH : core);
                        } else {
                            boolean loose = sec[1] == NeckShape.LOOSE && h >= 1.0;
                            offer(kind, upTo, state, k, loose ? SCREE : SURFACE, y, null);
                        }
                    }
                }
            }
        }
        if (kind != null) {
            int minY = chunk.getMinBuildHeight(), maxY = chunk.getMaxBuildHeight() - 1;
            Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
            Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
            boolean any = false;
            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    int k = lx * 16 + lz;
                    byte what = kind[k];
                    if (what == NONE && body[k] == null) continue;
                    int x = minX + lx, z = minZ + lz, t = top[k];
                    if (t < minY + 4) continue;
                    boolean wet = t <= ReliefGround.SEA - 1 || !chunk.getFluidState(new net.minecraft.core.BlockPos(x, t + 1, z)).isEmpty();
                    if (body[k] != null) {
                        // The dike's body under the ground, right up under the ground's top block, through whatever
                        // rock or soil the column holds there (the plains' sandstone, calcite and terracotta as well
                        // as the stone): only the top block's soil, the ores and the caves' air stay as they are.
                        for (int y = t; y >= Math.max(minY + 1, t - NeckShape.BODY_DEPTH); y--) {
                            BlockState s = get(chunk, x, y, z);
                            if (y == t ? hostRock(s) : bodyTakes(s)) set(chunk, x, y, z, body[k]);
                        }
                        bodyCols++;
                        int w = t;
                        if (wet) {
                            while (w < maxY && w < t + 64 && get(chunk, x, w + 1, z).getFluidState().is(FluidTags.WATER)) w++;
                        }
                        if (w > t) {
                            // Under a lake or a river the wall runs on as a low ridge, breaking out as islets.
                            int y1 = Math.min(maxY, NeckShape.drownedTop(bodyOf[k], bodyAlong[k], t, w));
                            for (int y = t - 2; y <= y1; y++) set(chunk, x, y, z, body[k]);
                            if (y1 > t) {
                                floor.update(lx, y1, lz, body[k]);
                                surface.update(lx, y1, lz, body[k]);
                                drownedCols++;
                            }
                            continue;
                        }
                    }
                    if (what == NONE) continue;
                    // Where the sea or a river's water stands over the column, nothing more (the talus and the ridges
                    // keep off it; the neck stands clear of the water by its siting).
                    if (wet) continue;
                    int y1 = Math.min(maxY, upTo[k]);
                    if (y1 <= t) continue;
                    BlockState last;
                    switch (what) {
                        case NECK -> {
                            last = neckBlock(NeckShape.roll(salt, x, 0, z));
                            for (int y = t - 3; y <= y1; y++) set(chunk, x, y, z, last);
                            neckCols++;
                            any = true;
                        }
                        case SCREE -> {
                            last = null;
                            // On the neck's talus a dike's core shows through the loose rock, a dark band from the
                            // neck out to where its wall rises.
                            boolean band = body[k] != null && onTalus[k];
                            for (int y = t - 1; y <= y1; y++) {
                                last = band ? body[k] : screeBlock(NeckShape.roll(salt + 7, x, y, z));
                                set(chunk, x, y, z, last);
                            }
                            apronCols++;
                        }
                        case SURFACE -> {
                            // The column's own ground raised: its top block on top, the block under it beneath, and the
                            // rock deeper down under that, so grass, sand or red sand carries on up the slope.
                            BlockState face = get(chunk, x, t, z), under = get(chunk, x, t - 1, z), deep = get(chunk, x, t - 4, z);
                            if (!solid(face)) face = GRAVEL;
                            if (!solid(under)) under = face;
                            if (!solid(deep)) deep = under;
                            set(chunk, x, t, z, under);
                            for (int y = t + 1; y < y1; y++) set(chunk, x, y, z, y >= y1 - 3 ? under : deep);
                            set(chunk, x, y1, z, face);
                            last = face;
                            apronCols++;
                        }
                        case WALL -> {
                            last = state[k];
                            for (int y = t - 2; y <= y1; y++) set(chunk, x, y, z, last);
                            dikeCols++;
                        }
                        default -> last = null;
                    }
                    if (last != null) {
                        floor.update(lx, y1, lz, last);
                        surface.update(lx, y1, lz, last);
                    }
                }
            }
            if (any) NECK_CHUNKS.increment();
        }
        NECK_COLUMNS.add(neckCols);
        DIKE_COLUMNS.add(dikeCols);
        APRON_COLUMNS.add(apronCols);
        BODY_COLUMNS.add(bodyCols);
        DROWNED_COLUMNS.add(drownedCols);
        NANOS.add(System.nanoTime() - t0);
    }

    /**
     * Whether a block is the country's rock a dike's body takes the place of where it is a column's top: the stone and
     * the geology's rocks, and the plains' sandstone, calcite and terracotta, which the stone's tag leaves out.
     */
    private static boolean hostRock(BlockState s) {
        return s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(net.minecraftforge.common.Tags.Blocks.STONE)
                || s.is(net.minecraftforge.common.Tags.Blocks.SANDSTONE) || s.is(BlockTags.TERRACOTTA)
                || s.is(Blocks.CALCITE) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE)
                || s.is(Blocks.COBBLED_DEEPSLATE);
    }

    /**
     * Whether a dike's body takes a block's place under a column's top block: any solid block, rock or soil, bar the
     * ores, the bedrock and a block with a block entity.
     */
    private static boolean bodyTakes(BlockState s) {
        return solid(s) && !s.hasBlockEntity() && !s.is(Blocks.BEDROCK)
                && !s.is(net.minecraftforge.common.Tags.Blocks.ORES);
    }

    private static boolean solid(BlockState s) {
        return !s.isAir() && s.getFluidState().isEmpty();
    }

    /** How far round a structure's pieces a dike's ridge sinks down to nothing, in blocks. */
    static final double STRUCTURE_FADE = 4.0;
    /** How far under a column's ground a structure's piece may lie and still keep a dike's ridge off it, in blocks. */
    static final int STRUCTURE_UNDER = 4;
    /** How far outside a large volcano's mountain a dike's ridge is gone, and over how many more it rises again. */
    static final double VOLCANO_GONE = 32.0, VOLCANO_FADE = 16.0;

    /**
     * How much of a dike's ridge may stand on each column of a chunk for the structures and the large volcanoes round
     * it, 0 to 1, or null where nothing holds it back. Once the whole chunk a structure reached into (bar a mineshaft)
     * and the chunk whose middle lay near a volcano's mountain lost their ridges: a wall stood to a chunk's edge and
     * stopped there, square. Now a column is held back by the distance to the pieces of the structures that stand at
     * or over its ground (those of this chunk and of the eight round it, so both sides of an edge see the same ones),
     * and to the volcano's mountain, each sinking the ridge smoothly to nothing. Structures and volcanoes only: blocks
     * of other chunks are never read.
     */
    private static float[] standShares(ChunkAccess chunk, net.minecraft.world.level.StructureManager structures,
                                       int minX, int minZ, int[] top) {
        float[] out = null;
        List<BoundingBox> boxes = new ArrayList<>();
        int pad = (int) Math.ceil(STRUCTURE_FADE) + 2;
        boolean blind = false;
        if (structures != null) {
            try {
                java.util.Set<net.minecraft.world.level.levelgen.structure.StructureStart> seen =
                        java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
                net.minecraft.world.level.ChunkPos here = chunk.getPos();
                for (int i = -1; i <= 1; i++) {
                    for (int j = -1; j <= 1; j++) {
                        net.minecraft.world.level.ChunkPos at = new net.minecraft.world.level.ChunkPos(here.x + i, here.z + j);
                        for (var start : structures.startsForStructure(at,
                                s -> s.type() != net.minecraft.world.level.levelgen.structure.StructureType.MINESHAFT)) {
                            if (!seen.add(start)) continue;
                            for (var piece : start.getPieces()) {
                                BoundingBox b = piece.getBoundingBox();
                                if (b.maxX() < minX - pad || b.minX() > minX + 15 + pad
                                        || b.maxZ() < minZ - pad || b.minZ() > minZ + 15 + pad) continue;
                                boxes.add(b);
                            }
                        }
                    }
                }
            } catch (RuntimeException e) {
                blind = true;
            }
        } else {
            blind = true;
        }
        if (blind) {
            // Where the structures cannot be asked (a generator not run by the game's own steps), the old rule.
            for (net.minecraft.world.level.levelgen.structure.Structure s : chunk.getAllReferences().keySet()) {
                if (s.type() != net.minecraft.world.level.levelgen.structure.StructureType.MINESHAFT) return new float[256];
            }
        }
        if (!boxes.isEmpty()) {
            out = new float[256];
            for (int lx = 0; lx < 16; lx++) {
                for (int lz = 0; lz < 16; lz++) {
                    int k = lx * 16 + lz, x = minX + lx, z = minZ + lz, t = top[k];
                    double share = 1.0;
                    for (BoundingBox b : boxes) {
                        if (b.maxY() < t - STRUCTURE_UNDER) continue;
                        double ox = Math.max(0, Math.max(b.minX() - x, x - b.maxX()));
                        double oz = Math.max(0, Math.max(b.minZ() - z, z - b.maxZ()));
                        share = Math.min(share, ramp((Math.sqrt(ox * ox + oz * oz) - 1.0) / STRUCTURE_FADE));
                    }
                    out[k] = (float) share;
                }
            }
        }
        ServerLevel level = overworld();
        if (level != null) {
            double mid = com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(level, minX + 8, minZ + 8);
            // The margin changes by at most a block a block: a chunk whose middle lies far enough out is clear.
            if (mid < VOLCANO_GONE + VOLCANO_FADE + 12) {
                if (out == null) {
                    out = new float[256];
                    java.util.Arrays.fill(out, 1f);
                }
                for (int lx = 0; lx < 16; lx++) {
                    for (int lz = 0; lz < 16; lz++) {
                        int k = lx * 16 + lz;
                        double m = com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(level, minX + lx, minZ + lz);
                        out[k] = (float) (out[k] * ramp((m - VOLCANO_GONE) / VOLCANO_FADE));
                    }
                }
            }
        }
        return out;
    }

    /**
     * How much of a dike's ridge stands on a column, 0 to 1: none off the land or on a valley's side (a step of more
     * than {@link #VALLEY_SIDE} to a neighbour; past the chunk's edge the neighbour's ground is the generator's own,
     * as the fill lays it, so both sides of an edge tell a valley's side alike); sinking smoothly down to nothing
     * towards a valley's floor (well under the plain's broad level, read from the chunk's corners). The water is the
     * shore's taper's ({@link NeckShape#shoreCap}).
     */
    private static double fade(int[] top, int lx, int lz, double[] plain, int minX, int minZ) {
        int t = top[lx * 16 + lz];
        if (t <= ReliefGround.SEA) return 0.0;
        if (Math.abs(topAt(top, minX, minZ, lx - 1, lz) - t) > VALLEY_SIDE) return 0.0;
        if (Math.abs(topAt(top, minX, minZ, lx + 1, lz) - t) > VALLEY_SIDE) return 0.0;
        if (Math.abs(topAt(top, minX, minZ, lx, lz - 1) - t) > VALLEY_SIDE) return 0.0;
        if (Math.abs(topAt(top, minX, minZ, lx, lz + 1) - t) > VALLEY_SIDE) return 0.0;
        double fx = (lx + 0.5) / 16.0, fz = (lz + 0.5) / 16.0;
        double level = (plain[0] * (1 - fx) + plain[1] * fx) * (1 - fz) + (plain[2] * (1 - fx) + plain[3] * fx) * fz;
        return ramp((t - (level - VALLEY_FLOOR)) / VALLEY_FADE);
    }

    /** A column's top block: the fill's own in the chunk, the generator's as the fill works it out past its edge. */
    private static int topAt(int[] top, int minX, int minZ, int lx, int lz) {
        if (lx >= 0 && lx < 16 && lz >= 0 && lz < 16) return top[lx * 16 + lz];
        return groundTop(minX + lx, minZ + lz);
    }

    /** The top block of a column's ground as the fill lays it, rivers cut in. */
    private static int groundTop(int x, int z) {
        return (int) Math.floor(com.jeladastudios.ftsgeology.worldgen.terrain.RiverDensity.cut(x, z, ReliefGround.groundAt(x, z)));
    }

    /**
     * Whether water stands over a column by the generator's own reckoning: the sea over the ground, or a river's or a
     * lake's water as RiverWater lays it (the network's water over its floor).
     */
    static boolean wetAt(int x, int z) {
        if (groundTop(x, z) <= ReliefGround.SEA - 1) return true;
        if (!RiverNetwork.ready()) return false;
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.distance() == Double.MAX_VALUE || a.sunk()) return false;
        return a.floor() <= Math.floor(a.water()) - 0.5;
    }

    /** How far along a dike's line the shore's taper looks for water, in blocks: past the tallest wall's taper. */
    static final int SHORE_REACH = 24;

    /** The first and the last block along a dike's line a chunk's columns lie at, by its corners. */
    private static int alongFrom(NeckShape.Candidate c, NeckShape.Dike d, int minX, int minZ) {
        double lo = Double.MAX_VALUE;
        for (int i = 0; i <= 1; i++) for (int j = 0; j <= 1; j++)
            lo = Math.min(lo, (minX + 16 * i - c.x()) * d.dirX() + (minZ + 16 * j - c.z()) * d.dirZ());
        return (int) Math.floor(lo) - 1;
    }

    private static int alongTo(NeckShape.Candidate c, NeckShape.Dike d, int minX, int minZ) {
        double hi = -Double.MAX_VALUE;
        for (int i = 0; i <= 1; i++) for (int j = 0; j <= 1; j++)
            hi = Math.max(hi, (minX + 16 * i - c.x()) * d.dirX() + (minZ + 16 * j - c.z()) * d.dirZ());
        return (int) Math.ceil(hi) + 1;
    }

    /**
     * How far along a dike's line each block from {@code from} to {@code to} lies from the nearest water on the line,
     * in blocks ({@link #SHORE_REACH} + 1 where none is that near). The line is asked every
     * {@link NeckShape#SHORE_STEP} blocks, at blocks counted from the neck's middle, so the chunks on both sides of an
     * edge ask the same places.
     */
    private static int[] shoreRun(NeckShape.Candidate c, NeckShape.Dike d, int from, int to) {
        int n = to - from + 1;
        boolean[] wet = new boolean[n];
        NeckShape.Profile p = d.profile();
        int first = Math.floorDiv(from + NeckShape.SHORE_STEP - 1, NeckShape.SHORE_STEP) * NeckShape.SHORE_STEP;
        for (int j = Math.max(first, 0); j <= to && j < p.size(); j += NeckShape.SHORE_STEP) {
            double along = j + 0.5;
            double line = NeckShape.wander(d, along) + p.shift(j);
            int x = (int) Math.floor(c.x() + d.dirX() * along - d.dirZ() * line);
            int z = (int) Math.floor(c.z() + d.dirZ() * along + d.dirX() * line);
            wet[j - from] = wetAt(x, z);
        }
        return NeckShape.shoreDistance(wet, SHORE_REACH);
    }

    /** How much of a ridge or of the outer talus stands on a column beside a river's channel or a lake, 0 to 1. */
    private static double riverFade(int x, int z) {
        if (!RiverNetwork.ready()) return 1.0;
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.distance() == Double.MAX_VALUE) return 1.0;
        double edge = a.lake() ? a.distance() : a.distance() - a.halfWidth();
        return ramp((edge - RIVER_BREAK) / RIVER_FADE);
    }

    /**
     * How far a column lies from a river's banks or a lake's water by the generator's own reckoning, as {@link #riverFade}
     * reads it, in blocks; very far where there is none or the rivers are not known. For {@code /geology find dike}.
     */
    public static double waterEdge(int x, int z) {
        if (!RiverNetwork.ready()) return Double.MAX_VALUE;
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.distance() == Double.MAX_VALUE) return Double.MAX_VALUE;
        return a.lake() ? a.distance() : a.distance() - a.halfWidth();
    }

    /**
     * How far a foothold by a dike keeps from the water, in blocks: past where a river breaks the ridge and its ridge
     * sinks down to it, and a few more, so the wall stands at its full height there and the player lands dry.
     */
    public static final double FOOT_WATER = RIVER_BREAK + RIVER_FADE + 4.0;

    /** A smooth step from 0 to 1 as {@code v} goes from 0 to 1. */
    static double ramp(double v) {
        if (v <= 0) return 0.0;
        if (v >= 1) return 1.0;
        return v * v * (3.0 - 2.0 * v);
    }

    private static BlockState screeBlock(double r) {
        if (r < 0.35) return GRAVEL;
        if (r < 0.6) return BASALT_X;
        if (r < 0.72) return BASALT_Z;
        if (r < 0.85) return COBBLE;
        if (r < 0.93) return TUFF;
        return SMOOTH;
    }

    private static BlockState get(ChunkAccess chunk, int x, int y, int z) {
        if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight()) return Blocks.AIR.defaultBlockState();
        return chunk.getSection(chunk.getSectionIndex(y)).getBlockState(x & 15, y & 15, z & 15);
    }

    private static void set(ChunkAccess chunk, int x, int y, int z, BlockState state) {
        if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight()) return;
        LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
        section.setBlockState(x & 15, y & 15, z & 15, state, false);
    }

    /** What the necks and the dikes cost and laid since the last asking (/geology debug cost), started again. */
    public static String summaryAndReset() {
        long n = CHUNKS.sum();
        if (n == 0) return "";
        String s = String.format(java.util.Locale.ROOT,
                "; necks: %d chunks with a neck, %d neck columns, %d dike columns, %d talus and flank columns, %d dike body columns, %d drowned ridge columns, %.3f ms a chunk",
                NECK_CHUNKS.sum(), NECK_COLUMNS.sum(), DIKE_COLUMNS.sum(), APRON_COLUMNS.sum(), BODY_COLUMNS.sum(),
                DROWNED_COLUMNS.sum(), NANOS.sum() / 1e6 / n);
        CHUNKS.reset();
        NECK_CHUNKS.reset();
        NECK_COLUMNS.reset();
        DIKE_COLUMNS.reset();
        APRON_COLUMNS.reset();
        BODY_COLUMNS.reset();
        DROWNED_COLUMNS.reset();
        NANOS.reset();
        return s;
    }
}
