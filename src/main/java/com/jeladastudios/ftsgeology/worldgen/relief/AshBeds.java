// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;

import java.util.ArrayList;
import java.util.List;

/**
 * Ash beds of past eruptions, buried in the country rock round the volcanoes that threw them out (worlds made since
 * {@link WorldgenRevision#ASH_BEDS}, the relief world only).
 *
 * <p>A great eruption leaves a sheet of ash over the land for hundreds of kilometres round, thick near the vent and
 * thinning outwards; the land goes on wearing down and filling up over it, and the sheet ends up as a pale ash bed
 * between the other rocks, cut through wherever a valley, a cave or a mine goes down to it. Geologists date and match
 * such beds over half a continent: the Lava Creek ash of Yellowstone's last caldera eruption lies in the sediments of
 * the Great Plains from Saskatchewan to Texas, and the Huckleberry Ridge ash of its first has been found from California
 * to the Gulf of Mexico (Izett and Wilcox 1982). So a pale ash bed in a cave wall tells a player that a volcano was
 * near, and thick beds, and several of them, that a great one was.</p>
 *
 * <h2>Welded near the caldera</h2>
 * Close to Yellowstone its great eruptions did not only rain ash: they poured out ash flows, which ran over the ground
 * in every way from the caldera, whatever the wind, and came to rest so hot that a thick sheet sagged and welded into
 * hard rock, its pumice squashed into dark lenses: the Huckleberry Ridge and Lava Creek Tuffs are such welded sheets,
 * hundreds of metres thick by the caldera (Christiansen 2001). A sheet welds only where it is thick enough to keep its
 * heat, and never at its top, which cooled against the air. So in the game a bed of two or three blocks within
 * {@link #WELDED_REACH} of the rim (measured over the ground, not stretched by the wind) is welded tuff in all but its top
 * block, which stays ash; a thinner bed, a bed further out and every bed of the other volcanoes are ash beds. The near
 * beds' thickness falls to two blocks one to two kilometres out, so welded tuff marks the caldera's own country and the
 * ash beds the far one.</p>
 *
 * <h2>Yellowstone's three</h2>
 * One bed for each of the caldera's three eruptions (Christiansen 2001), from the oldest, deepest: the Huckleberry Ridge
 * (2.08 million years ago, some 2,500 cubic kilometres), the Mesa Falls (1.30, some 280) and the Lava Creek (0.63, some
 * 1,000). How thick a bed is falls off with distance from the caldera's rim as two exponentials, a steep one near the
 * vent and a gentle one far off, the way real fall deposits thin (Pyle 1989; Bonadonna and Houghton 2005): measured
 * isopachs thin exponentially with the square root of the area they enclose, and the distal part of a large eruption
 * thins far more slowly than its proximal part. Each is drawn out downwind, east, the way the westerlies carried
 * Yellowstone's ash; the biggest reaches furthest. In the game: three beds, two or three blocks each, by the rim; one or
 * two thin ones two kilometres off; a patchy single bed, here and gone, as far as seven or ten kilometres downwind. The
 * blocks are ten metres each in this world, so the beds are thicker than real ash at those distances: they are drawn to
 * be found, the way the caldera itself is drawn at a third of its size.</p>
 *
 * <h2>A stratovolcano's</h2>
 * A large stratovolcano or caldera elsewhere has two or three thinner beds of its own, younger and so shallower, out to
 * one and a half or two and a half of its mountain's reach (Mount St Helens' 1980 ash is centimetres thick a few hundred
 * kilometres off; Mount Mazama's of 7,700 years ago, a caldera's, covers eight states). They follow the mountain's own
 * prevailing wind, the one its generated tephra fan lies by. Shields and fissures, which erupt little ash, have none.
 *
 * <h2>Where the beds lie</h2>
 * Under the broad lie of the land ({@link ReliefGround#broadAt}: the large form, without the real ground's texture or the
 * valleys cut into it), a fixed depth for each bed's age, about fifteen blocks for every million years plus nine: a
 * hundred and fifty metres a million years, a slow continental basin's rate of filling. So the beds run nearly level
 * under the country and a river's valley, a ravine or a hollow cuts down through them and shows them in its side,
 * as they show in real valley walls, where a bed that simply followed the ground at a fixed depth would have dived
 * under every valley and never come out. A slow wave of a couple of blocks keeps a bed from lying perfectly parallel
 * to the surface over it, and a patch field breaks a thin bed up: a bed half a block thick on average is a bed of one
 * block over half the ground and missing from the rest, as eroded and scattered distal ash is.
 *
 * <h2>What it turns</h2>
 * Only plain host rock is turned: the lithology's ordinary rocks (its tuff too) and plain stone, never calcite, basalt, smooth
 * basalt or blackstone, which other work lays on purpose too (a geode's shell, a lava tube's lining, an ore body's
 * halo, a ruined portal), nor ore, soil, water or the river's beds. Not inside Yellowstone's ring, where the caldera's
 * own rock is, nor in a chunk its magma's conduits reach; not round a volcano's middle, where its pipe is; not under
 * the sea.
 *
 * <p>Yellowstone's beds are laid first of the chunk's own geology ({@code GeologyFeature.generate}), which the relief
 * world runs in the fill's task, after the surface and the carvers: before the ore bodies, the lava tubes, the karst,
 * every structure, the geodes and every feature, so all of those are written over the beds and none is turned,
 * whatever order the chunks round it are decorated in. A large volcano's beds wait for its cell and are laid by the
 * volcano feature, before its mountain; there only the plain host rock above is turned, and not in a chunk a
 * structure other than a mineshaft reaches into. One column at a time, reading only the chunk itself and pure functions of the place.</p>
 */
