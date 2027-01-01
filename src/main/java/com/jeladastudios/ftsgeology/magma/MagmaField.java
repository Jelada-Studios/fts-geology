// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.magma;

import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** A read-only model of the reservoirs beneath the existing plume and volcano maps. */
public final class MagmaField {
    private MagmaField() {}

    // D1 starting values. Yellowstone geometry follows USGS SIR 2017-5022-P:
    // https://pubs.usgs.gov/sir/2017/5022/p/sir20175022_p.pdf
    private static final double UPPER_TOP = 5_000, UPPER_BOTTOM = 16_000;
    private static final double LOWER_TOP = 20_000, LOWER_BOTTOM = 50_000;
    // D1 melt ranges and Yellowstone's rhyolitic temperature. The lower range brackets the
    // roughly 2% estimate in USGS SIR 2017-5022-Q: https://pubs.usgs.gov/sir/2017/5022/q/sir20175022q_.pdf
    // Temperature: https://www.usgs.gov/observatories/yvo/news/how-take-volcanos-temperature
    private static final double UPPER_MELT_MIN = 0.05, UPPER_MELT_MAX = 0.15;
    private static final double LOWER_MELT_MIN = 0.01, LOWER_MELT_MAX = 0.03;
    private static final double UPPER_COOL = 740, UPPER_HOT = 800, LOWER_COOL = 1_000, LOWER_HOT = 1_150;
    // A weak plume's roofs sit deeper. Horizontal size follows HotspotMap.basinStrength's
    // 20-45% of basin spacing; the deeper basaltic body is modelled twice as wide.
    private static final double UPPER_WEAK_TOP = 8_000, LOWER_WEAK_TOP = 24_000;
    private static final double BASIN_RADIUS_MIN = 0.20, BASIN_RADIUS_MAX = 0.45, LOWER_RADIUS_FACTOR = 2.0;
    private static final long PLUME_STRENGTH_SALT = 0x4D41474D41L;

    // D1 volcano ranges, with site magnitudes from SiteCheck and type temperatures based on
    // https://www.usgs.gov/media/audio/how-hot-are-volcanoes
    private static final double VOLCANO_TOP_SHALLOW = 2_000, VOLCANO_TOP_DEEP = 8_000;
    private static final double VOLCANO_MELT_MIN = 0.10, VOLCANO_MELT_MAX = 0.40;
    private static final double CALDERA_C = 850, STRATOVOLCANO_C = 975, FISSURE_C = 1_150, SHIELD_C = 1_200;
    private static final int MAGNITUDE_MIN = 22, MAGNITUDE_MAX = 28;
    // Model choices, not measurements: activity and youth refine the magnitude trend; an edifice's
    // reach bounds the chamber footprint. Shape and thickness determine volume, rather than a second size roll.
    private static final double SIZE_WEIGHT = 0.55, YOUTH_WEIGHT = 0.20, ACTIVITY_WEIGHT = 0.15, TYPE_WEIGHT = 0.10;
    private static final double DORMANT_ACTIVITY = 0.5;
    private static final double CHAMBER_RADIUS_MIN = 0.25, CHAMBER_RADIUS_MAX = 0.75;
    private static final double CHAMBER_THICKNESS_MIN = 1_000, CHAMBER_THICKNESS_MAX = 5_000;
    private static final double PLUME_PRESSURE_MAX = 3.0, VOLCANO_PRESSURE_MAX = 8.0;
    private static final double METRES_PER_KM = 1_000;
    // Bounded by reservoir count. Cache geometry only, since a cold volcano cell can still be pending.
    private static final int CACHE_LIMIT = 4_096;

    private record PlumeKey(long seed, GeologyParams params, int x, int z, double metresPerBlock) {}
    private record VolcanoKey(VolcanoField.Site site, double metresPerBlock) {}
    private static final ConcurrentHashMap<PlumeKey, List<MagmaBody>> PLUMES = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<VolcanoKey, MagmaBody> VOLCANOES = new ConcurrentHashMap<>();

    public static void clearCache() {
        PLUMES.clear();
        VOLCANOES.clear();
    }

    /** The reservoirs whose centres are within the given horizontal radius, nearest first. */
    public static List<MagmaBody> bodiesNear(ServerLevel level, int x, int z, int radiusBlocks) {
        if (radiusBlocks < 0) throw new IllegalArgumentException("Negative magma search radius");
        return collect(level, x, z, radiusBlocks, false);
    }

    /** The strongest reservoir whose horizontal footprint covers this column. */
    public static Optional<MagmaBody> under(ServerLevel level, int x, int z) {
        double scale = DepthScale.metresPerBlockHorizontal();
        return strongest(collect(level, x, z, 0, true), x, z, scale);
    }

