// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.Role;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

import java.util.Map;
import java.util.stream.Stream;

/**
 * The biome source of the mod's world type: a thin layer over whatever source the world already had. It asks the
 * parent first and answers for itself only where {@link GeologyRoles} has something to say. Everywhere else the
 * parent's biome stands, so a vanilla world stays a vanilla world and a terrain mod's biomes survive being
 * wrapped.
 *
 * <p>One rule keeps it honest: a land biome never replaces a river, a beach or the sea, and a sea biome never
 * replaces land. The water network and the coastline belong to the parent.</p>
 */
public class GeologyBiomeSource extends BiomeSource {

    public static final Codec<GeologyBiomeSource> CODEC = RecordCodecBuilder.create(i -> i.group(
            BiomeSource.CODEC.fieldOf("parent").forGetter(s -> s.parent),
            Codec.unboundedMap(Codec.STRING, Biome.CODEC).fieldOf("biomes").forGetter(s -> s.byRole)
    ).apply(i, GeologyBiomeSource::new));

    private final BiomeSource parent;
    private final Map<String, Holder<Biome>> byRole;
    private final Holder<Biome>[] roles;
    /** The biome a river runs in, under the map key {@code river}. Null in a preset that does not name one. */
    private final Holder<Biome> river;
    /** Everest, K2 and the Matterhorn, in the order {@link DemLibrary#LANDMARKS} counts them. */
    private final Holder<Biome>[] landmarks;
    /** The altitude belts, foot to top ({@link AltitudeBelts}); null where the world's preset names none, as an old one. */
    private final Holder<Biome>[] belts;
    /**
     * The lake biomes by {@link LakeBiomes.Kind} (LAKE_BIOMES); null where the world's preset does not name them all, as
     * every world made before them: its preset is kept in its level data, so an old world never asks for them.
     */
    private final Holder<Biome>[] lakes;
    /** A quart column in a lake's water, and one on its shore, for each kind: the answers {@link #lakeCell} keeps. */
    private final LakeCell[] lakeWater, lakeShore;
    /**
     * The larch forest and the autumn forest by {@link com.jeladastudios.ftsgeology.worldgen.tree.WoodStands.Kind}
     * (BIG_TREES); null where the world's preset does not name them both, as every world made before them.
     */
    private final Holder<Biome>[] woodland;

    @SuppressWarnings("unchecked")
    public GeologyBiomeSource(BiomeSource parent, Map<String, Holder<Biome>> byRole) {
        this.parent = parent;
        this.byRole = byRole;
        this.roles = new Holder[Role.values().length];
        for (Role r : Role.values()) roles[r.ordinal()] = byRole.get(r.key);
        this.river = byRole.get("river");
        @SuppressWarnings("unchecked")
        Holder<Biome>[] marks = new Holder[DemLibrary.LANDMARKS.length];
        for (int i = 0; i < marks.length; i++) marks[i] = byRole.get(DemLibrary.LANDMARKS[i]);
        this.landmarks = marks;
        @SuppressWarnings("unchecked")
        Holder<Biome>[] b = new Holder[AltitudeBelts.Belt.values().length];
        boolean all = true;
        for (AltitudeBelts.Belt belt : AltitudeBelts.Belt.values()) {
            b[belt.ordinal()] = byRole.get(belt.key);
            if (b[belt.ordinal()] == null) all = false;
        }
        this.belts = all ? b : null;
        @SuppressWarnings("unchecked")
        Holder<Biome>[] l = new Holder[LakeBiomes.Kind.values().length];
        boolean allLakes = true;
        for (LakeBiomes.Kind kind : LakeBiomes.Kind.values()) {
            l[kind.ordinal()] = byRole.get(kind.key);
            // A world made between the lake biomes and the glacial one has no such name in its preset, and no such lake.
            if (l[kind.ordinal()] == null && kind != LakeBiomes.Kind.GLACIAL) allLakes = false;
        }
        this.lakes = allLakes ? l : null;
        this.lakeWater = new LakeCell[l.length];
        this.lakeShore = new LakeCell[l.length];
        for (int i = 0; i < l.length; i++) {
            lakeWater[i] = new LakeCell(l[i], true);
            lakeShore[i] = new LakeCell(l[i], false);
        }
        @SuppressWarnings("unchecked")
        Holder<Biome>[] w = new Holder[com.jeladastudios.ftsgeology.worldgen.tree.WoodStands.Kind.values().length];
        boolean allWoods = true;
        for (var kind : com.jeladastudios.ftsgeology.worldgen.tree.WoodStands.Kind.values()) {
            w[kind.ordinal()] = byRole.get(kind.key);
            if (w[kind.ordinal()] == null) allWoods = false;
        }
        this.woodland = allWoods ? w : null;
    }

    /** The same roles over another parent's biomes: a terrain mod's overworld list, when it brings one. */
    public GeologyBiomeSource withParent(BiomeSource other) {
        return new GeologyBiomeSource(other, byRole);
    }

    /**
     * This mod's source out of a generator's: the source itself, or the one inside it where another mod has put its own
     * round the world's (Blueprint does, for a pack with biome slices: its source keeps the world's own and asks it
     * for every place its slices leave alone). Null where the world's biomes are not the mod's. Asked of the outer source
     * only, the mod took its own world for somebody else's there, and a volcano's ground and TerraBlender's regions were
     * left out without a word.
     */
    public static GeologyBiomeSource of(BiomeSource source) {
        // Only in a world made since (WRAPPED_SOURCES): an older one took its wrapped source for another's, and stays so.
        if (!WorldgenRevision.has(WorldgenRevision.WRAPPED_SOURCES)) return source instanceof GeologyBiomeSource ours ? ours : null;
        for (int depth = 0; depth < 3 && source != null; depth++) {
            if (source instanceof GeologyBiomeSource ours) return ours;
            source = inner(source);
        }
        return null;
    }