public final class AshBeds {

    private AshBeds() {}

    /**
     * One eruption's bed: its age (millions of years) and how its thickness falls off. Thickness in blocks at a distance
     * {@code r} from the vent's rim, downwind-corrected: {@code near * exp(-r / nearFall) + far * exp(-r / farFall)}.
     */
    public record Eruption(String name, double age, double near, double nearFall, double far, double farFall) {
        /** How thick the bed lies at {@code r} blocks from the rim, downwind-corrected, in blocks (a mean, not whole). */
        public double thickness(double r) {
            return near * Math.exp(-r / nearFall) + (far > 0 ? far * Math.exp(-r / farFall) : 0.0);
        }

        /** How far out, downwind-corrected, the bed is still thick enough to be laid anywhere ({@link #THINNEST}). */
        public double reach() {
            double lo = 0, hi = 200_000;
            for (int i = 0; i < 60; i++) {
                double mid = (lo + hi) / 2;
                if (thickness(mid) >= THINNEST) lo = mid; else hi = mid;
            }
            return lo;
        }
    }

    /**
     * Yellowstone's three, oldest first. The near terms are what the rim holds; the far terms set how far the bed reaches,
     * by size: the Huckleberry Ridge furthest, the Mesa Falls, a tenth of its volume, least.
     */
    public static final Eruption[] YELLOWSTONE = {
            new Eruption("Huckleberry Ridge", 2.08, 2.0, 700, 1.4, 3200),
            new Eruption("Mesa Falls", 1.30, 1.3, 450, 0.6, 1500),
            new Eruption("Lava Creek", 0.63, 1.7, 600, 1.1, 2600),
    };

    /** A mean thickness under this is no bed at all, blocks. */
    public static final double THINNEST = 0.15;
    /** The most blocks one bed is. */
    public static final int THICKEST = 3;
    /**
     * Blocks of burial a million years, and the least a bed lies under the broad surface. The broad surface stands over
     * the real ground by nought to twenty blocks (the texture's hollows, the valleys), so the youngest bed lies some five
     * to eighteen blocks under the ground: under the soil, and still above most of the ground a cave reaches.
     */
    public static final double PER_MA = 15.0, YELLOWSTONE_TOP = 9.0, VOLCANO_TOP = 9.0;
    /**
     * How much further downwind the ash goes than across the wind, as a share: a bed reaches {@code 1 + stretch} times
     * as far downwind and {@code 1 - stretch} times as far upwind (see {@link #effective}).
     */
    public static final double YELLOWSTONE_STRETCH = 0.45, VOLCANO_STRETCH = 0.6;
    /**
     * Within this of Yellowstone's rim, blocks over the ground (not wind-corrected: the ash flows ran every way), a bed
     * of {@link #WELDED_LEAST} blocks or more is welded tuff below its top block.
     */
    public static final double WELDED_REACH = 3000.0;
    /** The fewest blocks a bed is welded at: a thinner sheet lost its heat before it could weld. */
    public static final int WELDED_LEAST = 2;

