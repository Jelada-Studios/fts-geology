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

    private static final class ClimateTable {
        final long[] keys = new long[CLIMATE_SLOTS];
        @SuppressWarnings("unchecked")
        final Holder<Biome>[] values = new Holder[CLIMATE_SLOTS];

        ClimateTable() {
            java.util.Arrays.fill(keys, Long.MIN_VALUE);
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
            return fromParent(qx, qy, qz, sampler);
        }
        double ground = RiverDensity.cut(bx, bz, com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundAt(bx, bz));
        int step = depthStep(ground, qy);
        long key = ((long) qx & 0xFFFFFFL) | (((long) qz & 0xFFFFFFL) << 24) | ((long) step << 48);
        ClimateTable t = climate.get();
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
        Holder<Biome> b = fromParent(qx, ask, qz, sampler);
        t.keys[slot] = key;
        t.values[slot] = b;
        return b;
    }

    /** The parent's biome at a quart, in the relief world with the search started from nothing (ORDER_FREE, see forgetHint). */
    private Holder<Biome> parentAt(int qx, int qy, int qz, Climate.Sampler sampler) {
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && WorldgenRevision.has(WorldgenRevision.ORDER_FREE)) {
            forgetHint();
        }
        return fromParent(qx, qy, qz, sampler);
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
        return foreignOnSite(noiseBiome(qx, qy, qz, sampler), qx, qy, qz, sampler);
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
                base = land;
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
        if (!blunt && !sea && !underground(base)) {
            boolean onChannel = river != null && !RIVERLESS.get()[0]
                    && com.jeladastudios.ftsgeology.hydrology.RiverNetwork.onRiver(bx, bz, ON_CHANNEL);
            if (onChannel && !TfcCompat.beach(base)) return river;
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
        Role role = GeologyRoles.roleAt(bx, bz);
        Holder<Biome> ours = roles[role.ordinal()];
        // The relief world clothes all its dry land by height, not only the ground a range's role covers: the edge of
        // a role is a line across the country, and a forest belt stopping on it ran straight up a hillside into
        // savanna. Each climate keeps its own biome at its foot; a belt takes over only where the ground has climbed
        // into one colder than the foot's, so the belts follow the ground's own contours.
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() && beltsOn() && !sea && !underground(base)
                && !TfcCompat.beach(base) && (role == Role.NONE || role == Role.OROGENIC_HIGHLAND)) {
            double c = summerAtSea(qx, qz, sampler);
            double metres = TerrainFields.METRES_PER_BLOCK / TerrainContext.params().horizontal();
            double here = AltitudeBelts.at(c, QuartPos.toBlock(qy) + 2, (int) SEA_LEVEL, metres);
            // Ground no higher than the foot is the climate's own country whatever the lines' shift there (BELT_FACES:
            // with the foot read without the shift, a cold wander would belt lowland by the sea). It always was: with
            // one waver in both, ground under the foot was never colder than it.
            if (WorldgenRevision.has(WorldgenRevision.BELT_FACES) && QuartPos.toBlock(qy) + 2 <= (int) SEA_LEVEL + FOOT_RISE) return base;
            // The foot is the country's, not this face's: without the faces' shift (BeltShift), which is for the lines.
            // The same for every quart up a column: the thread keeps the last column's (the quarts come up a column).
            double foot = footOf(qx, qz, c, metres);
            return level(here) > level(foot) ? belts[AltitudeBelts.belt(here).ordinal()] : base;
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

    /**
     * The biome a large volcano writes over its own ground ({@code volcano.VolcanoGround}): bare ground (its crater, young
     * lava, fresh ash, a dry highland shield's flank) the volcanic highland, the rest of the mountain belted by height as
     * an arc is. The volcano's skin, not the climate, says what is bare: it grasses a flank over in any climate. Null in a
     * world without the belts.
     */
    public Holder<Biome> volcanoGround(int qx, int qy, int qz, Climate.Sampler sampler, boolean bare) {
        Holder<Biome> highland = roles[Role.VOLCANIC_HIGHLAND.ordinal()];
        if (!beltsOn() || highland == null) return null;
        if (bare) return highland;
        return belts[beltAt(qx, qy, qz, sampler).ordinal()];
    }

    /** The climate's humidity under which a volcanic arc stays bare highland, its ash unweathered. */
    private static final double ARC_DRY = -0.35;

    /** Each column's humidity, once worked out. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Double> humidity = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    private boolean dry(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Double h = humidity.get(key);
        if (h == null) {
            // One sample for both: the belt asked for next wants the same sample's temperature, kept as beltAt keeps it.
            Climate.TargetPoint p = sampler.sample(qx, 0, qz);
            h = (double) Climate.unquantizeCoord(p.humidity());
            humidity.put(key, h);
            if (seaLevel.get(key) == null) {
                double t = siteClimate(qx, qz, Climate.unquantizeCoord(p.temperature()));
                seaLevel.put(key, AltitudeBelts.summer(AltitudeBelts.seaLevel(t))
                        + AltitudeBelts.waver(QuartPos.toBlock(qx), QuartPos.toBlock(qz)));
            }
        }
        return h < ARC_DRY;
    }

    /** Whether the mountains are belted: a world made since the belts came, with them named in its preset. */
    private boolean beltsOn() {
        return belts != null && WorldgenRevision.has(WorldgenRevision.CLIMATE_BELTS);
    }

    /** The summer temperature at the sea under each column, with its wavering, once worked out. */
    private final com.jeladastudios.ftsgeology.util.ColumnCache<Double> seaLevel = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    /** How far over the sea a climate's foot is taken, in blocks: the country its own biome is laid on. */
    private static final int FOOT_RISE = 30;

    /** The last column's foot on this thread: {qx, qz, summer at the sea, metres a block, foot}. */
    private static final ThreadLocal<double[]> FOOT = ThreadLocal.withInitial(() -> new double[]{Double.NaN, 0, 0, 0, 0});

    private static double footOf(int qx, int qz, double c, double metres) {
        double[] f = FOOT.get();
        if (f[0] == qx && f[1] == qz && f[2] == c && f[3] == metres) return f[4];
        double foot = AltitudeBelts.at(c - BeltShift.at(QuartPos.toBlock(qx), QuartPos.toBlock(qz)),
                (int) SEA_LEVEL + FOOT_RISE, (int) SEA_LEVEL, metres);
        f[0] = qx;
        f[1] = qz;
        f[2] = c;
        f[3] = metres;
        f[4] = foot;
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
        return com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.temperature(QuartPos.toBlock(qx), QuartPos.toBlock(qz), t);
    }

    /** The summer temperature at the sea under a column, with its wavering, once worked out. */
    private double summerAtSea(int qx, int qz, Climate.Sampler sampler) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(qx, qz);
        Double c = seaLevel.get(key);
        if (c == null) {
            double t = siteClimate(qx, qz, Climate.unquantizeCoord(sampler.sample(qx, 0, qz).temperature()));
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
            double t = siteClimate(qx, qz, Climate.unquantizeCoord(sampler.sample(qx, 0, qz).temperature()));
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

    private static final int UNDERGROUND = 1, FROZEN = 2, MOUNTAIN = 4, BASALT_CLIFFS = 8, FOREIGN = 16, OWN = 32;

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
            // Another mod's: neither vanilla's nor the mod's own.
            if (!k.location().getNamespace().equals("minecraft")
                    && !k.location().getNamespace().equals(com.jeladastudios.ftsgeology.GeysersMod.MODID)) bits |= FOREIGN;
            // The mod's own (YELLOWSTONE_CLIMATE keeps them on the plateau).
            if (k.location().getNamespace().equals(com.jeladastudios.ftsgeology.GeysersMod.MODID)) bits |= OWN;
            return bits;
        }).orElse(0);
        kinds.put(biome, kind);
        return kind;
    }
}