    private static List<MagmaBody> collect(ServerLevel level, int x, int z, int radius, boolean covering) {
        if (!ServerLevel.OVERWORLD.equals(level.dimension())) return List.of();
        GeologyParams params = GeologyParams.current();
        double scale = DepthScale.metresPerBlockHorizontal();
        int plumeSearch = covering ? (int) Math.ceil(params.hotspotBasinScale()
                * BASIN_RADIUS_MAX * LOWER_RADIUS_FACTOR) : radius;
        List<MagmaBody> out = new ArrayList<>();
        for (int[] centre : HotspotMap.plumeCentres(level, bound(x, -plumeSearch), bound(z, -plumeSearch),
                bound(x, (long) plumeSearch + 1), bound(z, (long) plumeSearch + 1))) {
            if (!covering && Math.hypot((double) centre[0] - x, (double) centre[1] - z) > radius) continue;
            var key = new PlumeKey(level.getSeed(), params, centre[0], centre[1], scale);
            out.addAll(cached(PLUMES, key, () -> plumeBodies(key.seed(), key.params(), key.x(), key.z(), scale)));
        }
        // Chamber radii are at most the edifice reach, so the site map's own intersection test
        // includes every chamber that can cover the point, without widening the volcano search.
        for (VolcanoField.Site site : VolcanoField.sitesInBox(level, bound(x, -radius), bound(z, -radius),
                bound(x, radius), bound(z, radius))) {
            if (!covering && Math.hypot((double) site.x() - x, (double) site.z() - z) > radius) continue;
            var key = new VolcanoKey(site, scale);
            out.add(cached(VOLCANOES, key, () -> volcanoBody(site, scale)));
        }
        ReliefYellowstone.Site yellowstone = ReliefYellowstone.site();
        List<MagmaBody> reservoirs = yellowstoneBodies(yellowstone, scale, false);
        if (!reservoirs.isEmpty() && (covering ? reservoirs.get(0).footprintDistance(x, z, scale) <= 1.0
                : distanceBlocks(reservoirs.get(0), x, z) <= radius)) {
            boolean depleted = MagmaAftermath.finishedAt(level, yellowstone.x(), yellowstone.z());
            out.addAll(depleted ? yellowstoneBodies(yellowstone, scale, true) : reservoirs);
        }
        if (!covering) out.sort(Comparator.comparingDouble((MagmaBody body) -> distanceBlocks(body, x, z))
                .thenComparingInt(MagmaBody::centreX).thenComparingInt(MagmaBody::centreZ)
                .thenComparingDouble(MagmaBody::topM).thenComparing(MagmaBody::kind));
        return List.copyOf(out);
    }

    private static int bound(int coordinate, long offset) {
        // Stay inside the game's hard coordinate limit, even for an addon passing a large radius.
        return (int) Math.max(-30_000_000L, Math.min(30_000_000L, (long) coordinate + offset));
    }

    private static <K, V> V cached(ConcurrentHashMap<K, V> cache, K key, Supplier<V> calculate) {
        V existing = cache.get(key);
        if (existing != null) return existing;
        // Work outside the map. Never hold a cache computation open while asking a geology map.
        V value = calculate.get();
        if (cache.size() >= CACHE_LIMIT) cache.clear();
        V previous = cache.putIfAbsent(key, value);
        return previous == null ? value : previous;
    }

    /** Builds the two reservoirs of a known plume centre from the seed and model parameters alone. */
    static List<MagmaBody> plumeBodies(long seed, GeologyParams params, int x, int z, double scale) {
        double dome = HotspotMap.plumeStrength(seed, x, z, params);
        // A rounded plume centre is almost always at full dome strength. Give each plume a
        // seeded strength of its own, so bodies vary without changing as the observer moves.
        double strength = dome * SeedHash.rand01(SeedHash.hash(seed, x, z, PLUME_STRENGTH_SALT));
        return plumeBodies(x, z, params.hotspotBasinScale() * scale, strength);
    }

    static List<MagmaBody> plumeBodies(int x, int z, double basinSpacingM, double strength) {
        double radius = basinSpacingM * mix(BASIN_RADIUS_MIN, BASIN_RADIUS_MAX, strength);
        return List.of(
                body(MagmaBody.Kind.PLUME, x, z, mix(UPPER_WEAK_TOP, UPPER_TOP, strength), UPPER_BOTTOM,
                        radius, mix(UPPER_MELT_MIN, UPPER_MELT_MAX, strength),
                        mix(UPPER_COOL, UPPER_HOT, strength), strength * PLUME_PRESSURE_MAX),
                body(MagmaBody.Kind.PLUME, x, z, mix(LOWER_WEAK_TOP, LOWER_TOP, strength), LOWER_BOTTOM,
                        radius * LOWER_RADIUS_FACTOR, mix(LOWER_MELT_MIN, LOWER_MELT_MAX, strength),
                        mix(LOWER_COOL, LOWER_HOT, strength), strength * PLUME_PRESSURE_MAX));
    }