    /**
     * How many of a bed's blocks, from its foot, are welded tuff: all but the top one of a Yellowstone bed at least
     * {@link #WELDED_LEAST} thick within {@link #WELDED_REACH} of the rim, none of any other.
     */
    public static int welded(boolean yellowstone, double fromRim, int blocks) {
        if (!yellowstone || fromRim > WELDED_REACH || blocks < WELDED_LEAST) return 0;
        return blocks - 1;
    }

    /** Inside this of Yellowstone's ring (1 at its wall) no bed: the caldera's own rock and its wall. */
    public static final double RING_FROM = 1.12;
    /** Round a volcano's middle no bed, as a share of its mountain's reach: its pipe and the rock it baked. */
    public static final double PIPE_CLEAR = 0.15;
    /** A large volcano's beds: at its middle, how thick, and over what share of its reach they thin by e. */
    public static final double STRATO_NEAR = 2.6, CALDERA_NEAR = 3.2, VOLCANO_FALL = 0.55;
    /** How the beds wander: blocks either way, over what length; how large the patches a thin bed breaks into. */
    static final double WAVE = 2.0, WAVE_SCALE = 180.0, PATCH_SCALE = 22.0;

    /**
     * Distance corrected for the wind: {@code r / (1 + stretch * along)}, {@code along} the cosine between the wind and
     * the way out from the vent. Downwind a bed reaches {@code 1 + stretch} times as far as across the wind, upwind
     * {@code 1 - stretch} times as far: an egg with the vent near its blunt end, as real isopachs are drawn.
     */
    public static double effective(double r, double along, double stretch) {
        return r / (1.0 + stretch * along);
    }

    /** The depth a bed of this age lies at under the broad surface, blocks. */
    public static int depth(double age, double top) {
        return (int) Math.round(top + PER_MA * age);
    }

    /**
     * Whole blocks of a bed of mean thickness {@code t} at a place whose patch value is {@code u} (0 to 1): a bed of 1.4
     * is one block where {@code u} is under 0.6 and two where over, so over the ground it averages near its mean.
     */
    public static int blocks(double t, double u) {
        if (t < THINNEST) return 0;
        return Math.min(THICKEST, (int) Math.floor(t + u));
    }

    /** The patch value of a place for one bed, 0 to 1. */
    static double patch(int x, int z, long salt) {
        int ox = (int) (salt & 0xFFFF) - 32768, oz = (int) ((salt >>> 16) & 0xFFFF) - 32768;
        return Math.max(0.0, Math.min(0.999, 0.5 + 0.5 * ValueNoise.noise(x + ox, z + oz, PATCH_SCALE)));
    }

    /** A bed's slow wave, blocks either way. */
    static int wave(int x, int z, long salt) {
        int ox = (int) ((salt >>> 32) & 0xFFFF) - 32768, oz = (int) ((salt >>> 48) & 0xFFFF) - 32768;
        return (int) Math.round(WAVE * ValueNoise.noise(x + ox, z + oz, WAVE_SCALE));
    }

    /**
     * One bed at a column: where its foot lies under the broad surface, how many blocks, how many of those from the foot
     * are welded tuff ({@link #welded}), and whose.
     */
    public record Bed(int under, int blocks, int welded, String source, double thickness) {}

    /** A source of beds near a chunk: a vent, a wind, and how far out each of its eruptions reaches. */
    record Source(String name, double x, double z, double windX, double windZ, double stretch, double clear,
                  double ringTurn, boolean yellowstone, Eruption[] eruptions, int[] depths, long seed) {}