    /** The field a wrapping source keeps the wrapped one in, by its class; empty for a class that keeps none. */
    private static final java.util.concurrent.ConcurrentHashMap<Class<?>, java.util.Optional<java.lang.reflect.Field>> INNER =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static BiomeSource inner(BiomeSource outer) {
        Class<?> type = outer.getClass();
        // Vanilla's sources wrap nothing.
        if (type.getName().startsWith("net.minecraft.")) return null;
        java.util.Optional<java.lang.reflect.Field> field = INNER.computeIfAbsent(type, t -> {
            try {
                for (java.lang.reflect.Field f : t.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || !BiomeSource.class.isAssignableFrom(f.getType())) continue;
                    f.setAccessible(true);
                    return java.util.Optional.of(f);
                }
            } catch (RuntimeException | LinkageError e) {
                // Not to be opened: taken as a source that wraps nothing.
            }
            return java.util.Optional.empty();
        });
        if (field.isEmpty()) return null;
        try {
            return (BiomeSource) field.get().get(outer);
        } catch (IllegalAccessException | RuntimeException e) {
            return null;
        }
    }

    public BiomeSource parent() {
        return parent;
    }

    /**
     * The source another mod's source keeps inside its own (see {@link #of}); null for vanilla's, which wrap nothing, and
     * for a source that keeps none. For a mod that has to find the climate's source under the one it is handed.
     */
    public static BiomeSource wrappedIn(BiomeSource outer) {
        return outer == null ? null : inner(outer);
    }

    @Override
    protected Codec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.concat(parent.possibleBiomes().stream(), byRole.values().stream()).distinct();
    }

    /**
     * /locate, without freezing the server. The search asks for a biome every 32 blocks out to 6400 and at every 64
     * of height -- millions of columns -- and a column's biome here asks the river network whether a channel runs
     * through it, which, where no chunk has been made yet, works out a whole square of rivers. So the search reads only
     * the rivers already worked out; and when it wants one of the mod's own biomes, which are all of the surface, it
     * looks at one height above the ground instead of every height down to the bottom of the world.
     */
    @Override
    public com.mojang.datafixers.util.Pair<net.minecraft.core.BlockPos, Holder<Biome>> findClosestBiome3d(
            net.minecraft.core.BlockPos origin, int radius, int horizontalStep, int verticalStep,
            java.util.function.Predicate<Holder<Biome>> wanted, Climate.Sampler sampler,
            net.minecraft.world.level.LevelReader level) {
        // A biome looked for on the server's thread (a compass, /locate) reads the relief world's true ground, not its
        // light tiles (see ServerThreadGround).
        com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.enterExact();
        try {
            return closest3d(origin, radius, horizontalStep, verticalStep, wanted, sampler, level);
        } finally {
            com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.exitExact();
        }
    }

    private com.mojang.datafixers.util.Pair<net.minecraft.core.BlockPos, Holder<Biome>> closest3d(
            net.minecraft.core.BlockPos origin, int radius, int horizontalStep, int verticalStep,
            java.util.function.Predicate<Holder<Biome>> wanted, Climate.Sampler sampler,
            net.minecraft.world.level.LevelReader level) {
        // Searched on the ground unless what is wanted lives underground: a desert looked for at fifteen heights a
        // column took three minutes over the tall world and found none (round 167). Read off this source's own list in a
        // world with other mods' cave biomes (MOD_CAVE_BIOMES): Alex's Caves adds its caves to the world's source, not to
        // the climate's under it, and its caves were looked for on the ground, where they never are.
        java.util.Set<Holder<Biome>> listed = WorldgenRevision.has(WorldgenRevision.MOD_CAVE_BIOMES)
                ? possibleBiomes() : parent.possibleBiomes();
        boolean surface = listed.stream().filter(wanted).noneMatch(this::underground);
        // The lakes are the river network's, and the search below reads only what is worked out of it: a lake is looked
        // for square by square instead.
        if (surface && lakesOn() && listed.stream().anyMatch(wanted) && listed.stream().filter(wanted).allMatch(this::isLake)) {
            return lakeNear(origin.getX(), origin.getZ(), radius, wanted, sampler, LOCATE_MILLIS);
        }
        // A mountain's belts go by height: up in the sky every column is the snowfield, and a forest belt was never
        // found. Each column is asked at its own ground instead, where the offset puts it.
        if (surface && RawGround.ready()) {
            return com.jeladastudios.ftsgeology.hydrology.RiverNetwork.builtOnly(
                    () -> onTheGround(origin, radius, horizontalStep, wanted, sampler, level));
        }
        net.minecraft.core.BlockPos from = surface
                ? new net.minecraft.core.BlockPos(origin.getX(), level.getMaxBuildHeight() - 16, origin.getZ()) : origin;
        int step = surface ? level.getHeight() : verticalStep;
        var found = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.builtOnly(
                () -> super.findClosestBiome3d(from, radius, horizontalStep, step, wanted, sampler, level));
        // Found up in the sky, so it is reported on the ground: the coordinates a player clicks to go there.
        if (found != null && surface && level instanceof net.minecraft.server.level.ServerLevel server) {
            net.minecraft.core.BlockPos at = found.getFirst();
            int y = server.getChunkSource().getGenerator().getBaseHeight(at.getX(), at.getZ(),
                    net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, server,
                    server.getChunkSource().randomState());
            return com.mojang.datafixers.util.Pair.of(new net.minecraft.core.BlockPos(at.getX(), y, at.getZ()),
                    found.getSecond());
        }
        return found;
    }

    /**
     * The search vanilla makes, out from the origin in a spiral, each column asked once, a little over its ground (or
     * the sea's surface over the sea); the place reported on the ground, the coordinates a player clicks to go there.
     */
    private com.mojang.datafixers.util.Pair<net.minecraft.core.BlockPos, Holder<Biome>> onTheGround(
            net.minecraft.core.BlockPos origin, int radius, int horizontalStep,
            java.util.function.Predicate<Holder<Biome>> wanted, Climate.Sampler sampler,
            net.minecraft.world.level.LevelReader level) {
        int rings = Math.floorDiv(radius, horizontalStep);
        for (net.minecraft.core.BlockPos.MutableBlockPos p : net.minecraft.core.BlockPos.spiralAround(
                net.minecraft.core.BlockPos.ZERO, rings, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.SOUTH)) {
            int x = origin.getX() + p.getX() * horizontalStep, z = origin.getZ() + p.getZ() * horizontalStep;
            double h = RawGround.heightAt(x, z);
            int ground = Double.isNaN(h) ? level.getMaxBuildHeight() - 16
                    : Math.min(level.getMaxBuildHeight() - 1, (int) Math.max(h, SEA_LEVEL));
            Holder<Biome> b = getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(ground + 2), QuartPos.fromBlock(z), sampler);
            if (wanted.test(b)) {
                int y = ground;
                if (level instanceof net.minecraft.server.level.ServerLevel server) {
                    y = server.getChunkSource().getGenerator().getBaseHeight(x, z,
                            net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, server,
                            server.getChunkSource().randomState());
                }
                return com.mojang.datafixers.util.Pair.of(new net.minecraft.core.BlockPos(x, y, z), b);
            }
        }
        return null;
    }

    /** How long /locate looks for a lake at the most, in milliseconds, with the server waiting for it. */
    private static final long LOCATE_MILLIS = 20_000;
    /** Blocks a side of the squares a lake is looked for in, one a task, as the river network works its rivers out. */
    private static final int LAKE_SQUARE = 512;

    /**
     * The nearest lake whose biome is wanted, its middle at its water, or null (LAKE_BIOMES): the lakes round a place
     * worked out ring by ring of squares on the background threads, until no nearer one can come or the time is up. The
     * other search reads only the rivers already worked out, and in country nobody had been to there was no lake at all.
     */
    private com.mojang.datafixers.util.Pair<net.minecraft.core.BlockPos, Holder<Biome>> lakeNear(int ox, int oz, int radius,
            java.util.function.Predicate<Holder<Biome>> wanted, Climate.Sampler sampler, long millis) {
        long until = System.nanoTime() + millis * 1_000_000L;
        java.util.concurrent.atomic.AtomicReference<com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView> best =
                new java.util.concurrent.atomic.AtomicReference<>();
        java.util.function.ToDoubleFunction<com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView> far =
                v -> v == null ? Double.MAX_VALUE : Math.hypot(v.x() - ox, v.z() - oz);
        for (int r = 0; r * LAKE_SQUARE <= radius && far.applyAsDouble(best.get()) > (r - 0.5) * LAKE_SQUARE; r++) {
            java.util.List<java.util.concurrent.CompletableFuture<Void>> ring = new java.util.ArrayList<>();
            for (int i = -r; i <= r; i++) {
                for (int j = -r; j <= r; j++) {
                    if (Math.max(Math.abs(i), Math.abs(j)) != r) continue;
                    int x0 = ox + i * LAKE_SQUARE - LAKE_SQUARE / 2, z0 = oz + j * LAKE_SQUARE - LAKE_SQUARE / 2;
                    ring.add(java.util.concurrent.CompletableFuture.runAsync(() -> {
                        for (int x = x0; x < x0 + LAKE_SQUARE; x += LAKE_LOOK) {
                            for (int z = z0; z < z0 + LAKE_SQUARE; z += LAKE_LOOK) {
                                if (System.nanoTime() > until) return;
                                var v = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.lakeViewAt(x, z);
                                if (v == null || v == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.UNSURE
                                        || !LakeBiomes.bigEnough(v.area())) continue;
                                LakeBiomes.Kind kind = lakeKind(v, sampler);
                                if (kind == null || !wanted.test(lakes[kind.ordinal()])) continue;
                                best.accumulateAndGet(v, (a, b) -> far.applyAsDouble(b) < far.applyAsDouble(a) ? b : a);
                            }
                        }
                    }, net.minecraft.Util.backgroundExecutor()));
                }
            }
            try {
                java.util.concurrent.CompletableFuture.allOf(ring.toArray(java.util.concurrent.CompletableFuture[]::new))
                        .get(Math.max(1, until - System.nanoTime()), java.util.concurrent.TimeUnit.NANOSECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
                break;
            }
        }
        var v = best.get();
        if (v == null) return null;
        LakeBiomes.Kind kind = lakeKind(v, sampler);
        return kind == null ? null : com.mojang.datafixers.util.Pair.of(new net.minecraft.core.BlockPos(v.x(),
                (int) Math.ceil(Double.isFinite(v.water()) ? v.water() : SEA_LEVEL), v.z()), lakes[kind.ordinal()]);
    }

    /** Set on a thread while it searches the biomes with no river in them ({@link #findBiomeHorizontal}). */
    private static final ThreadLocal<boolean[]> RIVERLESS = ThreadLocal.withInitial(() -> new boolean[1]);

    /**
     * The search the strongholds' rings make when a world is created, among others, with no river in the biomes it
     * reads: neither the river biome nor the river's cut into the ground the climate's depth is taken from. Each ring
     * position looks through a square over a hundred blocks across, and tracing the rivers there for it was four fifths
     * of a new tall world's first minute. Rivers or not, the answer is the same land the stronghold wants, and with no
     * river at all it cannot depend on how much of the network some other thread has worked out by then. Only in
     * worlds made since, whose rings are worked out the same way every time they load.
     */
    @Override
    public com.mojang.datafixers.util.Pair<net.minecraft.core.BlockPos, Holder<Biome>> findBiomeHorizontal(
            int x, int y, int z, int radius, int interval, java.util.function.Predicate<Holder<Biome>> wanted,
            net.minecraft.util.RandomSource random, boolean closest, Climate.Sampler sampler) {
        // The strongholds' rings and a world's spawn read the true ground wherever they are worked out (see
        // ServerThreadGround).
        com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.enterExact();
        try {
            return horizontal(x, y, z, radius, interval, wanted, random, closest, sampler);
        } finally {
            com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.exitExact();
        }
    }

    /**
     * Runs {@code work} on this thread as if the world had no rivers: none in the biomes, none cut into the ground, and
     * the network itself not there. A large volcano's site is worked out so (ConeGround): the rivers are traced round
     * the volcano, so nothing its site rests on may ask where they run.
     */
    public static <T> T withoutRivers(java.util.function.Supplier<T> work) {
        boolean[] riverless = RIVERLESS.get();
        boolean was = riverless[0], bare = RiverDensity.isBare();
        boolean hid = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.hide(true);
        riverless[0] = true;
        RiverDensity.bare(true);
        try {
            return work.get();
        } finally {
            riverless[0] = was;
            RiverDensity.bare(bare);
            com.jeladastudios.ftsgeology.hydrology.RiverNetwork.hide(hid);
        }
    }

    private com.mojang.datafixers.util.Pair<net.minecraft.core.BlockPos, Holder<Biome>> horizontal(
            int x, int y, int z, int radius, int interval, java.util.function.Predicate<Holder<Biome>> wanted,
            net.minecraft.util.RandomSource random, boolean closest, Climate.Sampler sampler) {
        if (!WorldgenRevision.has(WorldgenRevision.RIVERLESS_RINGS)) {
            return super.findBiomeHorizontal(x, y, z, radius, interval, wanted, random, closest, sampler);
        }
        boolean[] riverless = RIVERLESS.get();
        boolean was = riverless[0], bare = RiverDensity.isBare();
        riverless[0] = true;
        RiverDensity.bare(true);
        try {
            return super.findBiomeHorizontal(x, y, z, radius, interval, wanted, random, closest, sampler);
        } finally {
            riverless[0] = was;
            RiverDensity.bare(bare);
        }
    }

    /** How much of a channel has to reach a column before the river biome follows it there. */
    private static final double ON_CHANNEL = 0.5;
    /** How much of a named mountain's height a column has to carry before it is called by that mountain's name. */
    private static final double ON_LANDMARK = 0.18;
    /** The sea's surface: a crop's ground over it is dry land whatever the climate says. */
    private static final double SEA_LEVEL = 63.0;
    /** How far out, in quarts, a stranded river biome looks for the land it should have been. */
    private static final int[][] ASHORE = {{12, 0}, {-12, 0}, {0, 12}, {0, -12}, {24, 0}, {0, 24}};

    /** Steps of depth a column's climate is asked at in the relief world: a twentieth of a unit, five blocks or so. */
    private static final int DEPTH_STEPS = 20;
    /** Slots of the table each thread keeps them in. */
    private static final int CLIMATE_SLOTS = 1 << 13;

    /** Slots for the last quart columns a thread asked about, eight by eight: a chunk's and those round it. */
    private static final int COLUMN_SLOTS = 64;

    private static int columnSlot(int qx, int qz) {
        return (qx & 7) << 3 | qz & 7;
    }

    private static final class ClimateTable {
        final long[] keys = new long[CLIMATE_SLOTS];
        @SuppressWarnings("unchecked")
        final Holder<Biome>[] values = new Holder[CLIMATE_SLOTS];
        /** The last columns' ground, eight by eight of them: a chunk's biomes are asked layer by layer, not up a column. */
        final long[] groundKeys = new long[COLUMN_SLOTS];
        final double[] ground = new double[COLUMN_SLOTS];
        /** The same columns' feet ({@link #footOf}), five numbers each: qx, qz, summer at the sea, metres a block, foot. */
        final double[] feet = new double[5 * COLUMN_SLOTS];

        ClimateTable() {
            java.util.Arrays.fill(keys, Long.MIN_VALUE);
            java.util.Arrays.fill(groundKeys, Long.MIN_VALUE);
            java.util.Arrays.fill(feet, Double.NaN);
        }

        /**
         * The ground with the rivers cut into it at a quart column's corner: its two hundred and forty quarts ask for it one
         * after another, and the cut is most of what a quart over the ground costs. Worked out each time on the server's
         * thread, where a tile may be built between one question and the next.
         */
        double groundAt(int qx, int qz, int bx, int bz) {
            if (com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntInRelief()) return cutGround(bx, bz);
            long key = ((long) qx << 32 | qz & 0x7FFFFFFFL) << 1 | (RiverDensity.cutting() ? 1 : 0);
            int slot = columnSlot(qx, qz);
            if (groundKeys[slot] == key) return ground[slot];
            double g = cutGround(bx, bz);
            groundKeys[slot] = key;
            ground[slot] = g;
            return g;
        }

        private static double cutGround(int bx, int bz) {
            return RiverDensity.cut(bx, bz, com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundAt(bx, bz));
        }
    }

    /** Each thread's table, this biome source's own: a world opened after another must not read the last one's. */
    private final ThreadLocal<ClimateTable> climate = ThreadLocal.withInitial(ClimateTable::new);

    /**
     * The climate's biome in the relief world, asked once for each column and step of depth. Every parameter but the
     * depth is the column's own all the way up it, and the depth goes with the ground, which the relief world knows: a
     * column of the tall world is two hundred and forty quarts, and the climate's sampling and its search through its
     * biomes for each of them were most of the time the biomes took. Over the ground every quart is one step.
     */
    private Holder<Biome> reliefClimate(int qx, int qy, int qz, Climate.Sampler sampler) {
        // The ground with the rivers cut into it, as the chunk is filled (ReliefChunkGenerator.top): read off the uncut
        // ground, a channel's water lay ten and twenty blocks "underground" for the climate, and the climate put its
        // cave biomes on the river's surface, where no river biome is laid over a cave. A mod's cave-only decoration
        // (Burnt's sulphur, laid on any ground, which the river's water counts as) then stood in lines across the rivers.
        // With no river read on this thread (findBiomeHorizontal) the cut is the bare ground, as the rings want.
        int bx = QuartPos.toBlock(qx), bz = QuartPos.toBlock(qz);
        // On the server's thread away from any built tile the ground at the point, no river, and nothing kept: the
        // table is the chunks' (see ServerThreadGround).
        boolean orderFree = WorldgenRevision.has(WorldgenRevision.ORDER_FREE);
        if (com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.atPointFor(bx, bz)) {
            if (orderFree) forgetHint();
            sampler = edged(sampler);
            return seaOf(fromParent(qx, qy, qz, sampler), qx, qy, qz, sampler, orderFree);
        }
        ClimateTable t = climate.get();
        double ground = t.groundAt(qx, qz, bx, bz);
        int step = depthStep(ground, qy);
        long key = ((long) qx & 0xFFFFFFL) | (((long) qz & 0xFFFFFFL) << 24) | ((long) step << 48);
        int slot = (int) ((key * 0x9E3779B97F4A7C15L) >>> (64 - 13));
        if (t.keys[slot] == key) return t.values[slot];
        // A step's answer is its top quart's (ORDER_FREE), whichever quart of it is asked first. Kept from the first
        // quart asked, a step that ran over the edge of a cave biome answered as that quart lay: an ancient city's
        // start went one way or the other by the order the chunks were made in, and the player's order is not a test's.
        int ask = qy;
        if (orderFree) {
            if (step > 0) {
                for (int i = 0; i < 512 && depthStep(ground, ask + 1) == step; i++) ask++;
            }
            forgetHint();
        }
        sampler = edged(sampler);
        Holder<Biome> b = seaOf(fromParent(qx, ask, qz, sampler), qx, ask, qz, sampler, orderFree);
        t.keys[slot] = key;
        t.values[slot] = b;
        return b;
    }

    /**
     * The relief world's sampler with the edges of its climates and of its kinds of country roughened (LOOSE_BORDERS,
     * {@code Lowland.Edge}), for the choice of a biome only: the belts, the snow line and the soils go on reading the
     * climate of the place itself. This and the samplers below, changed for one question, are made for it and not kept:
     * every chunk brings a sampler of its own, and one kept held the finished chunk's noise with it.
     */
    private static Climate.Sampler edged(Climate.Sampler sampler) {
        if (!WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS) || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                || sampler.erosion() instanceof com.jeladastudios.ftsgeology.worldgen.relief.Lowland.Edge) return sampler;
        return new Climate.Sampler(new com.jeladastudios.ftsgeology.worldgen.relief.Lowland.Edge(sampler.temperature()),
                new com.jeladastudios.ftsgeology.worldgen.relief.Lowland.Edge(sampler.humidity()), sampler.continentalness(),
                new com.jeladastudios.ftsgeology.worldgen.relief.Lowland.Edge(sampler.erosion()), sampler.depth(),
                sampler.weirdness(), sampler.spawnTarget());
    }

    /** A sampler with another erosion. */
    private static Climate.Sampler withErosion(Climate.Sampler s, net.minecraft.world.level.levelgen.DensityFunction erosion) {
        return new Climate.Sampler(s.temperature(), s.humidity(), s.continentalness(), erosion, s.depth(), s.weirdness(), s.spawnTarget());
    }

    /** The erosion of an ordinary plain in vanilla's table, short of the band it gives its swamps. */
    private static final double PLAIN_EROSION = 0.4;

    /**
     * A sea chosen by the climate's warmth alone (OWN_CLIMATE): {@code b} the parent's biome with the land's temperature,
     * asked again with the sea's where it is a sea; a swamp in a desert put right ({@link #drained}). Any other biome as
     * it is.
     */
    private Holder<Biome> seaOf(Holder<Biome> b, int qx, int qy, int qz, Climate.Sampler sampler, boolean orderFree) {
        if (!TfcCompat.ocean(b)) return drained(b, qx, qy, qz, sampler, orderFree);
        if (!com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.zones()) return b;
        Climate.Sampler warm = new Climate.Sampler(
                com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.sea(sampler.temperature()), sampler.humidity(),
                sampler.continentalness(), sampler.erosion(), sampler.depth(), sampler.weirdness(), sampler.spawnTarget());
        if (orderFree) forgetHint();
        Holder<Biome> sea = fromParent(qx, qy, qz, warm);
        return TfcCompat.ocean(sea) ? sea : b;
    }

    /**
     * A mangrove in the climate's desert band asked again as an ordinary plain (OWN_CLIMATE): vanilla's table has a swamp
     * on the flattest ground of its hottest band whatever the humidity, and that band is dry country here. Any other biome
     * as it is.
     */
    private Holder<Biome> drained(Holder<Biome> b, int qx, int qy, int qz, Climate.Sampler sampler, boolean orderFree) {
        if (WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS) && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) {
            b = settled(b, qx, qy, qz, sampler, orderFree);
        }
        if (!b.is(net.minecraft.world.level.biome.Biomes.MANGROVE_SWAMP)
                || !com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.zones()
                || !com.jeladastudios.ftsgeology.worldgen.relief.ClimateZones.desert(sampler.temperature().compute(
                new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(
                        QuartPos.toBlock(qx), 0, QuartPos.toBlock(qz))))) return b;
        return asPlain(qx, qy, qz, sampler, orderFree);
    }

    /** The parent's biome at a quart, asked as an ordinary plain's: its erosion short of the swamps' band. */
    private Holder<Biome> asPlain(int qx, int qy, int qz, Climate.Sampler sampler, boolean orderFree) {
        if (orderFree) forgetHint();
        return fromParent(qx, qy, qz, withErosion(sampler,
                net.minecraft.world.level.levelgen.DensityFunctions.min(sampler.erosion(),
                        net.minecraft.world.level.levelgen.DensityFunctions.constant(PLAIN_EROSION))));
    }

    /** Where vanilla's table begins its swamps on the erosion's axis, and a value well inside them. */
    private static final double SWAMP_EROSION = 0.55, IN_SWAMP = 0.7;
    /** How far a swamp's edge wanders on that axis, and over what length, in blocks. */
    private static final double SWAMP_WANDER = 0.06, SWAMP_WANDER_SCALE = 300.0;

    /**
     * The biomes the climate's erosion lays, put on ground that suits them (LOOSE_BORDERS). The erosion of the relief world
     * is its kind of country, flat to mountainous, over kilometres: every flat country reached just into the table's
     * swamps, on a hillside as well as in a hollow, and the border was a level of one slow noise, a straight line across
     * the plain. A swamp lies where the finished ground is level, low and wet ({@code Lowland}), its edge wandering over a
     * few hundred blocks; anywhere else the place is asked again as an ordinary plain. The windswept hills, whose band lies
     * just short of the swamps', are hills: ground without any is asked again as a plain too.
     */
    private Holder<Biome> settled(Holder<Biome> b, int qx, int qy, int qz, Climate.Sampler sampler, boolean orderFree) {
        int kind = kindOf(b);
        if ((kind & UNDERGROUND) != 0) return b;
        int x = QuartPos.toBlock(qx) + 2, z = QuartPos.toBlock(qz) + 2;
        if ((kind & WINDSWEPT) != 0 && !com.jeladastudios.ftsgeology.worldgen.relief.Lowland.hills(x, z)) {
            b = asPlain(qx, qy, qz, sampler, orderFree);
            kind = kindOf(b);
        }
        double erosion = sampler.erosion().compute(new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(
                QuartPos.toBlock(qx), 0, QuartPos.toBlock(qz)));
        boolean swamp = (kind & SWAMP) != 0;
        if (!swamp && erosion < SWAMP_EROSION - SWAMP_WANDER) return b;
        boolean lies = erosion + SWAMP_WANDER * com.jeladastudios.ftsgeology.worldgen.relief.Lowland.wander(x, z, SWAMP_WANDER_SCALE) >= SWAMP_EROSION
                && com.jeladastudios.ftsgeology.worldgen.relief.Lowland.wet(x, z);
        if (lies == swamp) return b;
        if (!lies) return asPlain(qx, qy, qz, sampler, orderFree);
        // Short of the swamps' band by less than the edge wanders: a swamp if the climate has one for it.
        if (erosion >= SWAMP_EROSION) return b;
        if (orderFree) forgetHint();
        Holder<Biome> wet = fromParent(qx, qy, qz, withErosion(sampler,
                net.minecraft.world.level.levelgen.DensityFunctions.constant(IN_SWAMP)));
        return (kindOf(wet) & SWAMP) != 0 ? wet : b;
    }

    /** The parent's biome at a quart, in the relief world with the search started from nothing (ORDER_FREE, see forgetHint). */
    Holder<Biome> parentAt(int qx, int qy, int qz, Climate.Sampler sampler) {
        boolean orderFree = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && WorldgenRevision.has(WorldgenRevision.ORDER_FREE);
        sampler = edged(sampler);
        if (orderFree) forgetHint();
        // The land looked for beside a climate's river or a dry coast: no swamp in a desert there either.
        return drained(fromParent(qx, qy, qz, sampler), qx, qy, qz, sampler, orderFree);
    }

    /**
     * The parent's biome at a quart, never none (round 298). A player's pack on 0.11.3 crashed in the river check:
     * the source this one wraps, some other mod's, answered a quart with no biome at all, and every test of a biome here
     * reads its tags. A quart left without one takes the biome of the nearest quart round it that the parent does
     * answer (a hole in a forest stays forest, one at sea stays sea), and failing that a fixed stand-in; the log says once
     * which source it was. Every quart the parent does answer comes out as before.
     */
    Holder<Biome> fromParent(int qx, int qy, int qz, Climate.Sampler sampler) {
        Holder<Biome> b = parent.getNoiseBiome(qx, qy, qz, sampler);
        return b != null ? b : standIn(qx, qy, qz, sampler);
    }

    /** Where round a hole its biome is looked for, in quarts, nearest first and always in this order. */
    private static final int[][] HOLE_NEAR = {
            {1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {-1, -1}, {1, -1},
            {2, 0}, {0, 2}, {-2, 0}, {0, -2}, {2, 2}, {-2, 2}, {-2, -2}, {2, -2}};

    private volatile Holder<Biome> standIn;
    private volatile boolean standInTold;

    /** What a quart the parent left without a biome gets. See {@link #fromParent}. */
    private Holder<Biome> standIn(int qx, int qy, int qz, Climate.Sampler sampler) {
        if (!standInTold) {
            standInTold = true;
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("The biome source {} gave no biome at block {}, {}, {}; "
                    + "the nearest biome it does give is used wherever it does so (this is the other mod's fault, "
                    + "reported once)",
                    parent.getClass().getName(), QuartPos.toBlock(qx), QuartPos.toBlock(qy), QuartPos.toBlock(qz));
        }
        for (int[] o : HOLE_NEAR) {
            Holder<Biome> near = parent.getNoiseBiome(qx + o[0], qy, qz + o[1], sampler);
            if (near != null) return near;
        }
        Holder<Biome> s = standIn;
        if (s == null) {
            s = pickStandIn(parent.possibleBiomes());
            if (s == null) s = pickStandIn(byRole.values());
            standIn = s;
        }
        return s;
    }

    /**
     * The same biome every time for the same list, for a hole with no answered quart round it: plains if the list has
     * it, else the first by name that is plain land (no sea, river, beach, cave or snow), else the first by name at all.
     */
    private Holder<Biome> pickStandIn(java.util.Collection<Holder<Biome>> biomes) {
        Holder<Biome> land = null, any = null;
        String landName = null, anyName = null;
        for (Holder<Biome> b : biomes) {
            if (b == null) continue;
            String name = b.unwrapKey().map(k -> k.location().toString()).orElse("~" + System.identityHashCode(b));
            if (name.equals("minecraft:plains")) return b;
            if (anyName == null || name.compareTo(anyName) < 0) {
                any = b;
                anyName = name;
            }
            if (TfcCompat.ocean(b) || TfcCompat.river(b) || TfcCompat.beach(b) || underground(b) || frozen(b)) continue;
            if (landName == null || name.compareTo(landName) < 0) {
                land = b;
                landName = name;
            }
        }
        return land != null ? land : any;
    }

    /** The parent's biome tree's hint for this thread's next search (see ClimateRTreeAccessor), once looked up. */
    private volatile ThreadLocal<?> parentHint;
    private volatile boolean hintLooked;

    /**
     * Forgets the parent's hint on this thread (ORDER_FREE), so a search starts from nothing and a tie goes the same way
     * whatever the thread asked before. Kept, a quart exactly between the deep dark (depth 1.1) and a mountain's biome
     * (1.0) came out one or the other by the order the chunks were made in, and an ancient city with it.
     */
    private void forgetHint() {
        if (!hintLooked) {
            ThreadLocal<?> hint = null;
            if (parent instanceof net.minecraft.world.level.biome.MultiNoiseBiomeSource m) {
                try {
                    Object list = ((com.jeladastudios.ftsgeology.mixin.MultiNoiseBiomeSourceAccessor) m).fts_geology$parameters();
                    // The list's tree by its type: the tree's class is not public, so no accessor can name it.
                    Object tree = null;
                    for (java.lang.reflect.Field f : Climate.ParameterList.class.getDeclaredFields()) {
                        if (!f.getType().getName().endsWith("Climate$RTree")) continue;
                        f.setAccessible(true);
                        tree = f.get(list);
                    }
                    if (tree != null) hint = ((com.jeladastudios.ftsgeology.mixin.ClimateRTreeAccessor) tree).fts_geology$lastResult();
                } catch (RuntimeException | LinkageError | IllegalAccessException e) {
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.warn("The climate's biome search hint is out of reach ({}): "
                            + "underground biomes may follow the order chunks are made in", e.toString());
                }
            }
            parentHint = hint;
            hintLooked = true;
        }
        ThreadLocal<?> hint = parentHint;
        if (hint != null) hint.remove();
    }

    /** The step of depth a quart lies at under the relief world's ground: 0 over it, then one a twentieth of a unit. */
    private static int depthStep(double ground, int qy) {
        double d = com.jeladastudios.ftsgeology.worldgen.relief.ReliefDensity.depth(ground, QuartPos.toBlock(qy));
        return d <= 0 ? 0 : 1 + (int) (d * DEPTH_STEPS);
    }

    @Override
    public Holder<Biome> getNoiseBiome(int qx, int qy, int qz, Climate.Sampler sampler) {
        return wooded(foreignOnSite(noiseBiome(qx, qy, qz, sampler), qx, qy, qz, sampler), qx, qz, sampler);
    }

    // === The woods that turn in autumn (BIG_TREES) =============================

    /** Each quart column's woods, the same at every height of it: a bit for each kind. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Byte> woodCells = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);
    private volatile com.jeladastudios.ftsgeology.worldgen.tree.WoodStands woods;

    /**
     * Where this world's larch and autumn forests lie (BIG_TREES), the one answer its biomes and its trees both read; null
     * in a world without them. Worked out anew where the seed or the share in the settings is another.
     */
    public com.jeladastudios.ftsgeology.worldgen.tree.WoodStands woods() {
        if (!WorldgenRevision.has(WorldgenRevision.BIG_TREES) || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) return null;
        long seed = TerrainContext.seed();
        double share = com.jeladastudios.ftsgeology.config.GeyserConfig.AUTUMN_TREES.get();
        if (share <= 0) return null;
        com.jeladastudios.ftsgeology.worldgen.tree.WoodStands w = woods;
        if (w == null || !w.of(seed, share)) {
            // TerraFirmaCraft has forests of its own, and the big trees keep out of its worlds.
            if (net.minecraftforge.fml.ModList.get() != null && TfcCompat.active()) return null;
            woodCells.clear();
            woods = w = new com.jeladastudios.ftsgeology.worldgen.tree.WoodStands(seed, share);
        }
        return w;
    }

    /**
     * The wood's biome where one of the woods that turn stands: the larch forest over a sunny mountain side's own forests,
     * from the tree line to the foot, the autumn forest over the broadleaf ones of the hills, and either over the clearings
     * among them. Any other biome as it is: water, alpine meadows, jungles and every cave keep theirs. The same up a whole column, as the wood is; where the forest
     * is decided by height, its belts have been laid already.
     */
    private Holder<Biome> wooded(Holder<Biome> b, int qx, int qz, Climate.Sampler sampler) {
        if (woodland == null) return b;
        int kind = kindOf(b) & (LARCHES | BROADLEAF);
        if (kind == 0) return b;
        com.jeladastudios.ftsgeology.worldgen.tree.WoodStands w = woods();
        if (w == null) return b;
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Byte in = woodCells.get(key);
        if (in == null) {
            var land = new com.jeladastudios.ftsgeology.worldgen.tree.WoodLand(sampler, (int) SEA_LEVEL);
            int x = QuartPos.toBlock(qx) + 2, z = QuartPos.toBlock(qz) + 2, bits = 0;
            for (var k : com.jeladastudios.ftsgeology.worldgen.tree.WoodStands.Kind.values()) {
                if (w.at(land, k, x, z) > com.jeladastudios.ftsgeology.worldgen.tree.WoodStands.WOOD) bits |= 1 << k.ordinal();
            }
            in = (byte) bits;
            if (land.sure()) woodCells.put(key, in);
        }
        if ((in & 1) != 0 && (kind & LARCHES) != 0) return woodland[0];
        return (in & 2) != 0 && (kind & BROADLEAF) != 0 ? woodland[1] : b;
    }

    /** How fully a column has to be on Yellowstone's swell for its biome to be the plateau's (FOREIGN_SITES). */
    private static final double ON_PLATEAU = 0.5;

    /**
     * Another mod's biome on Yellowstone's plateau, as the belt the ground stands in (FOREIGN_SITES): Terralith's and
     * TerraBlender mods' biomes come in with the climate's, and one of them fell over the caldera and its basins with its
     * own ground and plants. Vanilla's biomes and the mod's own are kept, so is a cave, a coast or a river, and away
     * from the plateau every mod's biome stays. Asked only of another mod's biome, so a world without one is as it was.
     */
    private Holder<Biome> foreignOnSite(Holder<Biome> b, int qx, int qy, int qz, Climate.Sampler sampler) {
        if (WorldgenRevision.has(WorldgenRevision.YELLOWSTONE_CLIMATE)) return onPlateau(b, qx, qy, qz, sampler);
        int kind = kindOf(b);
        if ((kind & FOREIGN) == 0 || (kind & UNDERGROUND) != 0) return b;
        if (!beltsOn() || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                || !WorldgenRevision.has(WorldgenRevision.FOREIGN_SITES)) return b;
        if (TfcCompat.ocean(b) || TfcCompat.beach(b) || TfcCompat.river(b)) return b;
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.swellAt(QuartPos.toBlock(qx), QuartPos.toBlock(qz))
                < ON_PLATEAU) return b;
        return belts[beltAt(qx, qy, qz, sampler).ordinal()];
    }

    /** What a quart column of Yellowstone's plateau is (YELLOWSTONE_CLIMATE): off it, the forest's, a geyser basin, a valley meadow. */
    private static final byte OFF_PLATEAU = 0, PLATEAU = 1, PLATEAU_BASIN = 2, PLATEAU_MEADOW = 3;
    /** Each quart column's answer, the same at every height of it. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Byte> plateau = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    /**
     * Yellowstone's plateau as one country (YELLOWSTONE_CLIMATE): every biome of its surface, vanilla's as well as
     * another mod's, the belt the ground stands in under the swell's own climate, so the lodgepole forest of the real
     * plateau, thinning to the tree line on the high walls; the four geyser basins the geothermal basin's own bare
     * ground, with no snow; the wide valley floors along the river between the lake and the wall (Hayden Valley's) the
     * alpine meadow. Vanilla's biomes were kept on it before (FOREIGN_SITES): on the climate's warm side the caldera's
     * floor was a mangrove swamp, on its cold side the belts' snow. A cave, the sea, a beach and a river keep their
     * biome, and the mod's own biomes too but in a basin or a meadow.
     */
    private Holder<Biome> onPlateau(Holder<Biome> b, int qx, int qy, int qz, Climate.Sampler sampler) {
        if (!beltsOn() || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) return b;
        // A lake keeps its own as a river does (LAKE_BIOMES): a basin's or a meadow's would be laid over its water.
        if (isLake(b)) return b;
        byte ground = plateauAt(qx, qz);
        if (ground == OFF_PLATEAU) return b;
        int kind = kindOf(b);
        if ((kind & UNDERGROUND) != 0) return b;
        if (TfcCompat.ocean(b) || TfcCompat.beach(b) || TfcCompat.river(b)) return b;
        if (ground == PLATEAU_BASIN) {
            Holder<Biome> basin = roles[Role.GEOTHERMAL_BASIN.ordinal()];
            if (basin != null) return basin;
        }
        if (ground == PLATEAU_MEADOW) return belts[AltitudeBelts.Belt.MEADOW.ordinal()];
        if ((kind & OWN) != 0) return b;
        return belts[beltAt(qx, qy, qz, sampler).ordinal()];
    }

    /** {@link #onPlateau}'s question of a quart column, once worked out (not kept where the site is not yet known). */
    private byte plateauAt(int qx, int qz) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Byte hit = plateau.get(key);
        if (hit != null) return hit;
        int x = QuartPos.toBlock(qx), z = QuartPos.toBlock(qz);
        byte g;
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.climateWeight(x, z) < ON_PLATEAU) g = OFF_PLATEAU;
        else if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.thermalBasin(x, z)) g = PLATEAU_BASIN;
        else if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.valleyMeadow(x, z)) g = PLATEAU_MEADOW;
        else g = PLATEAU;
        if (!com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.unsure()) plateau.put(key, g);
        return g;
    }

    private Holder<Biome> noiseBiome(int qx, int qy, int qz, Climate.Sampler sampler) {
        Holder<Biome> base = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                ? reliefClimate(qx, qy, qz, sampler) : fromParent(qx, qy, qz, sampler);
        int bx = QuartPos.toBlock(qx), bz = QuartPos.toBlock(qz);
        boolean sea = TfcCompat.ocean(base);
        // Asked on the server's thread away from any built tile (the relief world's ground at the point, see
        // ServerThreadGround): the climate's biome and the plates', without the coasts' and the rivers' refinements, whose
        // tables are the chunks' and which would build the valleys and the river network here.
        boolean blunt = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.atPointFor(bx, bz);
        // The rivers are the mod's own now. Vanilla puts its river biome on the zero line of a noise field, and a
        // noise field's zero line is a closed curve -- which is how a river came to run in a ring round an island
        // and how two of them came to run side by side. So the biome follows the channel that was actually traced
        // down the ground: over one, it is a river wherever it is; away from one, whatever the land beside it is.
        // A named mountain takes its own name wherever its ground is most of what a column stands on. The share is
        // the crop's own height here against the tallest it reaches, so the name belongs to the mountain and not to
        // the whole square the crop covers -- the valleys round it stay the country they were.
        // A crop can reach out over the sea, and where it lifts the ground out of the water the climate still calls it
        // ocean: a mountainside three hundred blocks up came out as deep lukewarm ocean. There the mountain's name
        // goes on whatever of its ground stands dry.
        if (!underground(base) && landmarks.length > 0) {
            LandmarkSites.Site site = LandmarkSites.near(TerrainContext.seed(), TerrainContext.params(), bx, bz);
            if (site != null && landmarks[site.which()] != null) {
                double share = TerrainFields.landmarkShare(TerrainContext.seed(), TerrainContext.params(), bx, bz);
                if (sea ? share > 0.0 && RawGround.ready() && RawGround.heightAt(bx, bz) > SEA_LEVEL
                        : share > ON_LANDMARK) {
                    // A lake on the mountain is the lake's, as the lake step below would have it, so a lake across the
                    // mountain's edge is one biome (LAKE_BIOMES).
                    Holder<Biome> lake = lakeOver(qx, qz, bx, bz, blunt, sea, base, sampler);
                    if (lake != null) return lake;
                    // Its forests, meadows and scree are the belts' as any range's; the mountain's name is on its snow.
                    // Its own biome is a cold one, and on the scree under the snow line it laid snow all the same.
                    if (beltsOn()) {
                        AltitudeBelts.Belt belt = beltAt(qx, qy, qz, sampler);
                        if (belt.ordinal() <= AltitudeBelts.Belt.SCREE.ordinal()) return belts[belt.ordinal()];
                    }
                    return landmarks[site.which()];
                }
            }
        }
        // Beside a mountain belt the ground comes up out of the sea while the climate is still at sea: a coastal plain
        // came out as ocean, sand and gravel under grass-green hills. Where the ground stands dry it is the land round
        // it. Only in worlds made since, or the new chunks would meet the old at a seam.
        if (!blunt && sea && !underground(base) && WorldgenRevision.has(WorldgenRevision.LAND_COASTS)) {
            Holder<Biome> land = dryCoast(qx, qz, sampler);
            if (land != null) {
                // Low dry ground at the water is the shore, not the land inland of it (SHORE_BANDS): left the land, it
                // ran as a band of grass and forest along the water with the beach above it.
                Holder<Biome> shore = shoreBands() ? waterlineBeach(qx, qz, sampler) : null;
                base = shore != null ? shore : land;
                sea = false;
            }
        }
        // Terralith's sea cliff of columnar basalt falls where the climate puts a coast, whatever the rock: a low plain
        // of grass over a rift's shale and sandstone came out bristling with basalt spires, a third of a coast. Columns
        // are a thick lava flow cooling, so the cliff keeps to the coasts whose rock is basalt; elsewhere the coast is
        // the shore round it. Only in worlds made since, for the seams.
        if (!blunt && !sea && !underground(base) && basaltCliffs(base) && WorldgenRevision.has(WorldgenRevision.BASALT_COASTS)) {
            Holder<Biome> shore = otherShore(qx, qy, qz, sampler);
            if (shore != null) base = shore;
        }
        // The climate lays its beach where its own coast falls, and the ground does not keep to it: sand up a hillside
        // over the sea, or a field's width inland. A beach is the strip at the water; ground well over the sea is the
        // land beside it. Only in worlds made since, for the seams.
        if (!blunt && !sea && TfcCompat.beach(base) && !underground(base) && WorldgenRevision.has(WorldgenRevision.HIGH_BEACHES)) {
            Holder<Biome> land = highBeach(qx, qz, sampler);
            if (land != null) base = land;
        }
        // A lake of its own (LAKE_BIOMES): its water, whatever the climate says over it, and the quart columns round it
        // on its shore -- but a river's channel, a beach or the sea there keeps its own -- one biome for the whole lake.
        Holder<Biome> lake = lakeOver(qx, qz, bx, bz, blunt, sea, base, sampler);
        if (lake != null) return lake;
        if (!blunt && !sea && !underground(base)) {
            boolean onChannel = river != null && !RIVERLESS.get()[0]
                    && com.jeladastudios.ftsgeology.hydrology.RiverNetwork.onRiver(bx, bz, ON_CHANNEL);
            if (onChannel && !TfcCompat.beach(base)) return snowedRiver(channelRiver(qx, qy, qz, bx, bz, sampler), qx, qz, bx, bz, sampler);
            if (TfcCompat.river(base)) {
                Holder<Biome> land = ashore(qx, qy, qz, sampler, base);
                if (!WorldgenRevision.has(WorldgenRevision.GREENER_GROUND)) return land;
                // Worlds made since: the climate's own river, where no channel of ours runs, is land, and the plates
                // have their say over it as over any land. Left a river, it was a dry river among a coast's beaches
                // and in the middle of a geothermal basin, where /locate sent a player to find no water.
                base = TfcCompat.river(land) ? inland(qx, qy, qz, sampler, land) : land;
                // The land round a climate's river near the climate's coast is its beach, and up a mountain's flank by
                // the sea that was sand at a hundred and fifty blocks: ground high and dry is the climate's own land.
                if ((TfcCompat.beach(base) || TfcCompat.ocean(base) || TfcCompat.river(base))
                        && WorldgenRevision.has(WorldgenRevision.INLAND_CLIMATE)) {
                    Holder<Biome> dry = highBeach(qx, qz, sampler);
                    if (dry != null) base = dry;
                }
            }
        }
        // A beach with no water at the sea's level near it is the land round it (SHORE_BANDS): the climate's coast band
        // follows the ground's height, and laid sand in rings round any flat at the sea's level, far from the sea.
        if (!blunt && !sea && TfcCompat.beach(base) && !underground(base) && shoreBands() && !byTheWater(qx, qz)) {
            Holder<Biome> land = dryBeach(qx, qz, sampler);
            if (land != null) base = land;
        }
        Role role = GeologyRoles.roleAt(bx, bz);
        // The green plain the rivers filled is no desert's (OWN_CLIMATE): in the climate's hot, dry country the desert runs
        // down over it, and only a river's own banks are green, as they are along the Nile.
        if (role == Role.ALLUVIAL_PLAIN && com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.zones()
                && com.jeladastudios.ftsgeology.worldgen.relief.ClimateZones.desert(edged(sampler).temperature().compute(
                new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(bx, 0, bz)))) {
            role = Role.NONE;
        }
        // A quiet coast's wide beach (WIDE_BEACHES), over the climate's land and over the shallows by it: the climate has
        // a beach only where its own coast band falls, and on most shores of a low plain that was nowhere.
        if (!blunt && com.jeladastudios.ftsgeology.worldgen.relief.Beaches.on() && !TfcCompat.beach(base) && !underground(base)
                && (role == Role.NONE || role == Role.ALLUVIAL_PLAIN)) {
            Holder<Biome> sand = wideBeach(qx, qz, base);
            if (sand != null) return sand;
        }
        Holder<Biome> ours = roles[role.ordinal()];
        // The relief world clothes all its dry land by height, not only the ground a range's role covers: the edge of
        // a role is a line across the country, and a forest belt stopping on it ran straight up a hillside into
        // savanna. Each climate keeps its own biome at its foot; a belt takes over only where the ground has climbed
        // into one colder than the foot's, so the belts follow the ground's own contours.
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && beltsOn() && !sea && !underground(base)
                && !TfcCompat.beach(base) && (role == Role.NONE || role == Role.OROGENIC_HIGHLAND
                || role == Role.VOLCANIC_HIGHLAND && WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS) && !arcWooded(qx, qz, sampler)
                || role == Role.RIFT_VALLEY && WorldgenRevision.has(WorldgenRevision.CLIMATE_RIFTS) && !riftSavanna(qx, qz, sampler))) {
            double c = summerAtSea(qx, qz, sampler);
            double metres = TerrainFields.METRES_PER_BLOCK / TerrainContext.params().horizontal();
            double here = AltitudeBelts.at(c, QuartPos.toBlock(qy) + 2, (int) SEA_LEVEL, metres);
            // Ground no higher than the foot is the climate's own country whatever the lines' shift there (BELT_FACES:
            // with the foot read without the shift, a cold wander would belt lowland by the sea). It always was: with
            // one waver in both, ground under the foot was never colder than it.
            if (WorldgenRevision.has(WorldgenRevision.BELT_FACES) && QuartPos.toBlock(qy) + 2 <= (int) SEA_LEVEL + FOOT_RISE) return base;
            // A lone massif's flanks are its own belts, from its foot up (LONE_MASSIFS).
            if (onMassif(qx, qz)) return massifBelt(here, base);
            // The foot is the country's, not this face's: without the faces' shift (BeltShift), which is for the lines.
            // The same for every quart up a column: the thread keeps the last columns'.
            double foot = footOf(qx, qz, c, metres);
            if (level(here) <= level(foot)) return base;
            // Nor on the level floor of a high basin (LOOSE_BORDERS): the plain there gives way to the climate's country.
            if ((role == Role.NONE || role == Role.RIFT_VALLEY) && WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS)
                    && com.jeladastudios.ftsgeology.worldgen.relief.Lowland.open(bx, bz)) return base;
            return belts[AltitudeBelts.belt(here).ordinal()];
        }
        // Vanilla's own mountains, where the plates have none to say: belted as the ranges are.
        if (ours == null) {
            return beltsOn() && mountain(base) && !sea ? belts[beltAt(qx, qy, qz, sampler).ordinal()] : base;
        }
        // Every one of ours is a biome of the surface. The same column underground is a cave biome, and putting
        // a mountainside over it would take the moss out of a lush cave and the city out of the deep dark.
        if (underground(base)) return base;
        // The plates decide the rock, never the weather. The bare ones can stand in any climate, but a warm
        // green valley laid over the tundra would only look wrong, so up there the snow keeps its own biome.
        if (WARM.contains(role) && frozen(base)) return base;
        if (role == Role.OCEANIC_RIDGE) return sea ? ours : base;
        // The coast is still the parent's to place; only the rivers were taken over, above.
        if (sea || TfcCompat.beach(base)) return base;
        if (role == Role.OROGENIC_HIGHLAND && beltsOn()) return belts[beltAt(qx, qy, qz, sampler).ordinal()];
        // A volcanic arc is clothed by height as a fold belt is: Kilimanjaro's rain forest, heath, alpine desert and ice,
        // Etna's, Fuji's, Rainier's. Bare ash and rock used to be left where the climate is too dry for anything to
        // take, the arc staying the volcanic highland there: a whole dry range came out as one mottle of tuff and black
        // sand for kilometres, with no volcano on it (ARC_CLOTHED). The highland is only what a volcano paints over its
        // own ground now, in any climate: its crater, its young lava, the ash downwind of it.
        if (role == Role.VOLCANIC_HIGHLAND && beltsOn() && WorldgenRevision.has(WorldgenRevision.VOLCANIC_BELTS)
                && (WorldgenRevision.has(WorldgenRevision.ARC_CLOTHED) || !dry(qx, qz, sampler))) {
            return belts[beltAt(qx, qy, qz, sampler).ordinal()];
        }
        return ours;
    }

    // === Lakes (LAKE_BIOMES) ===================================================

    /** What a quart column is to the lakes: in a lake's water, on its shore (a quart column next to the water), or neither. */
    private record LakeCell(Holder<Biome> biome, boolean wet) {}

    private static final LakeCell NO_LAKE = new LakeCell(null, false);
    /** {@link #wetCell}'s answer where the water at a quart column's middle is no lake big enough for a biome of its own. */
    private static final Object DRY = new Object();
    /** The eight quart columns round one, in the order a shore looks for its lake: the sides first, then the corners. */
    private static final int[][] ROUND = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {-1, -1}, {1, -1}};

    /** Each quart column's answer, the same at every height of it. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<LakeCell> lakeCells = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);
    /** The lake whose water covers each quart column's middle (a LakeView), or DRY. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Object> wetCells = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);
    /** Each lake's kind, by the lake's owner, once worked out. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<LakeBiomes.Kind> lakeKinds = new com.jeladastudios.ftsgeology.util.ColumnCache<>(12);

    /** Whether lakes take biomes of their own: a relief world made since LAKE_BIOMES, with them named in its preset. */
    private boolean lakesOn() {
        return lakes != null && WorldgenRevision.has(WorldgenRevision.LAKE_BIOMES)
                && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
    }

    /** Whether a biome is one of the lake biomes. */
    private boolean isLake(Holder<Biome> b) {
        if (lakes == null) return false;
        for (Holder<Biome> l : lakes) if (l == b) return true;
        return false;
    }

    /**
     * The lake biome a quart column takes, or null (LAKE_BIOMES): its lake's where the column is in the water, and where
     * it is on the shore unless the sea, a beach or a river's channel is there and keeps its own. Never on the server's
     * thread away from a built tile ({@code blunt}), underground, or while the stronghold ring is looked for.
     */
    private Holder<Biome> lakeOver(int qx, int qz, int bx, int bz, boolean blunt, boolean sea, Holder<Biome> base,
                                   Climate.Sampler sampler) {
        if (blunt || underground(base) || !lakesOn() || RIVERLESS.get()[0]) return null;
        LakeCell lake = lakeCell(qx, qz, sampler);
        if (lake.wet()) return lake.biome();
        if (lake.biome() != null && !sea && !TfcCompat.beach(base) && !(river != null
                && com.jeladastudios.ftsgeology.hydrology.RiverNetwork.onRiver(bx, bz, ON_CHANNEL))) return lake.biome();
        return null;
    }

    /**
     * A quart column's lake (LAKE_BIOMES): in the water of a lake big enough for a biome of its own where the water
     * covers the column's middle, else on its shore where it covers the middle of one of the eight round it (of two
     * lakes there, the bigger), else none. Every question is the river network's own drawing of its lakes, the same
     * whichever chunk asks first; nothing is read off a chunk.
     */
    private LakeCell lakeCell(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        LakeCell hit = lakeCells.get(key);
        if (hit != null) return hit;
        Object own = wetCell(qx, qz);
        if (own == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.UNSURE) return NO_LAKE;
        LakeCell made = NO_LAKE;
        if (own instanceof com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView v) {
            LakeBiomes.Kind kind = lakeKind(v, sampler);
            if (kind == null) return NO_LAKE;
            made = lakeWater[kind.ordinal()];
        } else {
            com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView best = null;
            for (int[] o : ROUND) {
                Object near = wetCell(qx + o[0], qz + o[1]);
                if (near == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.UNSURE) return NO_LAKE;
                if (!(near instanceof com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView v)) continue;
                if (best == null || v.area() > best.area() || v.area() == best.area() && v.owner() < best.owner()) best = v;
            }
            if (best != null) {
                LakeBiomes.Kind kind = lakeKind(best, sampler);
                if (kind == null) return NO_LAKE;
                if (!snowyShore(kind, best)) made = lakeShore[kind.ordinal()];
            }
        }
        lakeCells.put(key, made);
        return made;
    }

    /**
     * The lake whose water covers a quart column's middle, if it is big enough for a biome of its own ({@link
     * LakeBiomes#bigEnough}); DRY if not; the network's UNSURE, not kept, where its square could not be waited for.
     */
    private Object wetCell(int qx, int qz) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Object hit = wetCells.get(key);
        if (hit != null) return hit;
        var v = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.lakeViewAt(QuartPos.toBlock(qx) + 2, QuartPos.toBlock(qz) + 2);
        if (v == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.UNSURE) return v;
        Object made = DRY;
        if (v != null) {
            if (LakeBiomes.bigEnough(v.area())) made = v;
            else noteSmall(v);
        }
        wetCells.put(key, made);
        return made;
    }

    /**
     * A lake's kind, from its middle ({@link LakeBiomes#classify}): held under its brim, in hot ground, and the climate's
     * temperature there cooled for the height of its water as a river's is ({@link #riverTemperature}). Null, and nothing
     * kept, while the thread is the one looking for Yellowstone's site and cannot say whether the lake lies in it.
     */
    private LakeBiomes.Kind lakeKind(com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView v, Climate.Sampler sampler) {
        LakeBiomes.Kind hit = lakeKinds.get(v.owner());
        if (hit != null) return hit;
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.unsure()) return null;
        int mx = QuartPos.fromBlock(v.x()), mz = QuartPos.fromBlock(v.z());
        double t = siteClimate(mx, mz, com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.warmthAt(sampler, mx, mz));
        double metres = TerrainFields.METRES_PER_BLOCK / TerrainContext.params().horizontal();
        double water = Double.isFinite(v.water()) ? Math.max(v.water(), SEA_LEVEL) : SEA_LEVEL;
        double cooled = riverTemperature(t, (int) Math.floor(water), metres);
        LakeBiomes.Kind kind = LakeBiomes.classify(t, cooled, AltitudeBelts.at(AltitudeBelts.summer(AltitudeBelts.seaLevel(t)),
                (int) Math.floor(water), (int) SEA_LEVEL, metres), v.held() && saltCountry(mx, (int) Math.floor(water), mz, sampler),
                hotGround(v.x(), v.z()));
        if (lakes[LakeBiomes.Kind.GLACIAL.ordinal()] != null && LakeBiomes.mayBeGlacial(kind)) kind = LakeBiomes.withMelt(kind, melt(v, sampler));
        lakeKinds.put(v.owner(), kind);
        noteLake(v, kind);
        return kind;
    }

    /**
     * How much of the country a lake drains lies under glaciers (RiverNetwork.meltShare), a point of it by the same rule
     * the ice itself is laid by (SnowCover): over the column's own snow line, where the climate is wet enough. Only the
     * climate's noises are asked, and only for ground high enough for snow anywhere.
     */
    private static double melt(com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView v, Climate.Sampler sampler) {
        return com.jeladastudios.ftsgeology.hydrology.RiverNetwork.meltShare(v, (x, z, ground) -> {
            if (ground < LEAST_ICE) return false;
            ColumnClimate.At here = ColumnClimate.warmth(sampler, x, z);
            return ground >= here.snowLine(x, z, (int) SEA_LEVEL) && com.jeladastudios.ftsgeology.worldgen.SnowCover.wetEnough(here);
        });
    }

    /** Ground lower than this is never asked its snow line for {@link #melt}: the coldest climate's lies some fifty blocks over the sea. */
    private static final double LEAST_ICE = SEA_LEVEL + 40;

    /** Whether a lake held under its brim lies in country dry enough for a salt lake (DRY_SALT); any did before. */
    private boolean saltCountry(int qx, int water, int qz, Climate.Sampler sampler) {
        return !com.jeladastudios.ftsgeology.worldgen.relief.SaltPans.byBiome()
                || dryCountry(qx, QuartPos.fromBlock(water + 1), qz, sampler);
    }

    /**
     * Whether the land a quart column lies in, with no lake or river of ours over it, is a dry country's
     * ({@link com.jeladastudios.ftsgeology.worldgen.relief.SaltPans#dry}): this source's own answer there as the
     * strongholds' rings read it, so a mountain's belts and Yellowstone's forest count as what they are.
     */
    public boolean dryCountry(int qx, int qy, int qz, Climate.Sampler sampler) {
        boolean[] riverless = RIVERLESS.get();
        boolean was = riverless[0];
        riverless[0] = true;
        try {
            return com.jeladastudios.ftsgeology.worldgen.relief.SaltPans.dry(getNoiseBiome(qx, qy, qz, sampler));
        } finally {
            riverless[0] = was;
        }
    }

    /** How far over a lake's water its shore is taken to stand for {@link #snowyShore}, and the game's own unevenness of the cold with it. */
    private static final int SHORE_OVER = 16;

    /**
     * Whether a lake's open water would have snow on its shore only for its biome: a lake that is not frozen, so high up
     * that the game reads its biome as cold enough to snow. Its shore keeps the land's biome then, which has the snow
     * where the belts do; a ring of snow lay round a cold lake in a green meadow.
     */
    private boolean snowyShore(LakeBiomes.Kind kind, com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView v) {
        if (kind == LakeBiomes.Kind.FROZEN || !Double.isFinite(v.water())) return false;
        return lakes[kind.ordinal()].value().coldEnoughToSnow(
                new net.minecraft.core.BlockPos(v.x(), (int) Math.floor(v.water()) + SHORE_OVER, v.z()));
    }

    /** How far out from Yellowstone's caldera wall (its ring 1) a lake's middle still counts as in the caldera. */
    private static final double CALDERA_RING = 1.1;

    /** Whether a lake's middle lies in hot ground: a geothermal basin, or Yellowstone's caldera. */
    private static boolean hotGround(int x, int z) {
        if (GeologyRoles.roleAt(x, z) == Role.GEOTHERMAL_BASIN) return true;
        double[] l = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.local(x, z);
        return l != null && l[2] <= CALDERA_RING;
    }

    /**
     * The biome a dead volcano's crater lake is painted with (VolcanoGround, LAKE_BIOMES): the volcanic lake, or the
     * frozen lake where its water is iced over. Null in a world without the lake biomes.
     */
    public Holder<Biome> craterLake(boolean iced) {
        if (!lakesOn()) return null;
        return lakes[(iced ? LakeBiomes.Kind.FROZEN : LakeBiomes.Kind.VOLCANIC).ordinal()];
    }

    /** Blocks between the points {@link #lakesAround} asks at: half a lake biome's least side, so none is stepped over. */
    private static final int LAKE_LOOK = 32;

    /**
     * The lakes round a point, for the test command (geology terrain rivers lakes): each lake big enough for a biome of
     * its own with its kind, water surface in blocks squared, the middle its kind is asked at and its water's height,
     * biggest first; then how many lakes were too small, and how many points the network could not answer yet. Asked
     * every {@link #LAKE_LOOK} blocks over the square, off the river network's own lakes: nothing is generated.
     */
    public java.util.List<String> lakesAround(int cx, int cz, int half, Climate.Sampler sampler) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (!lakesOn()) {
            out.add("No lake biomes in this world: a relief world made since LAKE_BIOMES has them.");
            return out;
        }
        java.util.Map<Long, com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView> found = new java.util.HashMap<>();
        int unsure = 0;
        for (int x = cx - half; x <= cx + half; x += LAKE_LOOK) {
            for (int z = cz - half; z <= cz + half; z += LAKE_LOOK) {
                var v = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.lakeViewAt(x, z);
                if (v == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.UNSURE) unsure++;
                else if (v != null) found.putIfAbsent(v.owner(), v);
            }
        }
        java.util.List<com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView> big = new java.util.ArrayList<>();
        int small = 0;
        for (var v : found.values()) {
            if (LakeBiomes.bigEnough(v.area())) big.add(v);
            else small++;
        }
        big.sort((a, b) -> Double.compare(b.area(), a.area()));
        for (var v : big) {
            LakeBiomes.Kind kind = lakeKind(v, sampler);
            out.add(String.format(java.util.Locale.ROOT, "lake %s: area %.0f, middle %d %d, water %.1f",
                    kind == null ? "?" : kind.key, v.area(), v.x(), v.z(), v.water()));
        }
        out.add(String.format(java.util.Locale.ROOT, "%d lakes with a biome, %d too small, %d points not answered yet",
                big.size(), small, unsure));
        return out;
    }

    /** The lakes given a kind so far, by owner, and those too small for one; for the log line (geology debug cost). */
    private static final java.util.concurrent.ConcurrentHashMap<Long, String> LAKES_SEEN = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<Long, Double> SMALL_SEEN = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int MOST_SEEN = 50_000;

    private static void noteLake(com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView v, LakeBiomes.Kind kind) {
        if (LAKES_SEEN.size() < MOST_SEEN) {
            LAKES_SEEN.putIfAbsent(v.owner(), String.format(java.util.Locale.ROOT, "%s %.0f %d %d %.0f",
                    kind.key, v.area(), v.x(), v.z(), v.water()));
        }
    }

    private static void noteSmall(com.jeladastudios.ftsgeology.hydrology.RiverNetwork.LakeView v) {
        if (SMALL_SEEN.size() < MOST_SEEN) SMALL_SEEN.putIfAbsent(v.owner(), v.area());
    }

    /**
     * The lakes given a kind since the server started, by kind, and the drawn lakes too small for one, with the
     * quartiles of their water surfaces, blocks squared: for the log line.
     */
    public static String lakeSummary() {
        java.util.Map<String, Integer> byKind = new java.util.TreeMap<>();
        java.util.List<Double> big = new java.util.ArrayList<>();
        for (String s : LAKES_SEEN.values()) {
            String[] f = s.split(" ");
            byKind.merge(f[0], 1, Integer::sum);
            big.add(Double.parseDouble(f[1]));
        }
        java.util.List<Double> small = new java.util.ArrayList<>(SMALL_SEEN.values());
        return String.format(java.util.Locale.ROOT, "lake biomes: %s; lakes with one %d (area %s), too small %d (area %s)",
                byKind, big.size(), quartiles(big), small.size(), quartiles(small));
    }

    /** Every lake given a kind so far, one a line: owner, kind, area, middle x and z, water. For the log. */
    public static java.util.List<String> lakeList() {
        java.util.List<String> out = new java.util.ArrayList<>();
        LAKES_SEEN.forEach((k, s) -> out.add(k + " " + s));
        java.util.Collections.sort(out);
        return out;
    }

    private static String quartiles(java.util.List<Double> v) {
        if (v.isEmpty()) return "-";
        java.util.Collections.sort(v);
        return String.format(java.util.Locale.ROOT, "%.0f/%.0f/%.0f/%.0f", v.get(v.size() / 4), v.get(v.size() / 2),
                v.get(v.size() * 3 / 4), v.get(v.size() - 1));
    }

    /**
     * Quarts a side of the square a channel's river biome is chosen for at once (CLIMATE_RIVERS): thirty-two blocks, so a
     * river running along the line between two climates changes its biome in lengths, never column by column.
     */
    private static final int RIVER_CELL = 8;
    /** Blocks of the river's water height one choice holds for: the cooling with height comes in steps no finer. */
    private static final int RIVER_STEP = 4;
    /** Vanilla's river ground, as its climate table lays it in a valley: weirdness 0, near inland, middling erosion, the surface. */
    private static final net.minecraft.world.level.levelgen.DensityFunction VALLEY =
            net.minecraft.world.level.levelgen.DensityFunctions.constant(0.0);

    /** Whether the climate's source offers a river biome of another mod; null until first asked. */
    private volatile Boolean modRivers;
    /** Each square's river for each step of its water's height, once chosen. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Holder<Biome>> channelRivers =
            new com.jeladastudios.ftsgeology.util.ColumnCache<>(12);

    /**
     * The biome of a column a channel of the mod's runs through. The preset's one river ({@code minecraft:river}), as it
     * always was, unless the world is made since CLIMATE_RIVERS and the climate's source offers a river biome of another
     * mod (Climate Rivers' cold, lukewarm and warm rivers): then the river the climate would lay there itself. The
     * climate is asked as at a valley of its own, where vanilla's table puts its rivers -- the square's own temperature
     * and humidity, weirdness, continentalness, erosion and depth those of a river's ground -- and the temperature is
     * cooled for the height the river's water stands at, as the belts cool the land round it, so a river up among the
     * snowfields is a cold one and not the warm one of the lowland it runs down to. What comes back is kept if it is a
     * river; anything else (a mod whose valleys are not rivers) and the preset's river stands. Vanilla's frozen river
     * comes with the others where the climate is coldest: the river's water is its own fluid, which vanilla's freezing
     * does not touch ({@code Biome.shouldFreeze} asks for {@code Fluids.WATER}), and no lake is a river column.
     */
    private Holder<Biome> channelRiver(int qx, int qy, int qz, int bx, int bz, Climate.Sampler sampler) {
        if (!WorldgenRevision.has(WorldgenRevision.CLIMATE_RIVERS) || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                || !modRivers()) return river;
        double water = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(bx, bz).water();
        if (!Double.isFinite(water) || water < SEA_LEVEL) water = SEA_LEVEL;
        int step = Math.floorDiv((int) Math.floor(water), RIVER_STEP);
        int cx = Math.floorDiv(qx, RIVER_CELL), cz = Math.floorDiv(qz, RIVER_CELL);
        long key = ((long) cx & 0xFFFFFFL) | (((long) cz & 0xFFFFFFL) << 24) | (((long) step & 0xFFFFL) << 48);
        Holder<Biome> hit = channelRivers.get(key);
        if (hit != null) return hit;
        int mx = cx * RIVER_CELL + RIVER_CELL / 2, mz = cz * RIVER_CELL + RIVER_CELL / 2;
        Climate.TargetPoint p = sampler.sample(mx, 0, mz);
        double t = siteClimate(mx, mz, com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.warmth(sampler, p, mx, mz));
        double metres = TerrainFields.METRES_PER_BLOCK / TerrainContext.params().horizontal();
        double cooled = riverTemperature(t, step * RIVER_STEP, metres);
        Climate.Sampler valley = new Climate.Sampler(
                net.minecraft.world.level.levelgen.DensityFunctions.constant(cooled),
                net.minecraft.world.level.levelgen.DensityFunctions.constant(Climate.unquantizeCoord(p.humidity())),
                VALLEY, VALLEY, VALLEY, VALLEY, sampler.spawnTarget());
        // Asked from nothing and the search's hint forgotten after (ORDER_FREE): the river's question is not the land's.
        forgetHint();
        Holder<Biome> b = parent.getNoiseBiome(mx, QuartPos.fromBlock(step * RIVER_STEP), mz, valley);
        forgetHint();
        Holder<Biome> chosen = b != null && TfcCompat.river(b) ? b : river;
        channelRivers.put(key, chosen);
        return chosen;
    }

    /** Whether the land each quart column of a river runs through has snow on it at the water's height, once asked. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Boolean> snowed = new com.jeladastudios.ftsgeology.util.ColumnCache<>(12);

    /**
     * The preset's river where the land it runs through lies under snow, as vanilla's frozen river (SNOWED_BANKS): the
     * river's biome covers its banks too, and the preset's is a mild one, so every river of the snowy lowland ran in a
     * strip of bare green. The land is asked with no river over it, at the height of the river's water, so that the
     * biome is one all the way up a column. The water itself stays open: it is the mod's own fluid, which the game's
     * freezing does not touch. A river another mod's climate named, or a list without a frozen river, stays as it is.
     */
    private Holder<Biome> snowedRiver(Holder<Biome> b, int qx, int qz, int bx, int bz, Climate.Sampler sampler) {
        if (b != river || !WorldgenRevision.has(WorldgenRevision.SNOWED_BANKS)
                || !com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) return b;
        Holder<Biome> frozen = vanilla(net.minecraft.world.level.biome.Biomes.FROZEN_RIVER);
        if (frozen == null) return b;
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Boolean cold = snowed.get(key);
        if (cold == null) {
            double water = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.at(bx, bz).water();
            int y = !Double.isFinite(water) || water < SEA_LEVEL ? (int) SEA_LEVEL : (int) Math.floor(water);
            boolean[] riverless = RIVERLESS.get();
            boolean was = riverless[0];
            riverless[0] = true;
            try {
                Holder<Biome> land = noiseBiome(qx, QuartPos.fromBlock(y), qz, sampler);
                // The land as it stands in the end (SITED_RIVERS): Yellowstone's plateau has a climate of its own over the
                // belts', and where theirs was snowy its rivers ran frozen blue through green forest, white along the banks.
                // A larch or autumn forest is a mild biome too where the taiga it stands in for is under snow.
                if (WorldgenRevision.has(WorldgenRevision.SITED_RIVERS)) {
                    land = wooded(foreignOnSite(land, qx, QuartPos.fromBlock(y), qz, sampler), qx, qz, sampler);
                }
                cold = snowyLand(land, new net.minecraft.core.BlockPos(bx + 2, y + 1, bz + 2));
            } finally {
                riverless[0] = was;
            }
            if (!com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.unsure()) snowed.put(key, cold);
        }
        return cold ? frozen : b;
    }

    /** Whether a biome's ground lies under snow at a place: it snows there, and it is no water's biome. */
    private static boolean snowyLand(Holder<Biome> land, net.minecraft.core.BlockPos at) {
        return !TfcCompat.river(land) && !TfcCompat.ocean(land) && land.value().hasPrecipitation() && land.value().coldEnoughToSnow(at);
    }

    /**
     * The climate's temperature parameter for a river whose water stands at {@code y}: the parameter {@code t} of the
     * country at the sea, cooled with height as the belts are ({@link AltitudeBelts}), {@code metres} a block. At the sea
     * and under it the parameter is the country's own.
     */
    static double riverTemperature(double t, int y, double metres) {
        if (y <= (int) SEA_LEVEL) return t;
        double summer = AltitudeBelts.at(AltitudeBelts.summer(AltitudeBelts.seaLevel(t)), y, (int) SEA_LEVEL, metres);
        return Math.min(t, AltitudeBelts.temperatureForSummer(summer));
    }

    /**
     * Whether the climate's source offers a river biome that is neither vanilla's nor TerraFirmaCraft's, worked out once:
     * the world's biomes do not change while it runs. Said once in the log, with the rivers it offers.
     */
    private boolean modRivers() {
        Boolean m = modRivers;
        if (m != null) return m;
        java.util.List<String> found = new java.util.ArrayList<>();
        for (Holder<Biome> b : parent.possibleBiomes()) {
            if (b == null || !b.is(net.minecraft.tags.BiomeTags.IS_RIVER)) continue;
            String name = b.unwrapKey().map(k -> k.location().toString()).orElse("");
            found.add(name);
        }
        java.util.Collections.sort(found);
        boolean any = found.stream().anyMatch(n -> !n.isEmpty() && !n.startsWith("minecraft:") && !n.startsWith("tfc:"));
        if (any && WorldgenRevision.has(WorldgenRevision.CLIMATE_RIVERS)) {
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("River channels take the climate's own river biomes: {}", found);
        }
        modRivers = any;
        return any;
    }

    /**
     * The biome the mod's own passes read a column's cold from (SnowCover's snow, RiverWater's glaciers and lake ice):
     * the column's own, but a river the climate gave a channel (CLIMATE_RIVERS) is read as the preset's river it stands
     * in for. The climate's river names the water, for the mod that brings it and for the game; the snow and ice the mod
     * lays round it stay as they are in a world without that mod. Read by its own temperature, a frozen river had a
     * glacier tongue come out at every cold spring and snow lie on every bank over the snow line, where the preset's
     * river, warm enough to rain on under any mountain the relief world has, left both bare. The frozen river of a snowy
     * country (SNOWED_BANKS) is read so too: it gives the banks the game's own layer of snow and nothing more.
     */
    public static Holder<Biome> coldOf(net.minecraft.world.level.WorldGenLevel level, Holder<Biome> b) {
        if (!WorldgenRevision.has(WorldgenRevision.CLIMATE_RIVERS) || !b.is(net.minecraft.tags.BiomeTags.IS_RIVER)) return b;
        if (!com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) return b;
        GeologyBiomeSource ours = of(level.getLevel().getChunkSource().getGenerator().getBiomeSource());
        if (ours == null || ours.river == null) return b;
        boolean snowed = WorldgenRevision.has(WorldgenRevision.SNOWED_BANKS) && b.is(net.minecraft.world.level.biome.Biomes.FROZEN_RIVER);
        if (!snowed && !ours.modRivers()) return b;
        return ours.river.unwrapKey().map(b::is).orElse(false) ? b : ours.river;
    }

    /**
     * The biome a large volcano writes over its own ground ({@code volcano.VolcanoGround}): bare ground (its crater, young
     * lava, fresh ash, a dry highland shield's flank) the volcanic highland, the rest of the mountain belted by height as
     * an arc is. The volcano's skin, not the climate, says what is bare: it grasses a flank over in any climate. Null in a
     * world without the belts, and where the ground is to keep the biome it has.
     */
    public Holder<Biome> volcanoGround(int qx, int qy, int qz, Climate.Sampler sampler, boolean bare) {
        Holder<Biome> highland = roles[Role.VOLCANIC_HIGHLAND.ordinal()];
        if (!beltsOn() || highland == null) return null;
        if (bare) return highland;
        // In dry country a volcano's lower flank keeps the country's own biome, as the arc round it does.
        if (WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS) && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                && !arcWooded(qx, qz, sampler)) {
            double metres = TerrainFields.METRES_PER_BLOCK / TerrainContext.params().horizontal();
            double c = summerAtSea(qx, qz, sampler);
            if (level(AltitudeBelts.at(c, QuartPos.toBlock(qy) + 2, (int) SEA_LEVEL, metres)) <= level(footOf(qx, qz, c, metres))) return null;
        }
        return belts[beltAt(qx, qy, qz, sampler).ordinal()];
    }

    /** Each quart column's rise on a lone massif (ReliefMassifs.riseBlocks), in blocks, once worked out. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Double> massifRise = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    /** Whether a quart column stands on a lone massif's flanks (LONE_MASSIFS), where its own belts lie. */
    private boolean onMassif(int qx, int qz) {
        if (!WorldgenRevision.has(WorldgenRevision.LONE_MASSIFS)) return false;
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Double r = massifRise.get(key);
        if (r == null) {
            r = com.jeladastudios.ftsgeology.worldgen.relief.ReliefMassifs.riseBlocks(QuartPos.toBlock(qx), QuartPos.toBlock(qz));
            massifRise.put(key, r);
        }
        return com.jeladastudios.ftsgeology.worldgen.relief.ReliefMassifs.onFlanks(r);
    }

    /**
     * A lone massif's belt at a quart, {@code summer} its warmth there, {@code base} the climate's own biome: Uludag's
     * belts. Under the montane forest the climate's own country, wooded, beech and oak where it is wet (a forest the
     * climate keeps, or the broadleaf forest), dry open woodland where it is dry (the savanna; the climate's own where it
     * is open woodland already), then the mixed montane forest, the fir and spruce of the subalpine one, the tree line,
     * and the alpine meadow over it all the way to the snow: a massif is an old worn block with soil on its tops, not a
     * range's scree. The scree and the bare rock show where the ground is steep (the cliff rule, LithologyRule), and the
     * snow where its tops are high enough in a cold enough country.
     */
    private Holder<Biome> massifBelt(double summer, Holder<Biome> base) {
        AltitudeBelts.Belt belt = AltitudeBelts.massif(summer, FOOT_WARMTH);
        if (belt == null) {
            if (!base.value().hasPrecipitation()) {
                if (base.is(net.minecraft.tags.BiomeTags.IS_SAVANNA)) return base;
                Holder<Biome> savanna = vanilla(net.minecraft.world.level.biome.Biomes.SAVANNA);
                return savanna != null ? savanna : base;
            }
            if (base.is(net.minecraft.tags.BiomeTags.IS_FOREST) || base.is(net.minecraft.tags.BiomeTags.IS_TAIGA)
                    || base.is(net.minecraft.tags.BiomeTags.IS_JUNGLE)) return base;
            Holder<Biome> forest = vanilla(net.minecraft.world.level.biome.Biomes.FOREST);
            return forest != null ? forest : belts[AltitudeBelts.Belt.MONTANE.ordinal()];
        }
        return belts[belt.ordinal()];
    }

    /** The parent's own biomes looked for by name, once each: null where it has none of that name (another mod's list). */
    private final java.util.concurrent.ConcurrentHashMap<net.minecraft.resources.ResourceKey<Biome>, java.util.Optional<Holder<Biome>>> vanilla =
            new java.util.concurrent.ConcurrentHashMap<>();

    private Holder<Biome> vanilla(net.minecraft.resources.ResourceKey<Biome> key) {
        java.util.Optional<Holder<Biome>> hit = vanilla.get(key);
        if (hit == null) {
            hit = parent.possibleBiomes().stream().filter(h -> h.is(key)).findFirst();
            vanilla.putIfAbsent(key, hit);
        }
        return hit.orElse(null);
    }

    /** The climate's humidity under which a volcanic arc stays bare highland, its ash unweathered. */
    private static final double ARC_DRY = -0.35;

    /**
     * The climate's humidity from which a volcanic arc is wooded from its foot up (LOOSE_BORDERS), where the list's own
     * forests begin, and how far either way of it the woods come and go, some sixty blocks of ordinary country.
     */
    private static final double ARC_WET = -0.1, ARC_WET_EDGE = 0.07;

    /**
     * Whether a volcanic arc's own forest stands here from the foot up. In drier country, and in cold, the arc is clothed as
     * a fold belt is: the climate's own savanna or badlands at its foot, a belt of forest only where the ground has climbed
     * into its cool. The arc's forest stood wall to wall with the badlands before, whatever the rain.
     */
    private boolean arcWooded(int qx, int qz, Climate.Sampler sampler) {
        double damp = humidityAt(qx, qz, sampler) - ARC_WET;
        if (Math.abs(damp) >= ARC_WET_EDGE) return damp > 0;
        return damp + com.jeladastudios.ftsgeology.worldgen.relief.LandEdges.ragged(TerrainContext.seed(), QuartPos.toBlock(qx),
                QuartPos.toBlock(qz), ARC_WET_EDGE) > 0;
    }

    /** Each quart column's answer to {@link #riftSavanna}, once worked out. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Boolean> riftSavanna = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    /**
     * Whether a rift's floor is the rift valley's dry savanna here (CLIMATE_RIFTS), by the climate alone: Afar's and the
     * Kenyan rift's floor lies in a rain shadow and is grass and thorn, the Rhine's is meadow and wood, Baikal's shore is
     * taiga. Where it is not, the floor and its walls are clothed as any other land is, by the climate's own list and by
     * height. Only the plants change: the rift's cracks, its lava, its hot ground and its steps go by its role, not by its
     * biome.
     */
    private boolean riftSavanna(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Boolean hit = riftSavanna.get(key);
        if (hit == null) {
            hit = com.jeladastudios.ftsgeology.worldgen.relief.LandEdges.dryRift(TerrainContext.seed(), QuartPos.toBlock(qx),
                    QuartPos.toBlock(qz), com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.warmthAt(sampler, qx, qz),
                    humidityAt(qx, qz, sampler));
            riftSavanna.put(key, hit);
        }
        return hit;
    }

    /** Each column's humidity, once worked out. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Double> humidity = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    private boolean dry(int qx, int qz, Climate.Sampler sampler) {
        return humidityAt(qx, qz, sampler) < ARC_DRY;
    }

    private double humidityAt(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Double h = humidity.get(key);
        if (h == null) {
            // Both at once: the belt asked for next wants the same place's temperature, kept as beltAt keeps it.
            h = (double) com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.wetnessAt(sampler, qx, qz);
            humidity.put(key, h);
            if (seaLevel.get(key) == null) {
                double t = siteClimate(qx, qz, com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.warmthAt(sampler, qx, qz));
                seaLevel.put(key, AltitudeBelts.summer(AltitudeBelts.seaLevel(t))
                        + AltitudeBelts.waver(QuartPos.toBlock(qx), QuartPos.toBlock(qz)));
            }
        }
        return h;
    }

    /** Whether the mountains are belted: a world made since the belts came, with them named in its preset. */
    private boolean beltsOn() {
        return belts != null && WorldgenRevision.has(WorldgenRevision.CLIMATE_BELTS);
    }

    /** The summer temperature at the sea under each column, with its wavering, once worked out. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Double> seaLevel = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    /** How far over the sea a climate's foot is taken, in blocks: the country its own biome is laid on. */
    private static final int FOOT_RISE = 30;

    private double footOf(int qx, int qz, double c, double metres) {
        double[] f = climate.get().feet;
        int i = 5 * columnSlot(qx, qz);
        if (f[i] == qx && f[i + 1] == qz && f[i + 2] == c && f[i + 3] == metres) return f[i + 4];
        double foot = AltitudeBelts.at(c - BeltShift.at(QuartPos.toBlock(qx), QuartPos.toBlock(qz)),
                (int) SEA_LEVEL + FOOT_RISE, (int) SEA_LEVEL, metres);
        f[i] = qx;
        f[i + 1] = qz;
        f[i + 2] = c;
        f[i + 3] = metres;
        f[i + 4] = foot;
        return foot;
    }

    /** The summer warmth, degrees Celsius, over which ground is the climate's own country and not yet a belt of a range. */
    private static final double FOOT_WARMTH = 16.0;

    /** A belt's place going up, the climate's own country under the lowest: for comparing ground with its foot. */
    private static int level(double summer) {
        return summer >= FOOT_WARMTH ? -1 : AltitudeBelts.belt(summer).ordinal();
    }

    /**
     * A quart column's climate temperature parameter, {@code t} the noise's, with Yellowstone's swell's own drawn over
     * it (YELLOWSTONE_CLIMATE, ReliefYellowstone.temperature): the belts, the foot of a climate's own country and the
     * dry test all read the one climate there, as ColumnClimate does for the lines and the soil. The relief world's
     * overworld only: this source is the overworld's.
     */
    private static double siteClimate(int qx, int qz, double t) {
        int x = QuartPos.toBlock(qx), z = QuartPos.toBlock(qz);
        // A lone massif's own climate too (LONE_MASSIFS), as ColumnClimate reads it.
        return com.jeladastudios.ftsgeology.worldgen.relief.ReliefMassifs.temperature(x, z,
                com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.temperature(x, z, t));
    }

    /** The summer temperature at the sea under a column, with its wavering, once worked out. */
    private double summerAtSea(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Double c = seaLevel.get(key);
        if (c == null) {
            double t = siteClimate(qx, qz, com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.warmthAt(sampler, qx, qz));
            c = AltitudeBelts.summer(AltitudeBelts.seaLevel(t)) + AltitudeBelts.waver(QuartPos.toBlock(qx), QuartPos.toBlock(qz));
            seaLevel.put(key, c);
        }
        return c;
    }

    /** The belt a quart of a mountain is in, from the climate round it and its height. See {@link AltitudeBelts}. */
    private AltitudeBelts.Belt beltAt(int qx, int qy, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Double c = seaLevel.get(key);
        if (c == null) {
            double t = siteClimate(qx, qz, com.jeladastudios.ftsgeology.worldgen.relief.ClimateDensity.warmthAt(sampler, qx, qz));
            c = AltitudeBelts.summer(AltitudeBelts.seaLevel(t)) + AltitudeBelts.waver(QuartPos.toBlock(qx), QuartPos.toBlock(qz));
            seaLevel.put(key, c);
        }
        double metres = TerrainFields.METRES_PER_BLOCK / TerrainContext.params().horizontal();
        return AltitudeBelts.belt(AltitudeBelts.at(c, QuartPos.toBlock(qy) + 2, (int) SEA_LEVEL, metres));
    }

    /**
     * What a column would have been if vanilla had not called it a river. The river line is a contour, so a step
     * to either side of it leaves it; the first neighbour that is not water is the land this column belongs to.
     * Falls back to the river itself, which is no worse than before.
     */
    private Holder<Biome> ashore(int qx, int qy, int qz, Climate.Sampler sampler, Holder<Biome> base) {
        for (int[] o : ASHORE) {
            Holder<Biome> near = parentAt(qx + o[0], qy, qz + o[1], sampler);
            if (!TfcCompat.river(near) && !TfcCompat.ocean(near) && !TfcCompat.beach(near)
                    && !underground(near)) {
                return near;
            }
        }
        return base;
    }

    /** How far out, in quarts, the land round a climate's river with no channel in it is looked for, nearest first. */
    private static final int[] RIVER_LAND = {4, 8, 16, 24};

    /**
     * The land a climate's river with no channel in it stands in, looked for further out than {@link #ashore}: the
     * nearest land biome round it, a shore if there is nothing else, the river itself if there is not even that.
     */
    private Holder<Biome> inland(int qx, int qy, int qz, Climate.Sampler sampler, Holder<Biome> river) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Holder<Biome> known = inlandOf.get(key);
        if (known != null) return known;
        Holder<Biome> found = river;
        search:
        for (int r : RIVER_LAND) {
            Holder<Biome> shore = null;
            for (int[] w : WAYS) {
                Holder<Biome> near = parentAt(qx + w[0] * r, qy, qz + w[1] * r, sampler);
                if (TfcCompat.river(near) || TfcCompat.ocean(near) || underground(near)) continue;
                if (!TfcCompat.beach(near)) {
                    found = near;
                    break search;
                }
                if (shore == null) shore = near;
            }
            // Only shore at this distance: that is the land here, without looking further for more.
            if (shore != null) {
                found = shore;
                break;
            }
        }
        inlandOf.put(key, found);
        return found;
    }

    /** Each column's answer from {@link #inland}: structures and the search ask the same columns over and over. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Holder<Biome>> inlandOf = new com.jeladastudios.ftsgeology.util.ColumnCache<>(12);

    /** Below this the offset's ground is under the sea whatever the rest of the terrain does to it; not looked at. */
    private static final double COAST_LOW = 60.0;
    /** How far out, in quarts, the land a dry coast belongs to is looked for, nearest first. */
    private static final int[] INLAND = {4, 8, 16, 32, 64};
    private static final int[][] WAYS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};

    /** A column's answer, the same at every height of it; {@code land} null where the sea is the sea. */
    private record Coast(Holder<Biome> land) {}

    private final com.jeladastudios.ftsgeology.util.ColumnCache<Coast> coasts = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    /**
     * The land biome for a column the climate calls sea but whose ground stands out of the water, or null. Dry is the
     * built column's own answer ({@link RawGround#wet}), asked only where the offset alone could put ground near the
     * surface. The land is the nearest column round it the parent calls land, read at the ground's height; in worlds
     * made since {@link WorldgenRevision#INLAND_CLIMATE}, the land the climate itself has there (see {@link #inlandClimate}).
     */
    private Holder<Biome> dryCoast(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Coast known = coasts.get(key);
        if (known != null) return known.land();
        Holder<Biome> land = null;
        int bx = QuartPos.toBlock(qx) + 2, bz = QuartPos.toBlock(qz) + 2;
        if (RawGround.ready()) {
            double h = RawGround.heightAt(bx, bz);
            if (h > COAST_LOW && !RawGround.wet(bx, bz)) {
                land = WorldgenRevision.has(WorldgenRevision.INLAND_CLIMATE)
                        ? inlandClimate(qx, qz, h, sampler) : landBeside(qx, qz, h, sampler);
            }
        }
        coasts.put(key, new Coast(land));
        return land;
    }

    /**
     * Where the climate's continentalness is read for dry ground it calls sea: just inland of the coast's band. The
     * temperature, the humidity and the rest stay the column's own, and the erosion no higher than a continent's quiet
     * interior: an ocean plate's is a flat sea floor's, and read as land it gave windswept savanna across a temperate
     * birch country, a third of the plateau.
     */
    private static final double[] INLAND_CONTINENTS = {-0.05, 0.15, 0.45};
    private static final double INLAND_EROSION_MAX = 0.4;
    /** The world's sampler, and the same sampler with its continentalness set inland at each depth; made once per world. */
    private volatile Climate.Sampler inlandFrom;
    private volatile Climate.Sampler[] inlandSamplers;

    /**
     * The land biome the climate has for dry ground it calls sea, asked again with the column's continentalness moved
     * inland. Ground an ocean plate carries up out of the sea -- the flank of a range beside it -- kept the sea's
     * continentalness, and the biome was the deep ocean over a grass plateau three hundred blocks across: no herds, a
     * shipwreck on a hill. Asking for the nearest land round it reached a quarter of a kilometre and left the middle
     * the sea, inside a line drawn at that distance. The climate's own land for the place has no reach to run out of.
     */
    private Holder<Biome> inlandClimate(int qx, int qz, double h, Climate.Sampler sampler) {
        Climate.Sampler[] inlands = inlandSamplers;
        if (inlandFrom != sampler || inlands == null) {
            inlands = new Climate.Sampler[INLAND_CONTINENTS.length];
            for (int i = 0; i < inlands.length; i++) {
                inlands[i] = new Climate.Sampler(sampler.temperature(), sampler.humidity(),
                        net.minecraft.world.level.levelgen.DensityFunctions.constant(INLAND_CONTINENTS[i]),
                        sampler.erosion().clamp(-1.0, INLAND_EROSION_MAX),
                        sampler.depth(), sampler.weirdness(), sampler.spawnTarget());
            }
            inlandSamplers = inlands;
            inlandFrom = sampler;
        }
        int qy = QuartPos.fromBlock((int) Math.max(h, SEA_LEVEL) + 2);
        // Just inland first; a climate whose beaches reach further in -- up a mountain's flank by the sea -- further on.
        for (Climate.Sampler inlandAt : inlands) {
            Holder<Biome> land = parentAt(qx, qy, qz, inlandAt);
            if (plainLand(land)) return land;
        }
        Climate.Sampler inland = inlands[0];
        // The climate's own river or beach there, with no channel and no shore under it: the land beside it in the same
        // inland climate, as a climate's river with no channel is given the land round it.
        for (int r : RIVER_LAND) {
            for (int[] w : WAYS) {
                Holder<Biome> near = parentAt(qx + w[0] * r, qy, qz + w[1] * r, inland);
                if (plainLand(near)) return near;
            }
        }
        return landBeside(qx, qz, h, sampler);
    }

    /** A land biome of the surface: not the sea, a river, a beach or a cave. */
    private boolean plainLand(Holder<Biome> b) {
        return !TfcCompat.ocean(b) && !TfcCompat.river(b) && !TfcCompat.beach(b) && !underground(b);
    }

    /** How far over the sea, in blocks, the climate's beach may stand and still be a beach. */
    private static final double BEACH_RISE = 4.0;

    private final com.jeladastudios.ftsgeology.util.ColumnCache<Coast> beaches = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    /**
     * The land biome for a column the climate calls beach whose ground stands dry and well over the sea, or null where it
     * is a beach indeed (or no land lies near). The land is found as a dry coast's is.
     */
    private Holder<Biome> highBeach(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Coast known = beaches.get(key);
        if (known != null) return known.land();
        Holder<Biome> land = null;
        int bx = QuartPos.toBlock(qx) + 2, bz = QuartPos.toBlock(qz) + 2;
        if (RawGround.ready()) {
            double h = RawGround.heightAt(bx, bz);
            // A beach the climate lays a long way up a mountain had no land round it the search could reach, and stayed
            // sand at a hundred and eighty blocks: the climate's own land there, as for dry ground it calls sea.
            if (h >= SEA_LEVEL + BEACH_RISE && !RawGround.wet(bx, bz)) {
                land = WorldgenRevision.has(WorldgenRevision.INLAND_CLIMATE)
                        ? inlandClimate(qx, qz, h, sampler) : landBeside(qx, qz, h, sampler);
            }
        }
        beaches.put(key, new Coast(land));
        return land;
    }

    /**
     * The land the climate puts nearest a column standing at {@code h}, read at that height: the climate's own coast is a
     * strip of shore between its sea and its land, and ground past it on the land side of the real water is the land
     * beyond the strip. A shore only if there is no other; null if there is none either.
     */
    private Holder<Biome> landBeside(int qx, int qz, double h, Climate.Sampler sampler) {
        int qy = QuartPos.fromBlock((int) Math.max(h, SEA_LEVEL) + 2);
        Holder<Biome> shore = null;
        for (int r : INLAND) {
            for (int[] w : WAYS) {
                Holder<Biome> near = parentAt(qx + w[0] * r, qy, qz + w[1] * r, sampler);
                if (TfcCompat.ocean(near) || TfcCompat.river(near) || TfcCompat.beach(near) || underground(near)) continue;
                if (!shoreline(near)) return near;
                if (shore == null) shore = near;
            }
        }
        return shore;
    }

    /** Whether the running world lays its beaches by the water (SHORE_BANDS): the relief world made since. */
    private static boolean shoreBands() {
        return com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && WorldgenRevision.has(WorldgenRevision.SHORE_BANDS);
    }

    /** Ground under this is under water at the sea's level once built (the sea's top block, see RawGround.wet). */
    private static final double SHORE_WET = 62.0;
    /** How far out, in blocks, water at the sea's level is looked for round a quart column's middle (SHORE_BANDS). */
    private static final int[] SHORE_REACH = {6, 12};
    /** How far out, in quarts, the beach the climate lays beside low ground at the water is looked for, nearest first. */
    private static final int[] BEACH_NEAR = {1, 2, 3, 4, 6, 8};

    private final com.jeladastudios.ftsgeology.util.ColumnCache<Byte> waterNear = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Coast> waterlines = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Coast> dryBeaches = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    /**
     * Whether ground under the sea's level, and so water, lies at a quart column's middle or within {@link #SHORE_REACH}
     * of it (SHORE_BANDS). The ground's own tiles, uncut: a river's channel is not the sea's water, and a beach is not a
     * river's bank.
     */
    private boolean byTheWater(int qx, int qz) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        // With no rivers on this thread (withoutRivers) a rift's crack lies open where a channel chokes it: neither read
        // from the others' table nor written into it, so that it is the same whoever asked first.
        boolean hidden = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.hidden();
        Byte known = hidden ? null : waterNear.get(key);
        if (known != null) return known != 0;
        int bx = QuartPos.toBlock(qx) + 2, bz = QuartPos.toBlock(qz) + 2;
        boolean blunt = com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntAt(bx, bz);
        boolean near = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundAt(bx, bz) < SHORE_WET;
        for (int r : SHORE_REACH) {
            for (int[] w : WAYS) {
                if (near) break;
                blunt |= com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntAt(bx + w[0] * r, bz + w[1] * r);
                near = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundAt(bx + w[0] * r, bz + w[1] * r) < SHORE_WET;
            }
        }
        // Read over the edge of a built tile by a search on the server's thread: the blunt ground's answer is not the one
        // a chunk made here reads, and the chunks share this table.
        if (!blunt && !hidden) waterNear.put(key, (byte) (near ? 1 : 0));
        return near;
    }

    /**
     * The beach for dry ground the climate calls sea that stands low by the water (SHORE_BANDS), or null where it is not
     * a shore: the nearest beach the climate lays round it, read at the ground's height. Only ground under the height a
     * beach may stand at ({@link #BEACH_RISE}) with water near it.
     */
    private Holder<Biome> waterlineBeach(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        boolean hidden = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.hidden();
        Coast known = hidden ? null : waterlines.get(key);
        if (known != null) return known.land();
        Holder<Biome> beach = null;
        boolean keep = true;
        int bx = QuartPos.toBlock(qx) + 2, bz = QuartPos.toBlock(qz) + 2;
        if (RawGround.ready()) {
            double h = RawGround.heightAt(bx, bz);
            boolean low = h < SEA_LEVEL + BEACH_RISE;
            boolean byWater = low && byTheWater(qx, qz);
            // An answer byTheWater would not keep is not kept here either.
            keep = !low || waterNear.get(key) != null;
            if (byWater) {
                int qy = QuartPos.fromBlock((int) Math.max(h, SEA_LEVEL) + 2);
                search:
                for (int r : BEACH_NEAR) {
                    for (int[] w : WAYS) {
                        Holder<Biome> near = parentAt(qx + w[0] * r, qy, qz + w[1] * r, sampler);
                        if (TfcCompat.beach(near) && !underground(near) && !basaltCliffs(near)) {
                            beach = near;
                            break search;
                        }
                    }
                }
            }
        }
        if (keep && !hidden) waterlines.put(key, new Coast(beach));
        return beach;
    }

    /** The land for a beach with no water near it (SHORE_BANDS): the climate's own land at the ground's height, or null. */
    private Holder<Biome> dryBeach(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Coast known = dryBeaches.get(key);
        if (known != null) return known.land();
        Holder<Biome> land = null;
        if (RawGround.ready()) {
            double h = RawGround.heightAt(QuartPos.toBlock(qx) + 2, QuartPos.toBlock(qz) + 2);
            land = inlandClimate(qx, qz, h, sampler);
            if (land != null && !plainLand(land)) land = null;
        }
        dryBeaches.put(key, new Coast(land));
        return land;
    }

    private final com.jeladastudios.ftsgeology.util.ColumnCache<Byte> wide = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);
    /** The climate's own beaches, warm and cold, looked up once; null in a climate without them (another mod's world). */
    private volatile Holder<Biome>[] sands;

    /**
     * The beach of a quiet coast ({@link com.jeladastudios.ftsgeology.worldgen.relief.Beaches#beach}) for a column whose
     * biome so far is {@code base}, or null where it has none: the snowy beach where that biome is a snowy one. A desert
     * comes down to the sea as it is, sand already, and a mangrove swamp is a warm coast's own shore.
     */
    private Holder<Biome> wideBeach(int qx, int qz, Holder<Biome> base) {
        if (base.is(net.minecraft.world.level.biome.Biomes.DESERT) || base.is(net.minecraft.world.level.biome.Biomes.MANGROVE_SWAMP)) return null;
        Holder<Biome>[] s = sands;
        if (s == null) {
            @SuppressWarnings("unchecked")
            Holder<Biome>[] found = new Holder[2];
            for (Holder<Biome> b : parent.possibleBiomes()) {
                if (b.is(net.minecraft.world.level.biome.Biomes.BEACH)) found[0] = b;
                else if (b.is(net.minecraft.world.level.biome.Biomes.SNOWY_BEACH)) found[1] = b;
            }
            sands = s = found;
        }
        if (s[0] == null || s[1] == null) return null;
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        boolean hidden = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.hidden();
        Byte known = hidden ? null : wide.get(key);
        if (known == null) {
            known = (byte) (com.jeladastudios.ftsgeology.worldgen.relief.Beaches.beach(
                    QuartPos.toBlock(qx) + 2, QuartPos.toBlock(qz) + 2) ? 1 : 0);
            if (!hidden) wide.put(key, known);
        }
        return known == 0 ? null : frozen(base) ? s[1] : s[0];
    }

    private final com.jeladastudios.ftsgeology.util.ColumnCache<Coast> basaltShores = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);
    /** How far out, in quarts, the shore a basalt cliff off basalt is given is looked for, nearest first. */
    private static final int[] SHORE_RINGS = {2, 4, 8, 16, 32};

    /**
     * The shore for a column the climate calls a basalt cliff where the rock is not basalt, or null where it is (the
     * cliff stays). The nearest beach or shore the climate puts round it that is not a basalt cliff; failing one, the
     * stony shore; failing that, the land beside it.
     */
    private Holder<Biome> otherShore(int qx, int qy, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Coast known = basaltShores.get(key);
        if (known != null) return known.land();
        Holder<Biome> shore = null;
        int bx = QuartPos.toBlock(qx) + 2, bz = QuartPos.toBlock(qz) + 2;
        if (!basaltCoast(bx, bz)) {
            search:
            for (int r : SHORE_RINGS) {
                for (int[] w : WAYS) {
                    Holder<Biome> near = parentAt(qx + w[0] * r, qy, qz + w[1] * r, sampler);
                    if (basaltCliffs(near) || underground(near) || TfcCompat.ocean(near) || TfcCompat.river(near)) continue;
                    if (TfcCompat.beach(near) || shoreline(near)) {
                        shore = near;
                        break search;
                    }
                }
            }
            if (shore == null) shore = stonyShore();
            if (shore == null && RawGround.ready()) shore = landBeside(qx, qz, RawGround.heightAt(bx, bz), sampler);
        }
        basaltShores.put(key, new Coast(shore));
        return shore;
    }

    /**
     * Whether the rock at a coast is basalt: a mantle plume's flood basalts, the ocean crust of an island on an ocean
     * plate, the lavas down the middle of a rift. An arc's andesite and tuff is not, nor a rift's sandstone shoulders.
     */
    static boolean basaltCoast(int x, int z) {
        var c = com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.column(TerrainContext.seed(), TerrainContext.params(), x, z);
        return switch (c.setting()) {
            case HOTSPOT -> c.weight() >= 0.5;
            case OCEAN_FLOOR -> true;
            case RIFT -> c.weight() >= 0.5 && com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.riftFill(c) >= RIFT_BASALT_FILL;
            default -> false;
        };
    }

    /** How deep a rift's fill has to be for its coast to be basalt: the axis, where the flows lie thickest. */
    private static final int RIFT_BASALT_FILL = 30;

    private volatile Holder<Biome> stony;
    private volatile boolean stonyLooked;

    /** Vanilla's stony shore, if the parent can give it; else any shore of its own. */
    private Holder<Biome> stonyShore() {
        if (!stonyLooked) {
            Holder<Biome> any = null, found = null;
            for (Holder<Biome> b : parent.possibleBiomes()) {
                String id = b.unwrapKey().map(k -> k.location().toString()).orElse("");
                if (id.equals("minecraft:stony_shore")) found = b;
                else if (any == null && shoreline(b) && !basaltCliffs(b)) any = b;
            }
            stony = found != null ? found : any;
            stonyLooked = true;
        }
        return stony;
    }

    /** Terralith's sea cliff of columnar basalt. */
    private boolean basaltCliffs(Holder<Biome> biome) {
        return (kindOf(biome) & BASALT_CLIFFS) != 0;
    }

    /** A coast's own biome that is not tagged a beach: vanilla's stony shore, a terrain mod's rocky or gravel shores. */
    private static boolean shoreline(Holder<Biome> biome) {
        return biome.unwrapKey().map(k -> k.location().getPath().contains("shore")).orElse(false);
    }

    /** The ones of ours that are green and warm, and so out of place under snow. */
    private static final java.util.EnumSet<Role> WARM =
            java.util.EnumSet.of(Role.GEOTHERMAL_BASIN, Role.RIFT_VALLEY, Role.ALLUVIAL_PLAIN);

    /** Whether a biome belongs under the ground. See {@link #kindOf}. */
    private boolean underground(Holder<Biome> biome) {
        return (kindOf(biome) & UNDERGROUND) != 0;
    }

    /** Whether a biome is one of the snowy ones. */
    private boolean frozen(Holder<Biome> biome) {
        return (kindOf(biome) & FROZEN) != 0;
    }

    private static final int UNDERGROUND = 1, FROZEN = 2, MOUNTAIN = 4, BASALT_CLIFFS = 8, FOREIGN = 16, OWN = 32,
            LARCHES = 64, BROADLEAF = 128, SWAMP = 256, WINDSWEPT = 512;

    /** Whether a biome is one of vanilla's mountain ones, from the meadow up to the peaks. */
    private boolean mountain(Holder<Biome> biome) {
        return (kindOf(biome) & MOUNTAIN) != 0;
    }

    /** What each biome the parent hands back is, worked out once per biome rather than for every quarter-block. */
    private final java.util.Map<Holder<Biome>, Integer> kinds = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Matched by name, as {@code ThermalBiomes} does, because 1.20 has no tag for caves and a terrain mod's own caves
     * and snow should count too.
     */
    private int kindOf(Holder<Biome> biome) {
        Integer known = kinds.get(biome);
        if (known != null) return known;
        int kind = biome.unwrapKey().map(k -> {
            String p = k.location().getPath();
            int bits = 0;
            if (p.contains("cave") || p.contains("deep_dark")) bits |= UNDERGROUND;
            // Alex's Caves' biomes are all caves, the abyssal chasm, the forlorn hollows and the candy cavity too
            // (MOD_CAVE_BIOMES): taken for land, the belts and a named mountain were laid over them.
            if (k.location().getNamespace().equals(com.jeladastudios.ftsgeology.compat.AlexsCavesBiomes.MODID)
                    && WorldgenRevision.has(WorldgenRevision.MOD_CAVE_BIOMES)) bits |= UNDERGROUND;
            if (k.location().getNamespace().equals("minecraft") && (p.equals("meadow") || p.equals("grove")
                    || p.equals("snowy_slopes") || p.endsWith("_peaks"))) bits |= MOUNTAIN;
            if (p.startsWith("snowy") || p.startsWith("frozen") || p.startsWith("ice")
                    || p.equals("grove") || p.equals("jagged_peaks")) bits |= FROZEN;
            if (k.location().getNamespace().equals("terralith") && p.equals("basalt_cliffs")) bits |= BASALT_CLIFFS;
            if (biome.is(net.minecraftforge.common.Tags.Biomes.IS_SWAMP)) bits |= SWAMP;
            if (k.location().getNamespace().equals("minecraft") && p.startsWith("windswept")) bits |= WINDSWEPT;
            // Another mod's: neither vanilla's nor the mod's own.
            if (!k.location().getNamespace().equals("minecraft")
                    && !k.location().getNamespace().equals(com.jeladastudios.ftsgeology.GeysersMod.MODID)) bits |= FOREIGN;
            // The mod's own (YELLOWSTONE_CLIMATE keeps them on the plateau).
            if (k.location().getNamespace().equals(com.jeladastudios.ftsgeology.GeysersMod.MODID)) bits |= OWN;
            // What a larch forest or an autumn forest may lie over (BIG_TREES): the forests, and the open land between them,
            // or a wood would be full of holes where the climate breaks into plains and meadows.
            if ((bits & OWN) != 0) {
                // The subalpine belt's lowest edge too: the belts' line wavers. A river's alluvial plain stays the river's.
                if (p.equals("montane_forest") || p.equals("subalpine_forest")) bits |= LARCHES | BROADLEAF;
                if (p.equals("treeline")) bits |= LARCHES;
            } else if (k.location().getNamespace().equals("minecraft")) {
                if (p.contains("forest") || p.endsWith("plains") && !p.startsWith("snowy") || p.equals("meadow")) bits |= LARCHES | BROADLEAF;
                if (p.equals("windswept_hills") || p.equals("savanna") || p.equals("savanna_plateau") || p.endsWith("taiga") && !p.startsWith("snowy")) bits |= LARCHES;
            } else if ((bits & UNDERGROUND) == 0 && !biome.is(net.minecraft.tags.BiomeTags.IS_JUNGLE)
                    && !biome.is(net.minecraft.tags.BiomeTags.IS_SAVANNA)) {
                if (biome.is(net.minecraft.tags.BiomeTags.IS_TAIGA)) bits |= LARCHES;
                else if (biome.is(net.minecraft.tags.BiomeTags.IS_FOREST)) bits |= LARCHES | BROADLEAF;
            }
            return bits;
        }).orElse(0);
        kinds.put(biome, kind);
        return kind;
    }
}