    /**
     * Yellowstone's two reservoirs share the caldera's unperturbed ellipse and rotation. Half axes
     * come from ReliefYellowstone, not the smaller collapse ring returned by yellowstoneRing.
     * Depths and ranges use the plume constants above; their midpoints are fixed model values.
     * Halving only the upper melt after an eruption is a model rule, not a new field measurement.
     */
    static List<MagmaBody> yellowstoneBodies(ReliefYellowstone.Site site, double scale, boolean depleted) {
        if (site == null) return List.of();
        double major = ReliefYellowstone.HALF_LONG * scale, minor = ReliefYellowstone.HALF_ACROSS * scale;
        List<MagmaBody> bodies = new ArrayList<>(2);
        for (int i = 0; i < 2; i++) {
            boolean upper = i == 0;
            double top = upper ? UPPER_TOP : LOWER_TOP, bottom = upper ? UPPER_BOTTOM : LOWER_BOTTOM;
            double melt = upper ? mix(UPPER_MELT_MIN, UPPER_MELT_MAX, 0.5) : mix(LOWER_MELT_MIN, LOWER_MELT_MAX, 0.5);
            if (upper && depleted) melt *= 0.5;
            double temperature = upper ? mix(UPPER_COOL, UPPER_HOT, 0.5) : mix(LOWER_COOL, LOWER_HOT, 0.5);
            double volume = 2.0 * Math.PI / 3.0 * (major / METRES_PER_KM) * (minor / METRES_PER_KM)
                    * (bottom - top) / METRES_PER_KM;
            bodies.add(new MagmaBody(MagmaBody.Kind.YELLOWSTONE, site.x(), site.z(), top, bottom, major,
                    melt, temperature, volume, PLUME_PRESSURE_MAX * 0.5, minor, site.turn()));
        }
        return List.copyOf(bodies);
    }

    static MagmaBody volcanoBody(VolcanoField.Site site, double scale) {
        double size = Math.max(0, Math.min(1, (site.magnitude() - MAGNITUDE_MIN)
                / (double) (MAGNITUDE_MAX - MAGNITUDE_MIN)));
        double youth = 1.0 - Math.max(0, Math.min(1, site.age()));
        double activity = switch (site.activity()) {
            case ACTIVE -> 1.0;
            case DORMANT -> DORMANT_ACTIVITY;
            case EXTINCT -> 0.0;
        };
        double temperature = switch (site.type()) {
            case CALDERA -> CALDERA_C;
            case STRATOVOLCANO -> STRATOVOLCANO_C;
            case FISSURE -> FISSURE_C;
            case SHIELD -> SHIELD_C;
        };
        double type = (temperature - CALDERA_C) / (SHIELD_C - CALDERA_C);
        double strength = SIZE_WEIGHT * size + YOUTH_WEIGHT * youth + ACTIVITY_WEIGHT * activity + TYPE_WEIGHT * type;
        double top = mix(VOLCANO_TOP_DEEP, VOLCANO_TOP_SHALLOW, strength);
        double radius = site.edificeReach() * scale * mix(CHAMBER_RADIUS_MIN, CHAMBER_RADIUS_MAX, size);
        return body(MagmaBody.Kind.VOLCANO, site.x(), site.z(), top,
                top + mix(CHAMBER_THICKNESS_MIN, CHAMBER_THICKNESS_MAX, size), radius,
                mix(VOLCANO_MELT_MIN, VOLCANO_MELT_MAX, strength), temperature,
                strength * VOLCANO_PRESSURE_MAX);
    }

    static Optional<MagmaBody> strongest(List<MagmaBody> bodies, int x, int z, double scale) {
        MagmaBody best = null;
        double strongest = -1;
        for (MagmaBody body : bodies) {
            double distance = body.footprintDistance(x, z, scale);
            if (distance > 1.0) continue;
            // The melt share has less influence towards the edge. On a tie take the shallower reservoir.
            double strength = body.meltFraction() * (1 - distance);
            if (strength > strongest || strength == strongest && best != null && body.topM() < best.topM()) {
                best = body;
                strongest = strength;
            }
        }
        return Optional.ofNullable(best);
    }

    /** Depth from a caller's ground Y in the instrument scale, including numerical depths below bedrock. */
    public static double depthMetres(int surfaceY, int y) {
        return depthMetres(surfaceY, y, DepthScale.readingMetresPerBlock());
    }

    static double depthMetres(int surfaceY, int y, double metresPerBlock) {
        return ((double) surfaceY - y) * metresPerBlock;
    }

    private static double distanceBlocks(MagmaBody body, int x, int z) {
        return Math.hypot((double) body.centreX() - x, (double) body.centreZ() - z);
    }

    private static MagmaBody body(MagmaBody.Kind kind, int x, int z, double top, double bottom, double radius,
                                  double melt, double temperature, double overpressure) {
        // Oblate ellipsoid with the stated radius and full vertical thickness.
        double radiusKm = radius / METRES_PER_KM;
        double volume = 2.0 * Math.PI / 3.0 * radiusKm * radiusKm * (bottom - top) / METRES_PER_KM;
        return new MagmaBody(kind, x, z, top, bottom, radius, melt, temperature, volume, overpressure);
    }

    private static double mix(double low, double high, double fraction) {
        return low + (high - low) * fraction;
    }
}