    /** The beds a column holds from the sources, those with any block, into {@code out}. */
    static void bedsAt(List<Source> sources, int x, int z, List<Bed> out) {
        for (Source s : sources) {
            double dx = x - s.x, dz = z - s.z, r = Math.hypot(dx, dz);
            double fromRim;
            if (s.yellowstone) {
                double c = Math.cos(s.ringTurn), n = Math.sin(s.ringTurn);
                double u = dx * c - dz * n, v = dx * n + dz * c;
                double e = ReliefYellowstone.ring(u, v);
                if (e < RING_FROM) continue;
                fromRim = r * (1.0 - 1.0 / e);
            } else {
                if (r < s.clear) continue;
                fromRim = r;
            }
            double along = r > 1e-6 ? (dx * s.windX + dz * s.windZ) / r : 0.0;
            double re = effective(fromRim, along, s.stretch);
            // One wave for all of a source's beds: the ground that sagged or rose under them bent them together, so they
            // keep their spacing and never run into one another.
            int bend = Integer.MIN_VALUE;
            for (int k = 0; k < s.eruptions.length; k++) {
                Eruption e = s.eruptions[k];
                double t = e.thickness(re);
                if (t < THINNEST) continue;
                long salt = SeedHash.mix(s.seed ^ (0x5A17L + 0x9E3779B97F4A7C15L * (k + 1)));
                int n = blocks(t, patch(x, z, salt));
                if (n <= 0) continue;
                if (bend == Integer.MIN_VALUE) bend = wave(x, z, s.seed);
                out.add(new Bed(s.depths[k] - bend, n, welded(s.yellowstone, fromRim, n), s.name + " " + e.name, t));
            }
        }
    }

    // === In the world =====================================================

    /**
     * The lithology's rocks a bed leaves as they are: the caldera's altered rock, and those laid on purpose. Tuff is
     * turned: the beds are their own blocks, and a bed running through a volcanic pile's tuff bands shows through them.
     */
    static final java.util.Set<com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock> KEPT = java.util.EnumSet.of(
            com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.ALTERED_RHYOLITE,
            com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.CALCITE,
            com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.BASALT,
            com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.SMOOTH_BASALT,
            com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.BLACKSTONE);

    /**
     * The rocks a bed turns: the lithology's own and plain stone; not the caldera's altered rock and not the rocks other
     * work also lays on purpose (calcite, basalt, smooth basalt, blackstone), so a bed never cuts one of those even where
     * something laid it before the beds. A bed is ash bed, or welded tuff near Yellowstone.
     */
    static final class Rocks {
        static final java.util.Set<net.minecraft.world.level.block.Block> TURNED = rocks(false);
        /** The same in worlds since PALE_BELTS, whose red beds are plain terracotta. */
        static final java.util.Set<net.minecraft.world.level.block.Block> TURNED_PALE = rocks(true);
        static final net.minecraft.world.level.block.state.BlockState ASH =
                com.jeladastudios.ftsgeology.registry.ModBlocks.ASH_BED.get().defaultBlockState();
        static final net.minecraft.world.level.block.state.BlockState WELDED =
                com.jeladastudios.ftsgeology.registry.ModBlocks.WELDED_TUFF.get().defaultBlockState();

        /** The set for the running world. */
        static java.util.Set<net.minecraft.world.level.block.Block> turned() {
            return WorldgenRevision.has(WorldgenRevision.PALE_BELTS) ? TURNED_PALE : TURNED;
        }

