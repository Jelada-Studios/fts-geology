// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;

/**
 * The relief world type (round 167): the ground worked out as a map -- the plates' large form, the kind of country,
 * real ground's texture -- and every chunk filled from it, instead of the noise generator's three-dimensional density.
 * Tried as its own world type while it is being built; the other two are untouched.
 *
 * <p>It is as tall as the tall world and as fine across (ten metres a block), but the plates and the belts they
 * raise are laid out {@value #WIDEN} times wider: the country between one belt and the next is what made the old
 * world feel crowded.</p>
 */
public final class Relief {

    private Relief() {}

    public static final ResourceKey<NoiseGeneratorSettings> SETTINGS =
            ResourceKey.create(Registries.NOISE_SETTINGS, new ResourceLocation(GeysersMod.MODID, "geology_relief"));

    /** How many times wider than the tall world the plates and plumes are laid. */
    public static final double WIDEN = 3.0;
    /** How many times wider the fault zones are: wide belts carry wider zones of deformed rock, though less so. */
    public static final double WIDEN_FAULTS = 2.0;

    private static volatile boolean active;
    private static volatile long seed;
    private static volatile GeologyParams params;
    private static volatile net.minecraft.world.level.biome.Climate.Sampler climate;
    /** How dry each 64-block square is, once worked out. */
    private static final com.jeladastudios.ftsgeology.util.ColumnCache<Double> ARID =
            new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);
    /** The same as the biomes see it, at the world's own biome size and temperature (ReliefClimate), once worked out. */
    private static final com.jeladastudios.ftsgeology.util.ColumnCache<Double> ARID_SHOWN =
            new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);
    /** Under this dryness a hollow fills and spills; over it, it holds its water under its brim. */
    static final double ARID_FROM = 0.3;

    /** Whether the world running is the relief world. */
    public static boolean active() {
        return active;
    }

    /**
     * Whether the geothermal ground, the rocks and the arc's copper go by this world's own arcs and rifts ({@link #arc},
     * {@link #graben}): the relief world made since RELIEF_ARCS. Before it they went by the tall world's fault zone.
     */
    public static boolean ownBelts() {
        return active && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RELIEF_ARCS);
    }

    public static long seed() {
        return seed;
    }

    public static GeologyParams params() {
        GeologyParams p = params;
        return p != null ? p : GeologyParams.current();
    }

    /** As a server opens, before any level is made: the tall world's numbers, widened. */
    public static void open(long seed, GeologyParams widened) {
        Relief.seed = seed;
        Relief.params = widened;
        LargeForm.clear();
        ReliefGround.clear();
        ReliefBasins.clear();
        Lowland.clear();
        ReliefLandmarks.clear();
        com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.clear();
        ReliefYellowstone.clear();
        VolcanicNecks.clear();
        ReliefMassifs.clear();
        ReliefValleys.clear();
        Dunes.close();
        WindRain.clear();
        ARID.clear();
        ARID_SHOWN.clear();
        active = true;
    }

    public static void close() {
        active = false;
        params = null;
        climate = null;
        Dunes.close();
        ARID.clear();
        ARID_SHOWN.clear();
        LargeForm.clear();
        ReliefGround.clear();
        ReliefBasins.clear();
        Lowland.clear();
        ReliefValleys.clear();
        WindRain.clear();
        ReliefLandmarks.clear();
        com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.clear();
        ReliefYellowstone.clear();
        VolcanicNecks.clear();
        ReliefMassifs.clear();
    }

    /** Whether the climate has been handed over yet: before it, {@link #aridity} reads 0 everywhere. */
    public static boolean climateKnown() {
        return climate != null;
    }

    /** The climate the biomes are read from, handed over as the server opens, for the ground to ask how dry it is. */
    public static void climate(net.minecraft.world.level.biome.Climate.Sampler sampler) {
        climate = sampler;
        ARID.clear();
        ARID_SHOWN.clear();
    }

    /**
     * How dry the country round a place is, 0 to 1: 1 where the biomes are desert and badlands, about a half where they
     * are savanna, 0 where it is wet enough for its hollows to fill and spill. Read off the same climate the biomes are,
     * at the middle of the 64-block square the place lies in, so it is the same whoever asks first.
     *
     * <p>The noise's own, at today's biome size and temperature, whatever the world's are (ReliefClimate): the lakes,
     * the playas and the plains the rivers filled are the ground, and a world's climate settings change its biomes, never
     * its ground. The salt on a playa is drawn by {@link #aridityShown}, the dryness the biomes round it have.</p>
     */
    public static double aridity(int x, int z) {
        return aridity(x, z, true);
    }

    /**
     * How dry the country round a place is as its biomes see it: {@link #aridity} at the world's own biome size and
     * temperature (ReliefClimate), and in the climate of its own (OWN_CLIMATE). The same in an older world with today's.
     */
    public static double aridityShown(int x, int z) {
        return aridity(x, z, ClimatePatches.today(ReliefClimate.size(), ReliefClimate.offset()) && !ClimateDensity.zones());
    }

    /**
     * {@link #aridity} read between the middles of the four squares nearest a place, so what is laid by a level of it does
     * not end in the squares' own steps.
     */
    static double aridityNear(double x, double z) {
        double fx = x / 64.0 - 0.5, fz = z / 64.0 - 0.5;
        int i = (int) Math.floor(fx), j = (int) Math.floor(fz);
        double u = fx - i, v = fz - j;
        return ReliefGround.lerp(v, ReliefGround.lerp(u, aridity(i << 6, j << 6), aridity(i + 1 << 6, j << 6)),
                ReliefGround.lerp(u, aridity(i << 6, j + 1 << 6), aridity(i + 1 << 6, j + 1 << 6)));
    }

    private static double aridity(int x, int z, boolean own) {
        net.minecraft.world.level.biome.Climate.Sampler s = climate;
        if (s == null) return 0.0;
        int cx = x >> 6, cz = z >> 6;
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(cx, cz);
        com.jeladastudios.ftsgeology.util.ColumnCache<Double> cache = own ? ARID : ARID_SHOWN;
        Double known = cache.get(key);
        if (known != null) return known;
        // Only the temperature and the humidity, which are noise and nothing else: the whole climate asks for the
        // continentalness and erosion, which are this world's own ground, and asked while that ground was being worked
        // out it waited on itself.
        int bx = (cx << 6) + 32, bz = (cz << 6) + 32;
        var at = new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(bx, 0, bz);
        net.minecraft.world.level.levelgen.DensityFunction tf = s.temperature(), hf = s.humidity();
        if (own) {
            tf = ClimateDensity.own(tf);
            hf = ClimateDensity.own(hf);
        }
        double a = own ? ClimateZones.dryness(tf.compute(at), hf.compute(at)) : ClimateDensity.drynessAt(tf, hf, at);
        cache.put(key, a);
        return a;
    }

    /**
     * The level the lake of a closed basin's hollow stands at, in blocks, for the grounds the rivers are traced on
     * ({@code DrainageLattice.Ground.heldUnder}): a shallow sheet on the hollow's floor, shallower the drier the
     * country, as a salt lake is. NaN outside a closed basin (ReliefBasins decides which are, by their water balance),
     * or where the hollow is too shallow to hold one under its brim.
     */
    public static double playa(int x, int z, double floor, double spill) {
        if (!active || !ReliefBasins.closedAt(x, z)) return Double.NaN;
        // Every hollow in it keeps its water under its brim, a shallow one only short of it: let to spill, the valleys
        // cut their way out through the basin's low rim, and its rivers ran on through to the sea.
        // Never so shallow that the lake is not drawn (a block, RiverPieces): a river would end in nothing.
        double room = spill - floor;
        if (room < 1.25) return Double.NaN;
        double depth = 1.5 + 1.5 * (1.0 - aridity(x, z));
        return floor + Math.min(depth, 0.8 * room);
    }

    /**
     * The level of the lake that stands over a column in a hollow kept open (a graben's floor, a hollow dammed by an
     * arc's or a plume's lavas), in blocks, or NaN: from the broad shape alone, before any river or volcano is known.
     */
    public static double hollowLake(int x, int z) {
        return active ? ReliefBasins.lakeAt(x, z) : Double.NaN;
    }

    /** How far over a closed basin's playa level its floor still counts as the playa, in blocks. */
    public static final double PLAYA_ABOVE = 1.5;

    /**
     * Whether a column with its ground this high lies on a closed basin's playa: the silt and salt the lake laid there,
     * metres deep, over whatever rock is under it. False outside the relief world.
     */
    public static boolean onPlaya(int x, int z, double ground) {
        if (!active) return false;
        double[] p = ReliefBasins.playa(x, z);
        return p != null && inPlaya(x, z, p[1]) && ground <= p[0] + PLAYA_ABOVE;
    }

    /** How dry the country has to be for a playa to crust over with salt. */
    private static final double SALT_DRY = 0.5;

    /**
     * Whether a playa's share of a column counts it in: the edge wanders round the lattice's cells, at two scales, so it
     * is a shore and not the line between two of the cells.
     */
    private static boolean inPlaya(int x, int z, double share) {
        double edge = 0.5 - 0.3 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x + 7177, z - 3301, 48.0)
                - 0.12 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x - 911, z + 4049, 11.0);
        return share > edge;
    }

    /**
     * Whether a column's ground is a playa's salt crust (Tuz Golu, the Great Basin's playas): on a closed basin's floor
     * in dry enough country, no higher over the level it was filled to than the crust reaches. Up the floor the crust
     * thins out into the sand and silt in patches, and at the playa's edge the same.
     */
    public static boolean salty(int x, int z, double ground) {
        if (!active) return false;
        double[] p = ReliefBasins.playa(x, z);
        if (p == null || !inPlaya(x, z, p[1]) || aridityShown(x, z) < SALT_DRY) return false;
        double reach = PLAYA_ABOVE * (1.0 + 0.45 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(x + 133, z + 977, 9.0));
        return ground - p[0] <= reach;
    }

    /**
     * How much a column lies in a rift's graben, 0 to 1, as this world lays its rifts out (only between two continents):
     * for finding one. The tall world's own field is three times narrower and elsewhere.
     */
    public static double graben(int x, int z) {
        return LargeForm.grabenAt(seed, params(), x, z);
    }

    /** The nearest continental rift's reading at a column, or null where none is near. */
    public static com.jeladastudios.ftsgeology.tectonics.PlateSample rift(int x, int z) {
        return LargeForm.riftAt(seed, params(), x, z);
    }

    /** How much a column lies in a subduction zone's volcanic arc, 0 to 1, as this world lays its arcs out. */
    public static double arc(int x, int z) {
        return LargeForm.arcAt(seed, params(), x, z);
    }

    /** Where that band begins and ends, blocks behind the trench's line. */
    public static double arcFrom() {
        return LargeForm.ARC_AT - LargeForm.ARC_HALF;
    }

    public static double arcTo() {
        return LargeForm.ARC_AT + LargeForm.ARC_HALF;
    }

    /** How much a column lies in a young collision belt, 0 to 1, and in a worn old one, as this world lays its belts out. */
    public static double belt(int x, int z) {
        return LargeForm.beltAt(seed, params(), x, z);
    }

    public static double wornBelt(int x, int z) {
        return LargeForm.wornAt(seed, params(), x, z);
    }

    /** The tall world's numbers with the plates, plumes and fault zones widened as this world lays them. */
    public static GeologyParams widen(GeologyParams p) {
        return new GeologyParams(p.plateScale() * WIDEN, p.plateJitter(), p.faultWidth() * WIDEN_FAULTS, p.oceanShare(),
                p.hotspots(), p.hotspotScale() * WIDEN, p.hotspotDensity(), p.hotspotRadius() * WIDEN_FAULTS,
                p.hotspotBasinScale(), p.beltFactor(), p.uplift(), p.demScale(), p.horizontal(), thicker(p.layers()));
    }

    /**
     * The rock's beds thicker and their contacts wandering further in this world: its slopes are real ground's, stepped
     * a block at a time, and every bed's contact crossed every step of a slope, a dashed line of red beds and shale up
     * each mountainside. Half as many contacts, each frayed over a few blocks, read as beds in a face.
     */
    private static GeologyParams.Layers thicker(GeologyParams.Layers l) {
        return new GeologyParams.Layers(l.thickness() * BEDS_THICKER, l.tilt(), l.plutons(), l.dikes(), l.wander() * CONTACTS_WANDER);
    }

    private static final double BEDS_THICKER = 1.8, CONTACTS_WANDER = 2.0;
}