        private static java.util.Set<net.minecraft.world.level.block.Block> rocks(boolean pale) {
            java.util.Set<net.minecraft.world.level.block.Block> s = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock r
                    : com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock.values()) {
                s.add(com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.blockOf(r, pale).getBlock());
            }
            for (com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Rock r : KEPT) {
                s.remove(com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.blockOf(r, pale).getBlock());
            }
            return s;
        }
    }

    /** Whether the running world has the beds. */
    public static boolean on() {
        return Relief.active() && WorldgenRevision.has(WorldgenRevision.ASH_BEDS)
                && com.jeladastudios.ftsgeology.config.GeyserConfig.LITHOLOGY.get();
    }

    /** The sources whose beds may reach into a chunk; empty nearly everywhere. */
    static List<Source> sources(net.minecraft.server.level.ServerLevel level, net.minecraft.world.level.ChunkPos cp) {
        return sources(level, cp, true, true);
    }

    /** The same, Yellowstone's and the large volcanoes' asked for apart (see {@link #layYellowstone}). */
    static List<Source> sources(net.minecraft.server.level.ServerLevel level, net.minecraft.world.level.ChunkPos cp,
                                boolean yellowstone, boolean volcanoes) {
        List<Source> out = new ArrayList<>(2);
        double mx = cp.getMiddleBlockX(), mz = cp.getMiddleBlockZ();
        ReliefYellowstone.Site y = yellowstone ? ReliefYellowstone.site() : null;
        if (y != null) {
            double r = Math.hypot(mx - y.x(), mz - y.z());
            double reach = YELLOWSTONE_REACH * (1.0 + YELLOWSTONE_STRETCH) + ReliefYellowstone.HALF_LONG + 32;
            // A chunk the magma's conduits reach is left as it is: they rise from under the caldera to its ring's vents.
            if (r <= reach && !(r < ReliefYellowstone.HALF_LONG * 1.7 && ReliefMagma.near(cp.getMinBlockX(), cp.getMinBlockZ()).length > 0)) {
                int[] depths = new int[YELLOWSTONE.length];
                for (int k = 0; k < depths.length; k++) depths[k] = depth(YELLOWSTONE[k].age(), YELLOWSTONE_TOP);
                out.add(new Source("Yellowstone", y.x(), y.z(), 1.0, 0.0, YELLOWSTONE_STRETCH, 0.0, y.turn(), true,
                        YELLOWSTONE, depths, SeedHash.mix(Relief.seed() ^ 0xA5B3D5L)));
            }
        }
        if (volcanoes && com.jeladastudios.ftsgeology.config.GeyserConfig.LARGE_VOLCANOES.get()) {
            for (com.jeladastudios.ftsgeology.volcano.VolcanoField.Site s
                    : com.jeladastudios.ftsgeology.volcano.VolcanoField.sitesAround(level, cp)) {
                Source v = volcano(s);
                if (v == null) continue;
                double far = 0;
                for (Eruption e : v.eruptions) far = Math.max(far, e.reach());
                if (Math.hypot(mx - s.x(), mz - s.z()) <= far * (1.0 + VOLCANO_STRETCH) + 32) out.add(v);
            }
        }
        return out;
    }

    /** How far out, downwind-corrected, the furthest of Yellowstone's beds reaches. */
    static final double YELLOWSTONE_REACH = maxReach(YELLOWSTONE);

    private static double maxReach(Eruption[] es) {
        double far = 0;
        for (Eruption e : es) far = Math.max(far, e.reach());
        return far;
    }

    /**
     * A large volcano's own beds, or null for one that has none: a stratovolcano's two and a caldera's three, on land;
     * their ages from its seed, the youngest a few tens of thousands of years, the oldest up to nearly a million.
     */
    static Source volcano(com.jeladastudios.ftsgeology.volcano.VolcanoField.Site s) {
        if (s.setting() != com.jeladastudios.ftsgeology.volcano.VolcanoSetting.LAND) return null;
        boolean caldera = s.type() == com.jeladastudios.ftsgeology.volcano.VolcanoType.CALDERA;
        if (!caldera && s.type() != com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO) return null;
        int reach = Math.max(80, s.edificeReach());
        return volcano(s.x(), s.z(), reach, caldera, s.seed());
    }

    /** The same from the volcano's middle, its mountain's reach, its kind and its seed: a pure function of them. */
    static Source volcano(int x, int z, int reach, boolean caldera, long seed) {
        long h = SeedHash.mix(seed ^ 0xA5BEDL);
        Eruption[] es = volcanoEruptions(reach, caldera, h);
        int[] depths = new int[es.length];
        for (int k = 0; k < es.length; k++) depths[k] = depth(es[k].age(), VOLCANO_TOP);
        double[] w = com.jeladastudios.ftsgeology.volcano.VolcanoEruption.wind(new net.minecraft.core.BlockPos(x, 0, z));
        return new Source(caldera ? "Caldera" : "Stratovolcano", x, z, w[0], w[1], VOLCANO_STRETCH, PIPE_CLEAR * reach,
                0.0, false, es, depths, h);
    }

    /**
     * A large volcano's eruptions, youngest first: a stratovolcano's two, a caldera's three, some four hundred thousand
     * years apart, their ages from {@code h}; the older a little the thinner, the latest being what the mountain is now.
     */
    static Eruption[] volcanoEruptions(int reach, boolean caldera, long h) {
        int n = caldera ? 3 : 2;
        Eruption[] es = new Eruption[n];
        for (int k = 0; k < n; k++) {
            double age = 0.05 + 0.4 * k + 0.1 * SeedHash.rand01(SeedHash.mix(h + k));
            double near = (caldera ? CALDERA_NEAR : STRATO_NEAR) * (1.0 - 0.12 * k);
            es[k] = new Eruption("bed " + (k + 1), age, near, VOLCANO_FALL * reach, 0.0, 1.0);
        }
        return es;
    }

    private static final java.util.concurrent.atomic.LongAdder CHUNKS = new java.util.concurrent.atomic.LongAdder(),
            LAID = new java.util.concurrent.atomic.LongAdder();

    /** Chunks the beds were laid in and blocks turned, since the server started. */
    public static String summary() {
        return "ash beds: " + CHUNKS.sum() + " chunks, " + LAID.sum() + " blocks";
    }

    /**
     * Lays Yellowstone's beds in a chunk being generated, first of its own geology: before its ore bodies, lava tubes and
     * karst, its structures, geodes and features. Yellowstone's place is a pure function of the world, so this asks
     * nothing it would have to wait for; the relief world runs it in the fill's task.
     *
     * @return the blocks turned
     */
    public static int layYellowstone(net.minecraft.world.level.WorldGenLevel level, net.minecraft.world.level.ChunkPos cp) {
        if (!on()) return 0;
        return lay(level, cp, sources(level.getLevel(), cp, true, false));
    }

    /**
     * Lays the large volcanoes' beds, from the volcano feature before any mountain goes up in the chunk. Their places
     * come from the volcano cells, which can take a second to work out and are worked out there anyway; asked for in the
     * fill they held every fill task of a cell waiting on it. Later than Yellowstone's, so the ore bodies, tubes,
     * structures and geodes are already down: only the plain host rock is turned (Rocks), and a chunk a structure
     * other than a mineshaft reaches into is left out.
     *
     * @return the blocks turned
     */
    public static int layVolcanoes(net.minecraft.world.level.WorldGenLevel level, net.minecraft.world.level.ChunkPos cp) {
        if (!on() || !com.jeladastudios.ftsgeology.config.GeyserConfig.LARGE_VOLCANOES.get()) return 0;
        List<Source> sources = sources(level.getLevel(), cp, false, true);
        if (sources.isEmpty()) return 0;
        if (structureIn(level.getChunk(cp.x, cp.z))) return 0;
        return lay(level, cp, sources);
    }

    /**
     * Whether a structure reaches into the chunk, mineshafts aside: they run under most of the world, and what they lay
     * (planks, fences, rails, cobwebs, their tunnels' air) is nothing a bed turns, so left out for them a volcano's
     * beds were missing from most chunks round it.
     */
    private static boolean structureIn(net.minecraft.world.level.chunk.ChunkAccess chunk) {
        for (net.minecraft.world.level.levelgen.structure.Structure s : chunk.getAllReferences().keySet()) {
            if (s.type() != net.minecraft.world.level.levelgen.structure.StructureType.MINESHAFT) return true;
        }
        return false;
    }

    /**
     * Lays the given sources' beds in the chunk. Reads and writes only the chunk itself; the broad surface is a pure
     * function of the place, read at the chunk's four corners and laid between them, so two chunks side by side agree
     * along their edge.
     */
    private static int lay(net.minecraft.world.level.WorldGenLevel level, net.minecraft.world.level.ChunkPos cp,
                           List<Source> sources) {
        if (sources.isEmpty()) return 0;
        net.minecraft.world.level.chunk.ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        int minX = cp.getMinBlockX(), minZ = cp.getMinBlockZ();
        // The corners' broad surface only once a column has a bed: far out most chunks have none.
        double b00 = Double.NaN, b10 = 0, b01 = 0, b11 = 0;
        int bottom = chunk.getMinBuildHeight(), top = chunk.getMaxBuildHeight() - 1;
        List<Bed> beds = new ArrayList<>(6);
        net.minecraft.core.BlockPos.MutableBlockPos at = new net.minecraft.core.BlockPos.MutableBlockPos();
        int laid = 0;
        java.util.Set<net.minecraft.world.level.block.Block> turned = Rocks.turned();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                beds.clear();
                bedsAt(sources, minX + dx, minZ + dz, beds);
                if (beds.isEmpty()) continue;
                if (b00 != b00) {
                    b00 = ReliefGround.broadAt(minX, minZ);
                    b10 = ReliefGround.broadAt(minX + 16, minZ);
                    b01 = ReliefGround.broadAt(minX, minZ + 16);
                    b11 = ReliefGround.broadAt(minX + 16, minZ + 16);
                }
                double fx = dx / 16.0, fz = dz / 16.0;
                double broad = (b00 * (1 - fx) + b10 * fx) * (1 - fz) + (b01 * (1 - fx) + b11 * fx) * fz;
                // Not under the sea: its floor is its own.
                if (broad < ReliefGround.SEA + 1) continue;
                int surface = (int) Math.floor(broad);
                for (Bed b : beds) {
                    int foot = surface - b.under();
                    for (int y = foot; y < foot + b.blocks(); y++) {
                        if (y <= bottom + 5 || y > top) continue;
                        net.minecraft.world.level.chunk.LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
                        if (section.hasOnlyAir()) continue;
                        if (!turned.contains(section.getBlockState(dx, y & 15, dz).getBlock())) continue;
                        // Through the chunk, not its section: a chunk already in the world is marked changed too.
                        chunk.setBlockState(at.set(minX + dx, y, minZ + dz), y - foot < b.welded() ? Rocks.WELDED : Rocks.ASH, false);
                        laid++;
                    }
                }
            }
        }
        if (laid > 0) {
            CHUNKS.increment();
            LAID.add(laid);
        }
        return laid;
    }

    /** What a column holds, for {@code /geology debug ashbeds}: each bed's source, mean thickness, blocks and height. */
    public static List<String> describe(net.minecraft.server.level.ServerLevel level, int x, int z) {
        List<String> lines = new ArrayList<>();
        if (!on()) {
            lines.add("No ash beds in this world (relief world made at revision " + WorldgenRevision.ASH_BEDS + " or later only).");
            return lines;
        }
        net.minecraft.world.level.ChunkPos cp = new net.minecraft.world.level.ChunkPos(x >> 4, z >> 4);
        List<Source> sources = sources(level, cp);
        double broad = ReliefGround.broadAt(x, z);
        lines.add(String.format(java.util.Locale.ROOT, "Ash beds at %d, %d: broad surface y %.1f, %d source(s) near",
                x, z, broad, sources.size()));
        for (Source s : sources) {
            lines.add(String.format(java.util.Locale.ROOT, "  %s at %d, %d: %d blocks away",
                    s.name, (int) s.x, (int) s.z, (int) Math.hypot(x - s.x, z - s.z)));
        }
        List<Bed> beds = new ArrayList<>();
        if (broad >= ReliefGround.SEA + 1) bedsAt(sources, x, z, beds);
        if (beds.isEmpty()) lines.add("  no bed in this column");
        for (Bed b : beds) {
            int foot = (int) Math.floor(broad) - b.under();
            lines.add(String.format(java.util.Locale.ROOT, "  %s: mean %.2f blocks, here %d (%d welded), y %d to %d",
                    b.source(), b.thickness(), b.blocks(), b.welded(), foot, foot + b.blocks() - 1));
        }
        return lines;
    }
}
