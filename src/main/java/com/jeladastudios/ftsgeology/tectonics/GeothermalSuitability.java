// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;

/**
 * Decides how likely a volcano, a geyser or a hot spring is at a given column, from the tectonic
 * setting. This is the single gate worldgen asks before placing any geothermal feature.
 *
 * <h2>The geology it encodes</h2>
 * Not every plate boundary is geothermally alive, and the three features have different
 * requirements:
 *
 * <ul>
 *   <li><b>Volcanoes need magma.</b> Magma is generated where a slab subducts (water lowers the
 *       melting point of the mantle wedge) and where plates rift apart (decompression melting), and
 *       over a mantle plume. Two colliding continents produce none - the Himalaya has no volcanoes
 *       at all - and neither does a strike-slip fault like the San Andreas or the North Anatolian.</li>
 *   <li><b>Geysers need magma AND water AND tight plumbing.</b> They are genuinely rare: roughly a
 *       thousand exist worldwide, in about five fields. So they are restricted to the magmatic
 *       settings, and are strongest over hotspots - Yellowstone alone holds around half of them.</li>
 *   <li><b>Hot springs only need water to circulate deep along faults.</b> That happens at every
 *       kind of boundary, magmatic or not: Tibet is covered in them despite the Himalaya having no
 *       volcanism, and there are hot springs all along the North Anatolian and San Andreas faults.
 *       So collision and transform zones get hot springs but never geysers - which is exactly the
 *       distinction that makes the model worth teaching from.</li>
 * </ul>
 */
public final class GeothermalSuitability {

    private GeothermalSuitability() {}

    /** 1 across the middle of a subduction zone, where the arc stands, falling to 0 at the trench and the far edge. */
    static double arcBand(double across) {
        return Mth.clamp(Math.min((across - 0.10) / 0.15, (0.90 - across) / 0.15), 0.0, 1.0);
    }

    /**
     * The fit over a box, a point every {@code step} blocks, by the relief world's arc kernel there (none; under 0.3;
     * 0.3 to 0.7; over 0.7), the points of no arc split by the tall world's fault zone (subduction there: the fore-arc)
     * and the passive coasts kept apart: for each, how many points, the mean volcano, geyser and spring fit, and the
     * share whose rock column is an arc's.
     */
    public static String survey(ServerLevel level, int cx, int cz, int half, int step) {
        String[] names = {"no arc, other", "no arc, fault zone subduction", "passive coast", "arc <0.3", "arc 0.3-0.7", "arc >0.7"};
        double[][] sum = new double[names.length][5];
        long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
        GeologyParams p = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
        boolean relief = com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        for (int x = cx - half; x <= cx + half; x += step) {
            for (int z = cz - half; z <= cz + half; z += step) {
                PlateSample plate = TectonicMap.sampleCached(level, x, z);
                double arc = relief ? com.jeladastudios.ftsgeology.worldgen.relief.Relief.arc(x, z) : 0.0;
                int bin = arc >= 0.7 ? 5 : arc >= 0.3 ? 4 : arc > 0 ? 3
                        : plate.faultType() == FaultType.DIVERGENT && passiveMargin(plate) ? 2
                        : plate.faultType() == FaultType.CONVERGENT_SUBDUCTION ? 1 : 0;
                Suitability f = at(level, x, z);
                var col = com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.column(seed, p, x, z);
                sum[bin][0]++;
                sum[bin][1] += f.volcano();
                sum[bin][2] += f.geyser();
                sum[bin][3] += f.hotSpring();
                if (col.setting() == com.jeladastudios.ftsgeology.worldgen.lithology.Lithology.Setting.ARC) sum[bin][4]++;
            }
        }
        StringBuilder sb = new StringBuilder("geothermal survey ").append(cx).append(',').append(cz).append(" half ").append(half)
                .append(" step ").append(step).append(relief ? (com.jeladastudios.ftsgeology.worldgen.relief.Relief.ownBelts()
                        ? " (relief, own belts)" : " (relief, fault zone)") : "");
        for (int i = 0; i < names.length; i++) {
            double n = sum[i][0];
            if (n == 0) continue;
            sb.append(String.format(java.util.Locale.ROOT, "; %s: %d points, volcano %.3f, geyser %.3f, springs %.3f, arc rock %.0f%%",
                    names[i], (long) n, sum[i][1] / n, sum[i][2] / n, sum[i][3] / n, 100.0 * sum[i][4] / n));
        }
        return sb.toString();
    }

    /**
     * The relief world's arc: its kernel is wider and fuller than the tall world's arc band, so the fit there is
     * scaled to give about as many small volcanoes, geysers and springs as the fault zone gave in front of it
     * (round 179, a box of twelve thousand blocks round relief 12345's nearest trench: the summed fit 1.13, 1.06 and 1.14
     * of what it was).
     */
    private static final double ARC_VOLCANO = 0.55, ARC_GEYSER = 0.63, ARC_SPRINGS = 0.70;

    /**
     * How much of a field's crowding the springs of a rift's crack take (THERMAL_FIELDS): they are sited by the crack's own
     * heat already, five times as many beside it as elsewhere.
     */
    private static final double CRACK_FIELD = 0.17;

    /** A spreading boundary between a continent and an ocean: a passive coast, in the relief world, not a rift. */
    static boolean passiveMargin(PlateSample plate) {
        return plate.plateKind().isOceanic() != plate.neighbourKind().isOceanic();
    }

    /**
     * Placement multipliers for one column, on top of the configured base chance. Volcano is 0..1;
     * geyser and hot spring may exceed 1 inside a hotspot basin. {@code reasonKey} is a translation
     * key explaining the verdict.
     */
    public record Suitability(double volcano, double geyser, double hotSpring, String reasonKey) {}

    /**
     * How hot the ground is from the boundary here: its stress over a spreading rift or a subduction arc, where magma
     * comes up, and 0 anywhere else. Stress already folds in the distance to the fault, so the heat fades out as the
     * boundary does rather than ending at a radius.
     */
    public static double boundaryHeat(ServerLevel level, int x, int z) {
        PlateSample plate = TectonicMap.sampleCached(level, x, z);
        // The relief world's arc stands far back from the trench, outside the tall world's fault zone; and a continent
        // pulled off an ocean has no rift to give heat. Only a rift or a ridge keeps its own.
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.ownBelts()
                && (plate.faultType() != FaultType.DIVERGENT || passiveMargin(plate))) {
            return com.jeladastudios.ftsgeology.worldgen.relief.Relief.arc(x, z);
        }
        return switch (plate.faultType()) {
            case DIVERGENT -> {
                // A continental rift in the relief world (RIFT_ECHELON): the heat sits on the fissure's line, in fields
                // along it, not over the whole graben the stress covers. The spreading ridges at sea keep the stress.
                double axis = com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.axisHeat(x, z);
                yield axis >= 0 ? axis : plate.stress();
            }
            case CONVERGENT_SUBDUCTION -> plate.stress();
            default -> 0.0;
        };
    }

    /**
     * The reason to show for a column's fit. The fit goes by the plate sample, which in a rift's graben can be another
     * boundary's or an arc's; the instruments name the rift there, as the compass does. A plume's reason stands. Click
     * by click, as {@link GroundReading} is.
     */
    public static String reason(ServerLevel level, int x, int z, Suitability fit) {
        HotspotMap.Hotspot hot = HotspotMap.sample(level, x, z);
        if (hot.strength() > 0.0 || hot.onTrail()) return fit.reasonKey();
        return GroundReading.at(level, x, z).setting() == GroundReading.Setting.RIFT
                ? "command.fts_geology.suitability.reason.rift" : fit.reasonKey();
    }

    public static Suitability at(ServerLevel level, int x, int z) {
        PlateSample plate = TectonicMap.sampleCached(level, x, z);
        HotspotMap.Hotspot hot = HotspotMap.sample(level, x, z);

        // --- Boundary contribution ------------------------------------------
        // Stress already folds in distance to the fault and how hard the plates work, so it makes
        // activity fade out naturally as you walk away from the line.
        double s = plate.stress();
        double volcano = 0, geyser = 0, hotSpring = 0;
        String reasonKey;

        switch (plate.faultType()) {
            case CONVERGENT_SUBDUCTION -> {
                // The classic volcanic arc: Andes, Cascades, Japan, Kamchatka. It stands on the plate that rides
                // over, a set way back from the trench where the slab is deep enough to melt; the plate going
                // under has no melt beneath it, only the warm springs of the fore-arc.
                if (plate.downGoing()) {
                    hotSpring = 0.30 * s;
                } else {
                    volcano = 1.00 * s * arcBand(plate.across(GeologyParams.current().faultWidth()));
                    geyser = 0.90 * s;
                    hotSpring = 1.00 * s;
                }
                reasonKey = "command.fts_geology.suitability.reason.subduction";
            }
            case DIVERGENT -> {
                // Rift / spreading ridge: Iceland, East African Rift.
                volcano = 0.75 * s;
                geyser = 1.00 * s;
                hotSpring = 1.00 * s;
                reasonKey = "command.fts_geology.suitability.reason.rift";
            }
            case CONVERGENT_COLLISION -> {
                // Himalaya: enormous mountains and abundant hot springs, but no magma at all.
                volcano = 0.0;
                geyser = 0.0;
                hotSpring = 0.65 * s;
                reasonKey = "command.fts_geology.suitability.reason.collision";
            }
            case TRANSFORM -> {
                // San Andreas, North Anatolian: faults conduct water, but generate no melt.
                volcano = 0.0;
                geyser = 0.0;
                hotSpring = 0.55 * s;
                reasonKey = "command.fts_geology.suitability.reason.transform";
            }
            case INTERIOR -> {
                // Deep sedimentary basins still host warm springs (Bath, Hungary), just barely.
                hotSpring = 0.05;
                reasonKey = "command.fts_geology.suitability.reason.interior";
            }
            default -> reasonKey = "command.fts_geology.suitability.reason.unknown";
        }

        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.ownBelts()) {
            // The relief world (RELIEF_ARCS): the magma under an arc is where this world raises the arc, its own
            // kernel two and a half thousand blocks back from the trench, past the tall world's fault zone; in front
            // of it the fore-arc is cold but for the warm springs the fault zone gives. A continent pulled off an
            // ocean stands as a coast, with no rift on it.
            double arc = com.jeladastudios.ftsgeology.worldgen.relief.Relief.arc(x, z);
            if (plate.faultType() == FaultType.CONVERGENT_SUBDUCTION) {
                volcano = ARC_VOLCANO * arc;
                geyser = ARC_GEYSER * arc;
                hotSpring = Math.max(ARC_SPRINGS * arc, 0.30 * s);
            } else if (arc > 0.0) {
                volcano = Math.max(volcano, ARC_VOLCANO * arc);
                geyser = Math.max(geyser, ARC_GEYSER * arc);
                hotSpring = Math.max(hotSpring, ARC_SPRINGS * arc);
                if (arc >= 0.3) reasonKey = "command.fts_geology.suitability.reason.subduction";
            }
            if (plate.faultType() == FaultType.DIVERGENT && passiveMargin(plate)) {
                volcano = ARC_VOLCANO * arc;
                geyser = ARC_GEYSER * arc;
                hotSpring = Math.max(0.05, ARC_SPRINGS * arc);
                reasonKey = arc >= 0.3 ? "command.fts_geology.suitability.reason.subduction"
                        : "command.fts_geology.suitability.reason.interior";
            }
        }

        // The geothermal fields (THERMAL_FIELDS): what the heat brings up is crowded into them over an arc, a ridge or a
        // rift as it is in a plume's basins, and stays thin in the country between.
        if (com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.on(x, z)) {
            double field = com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.depth(x, z);
            double crack = Math.max(0.0, com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.fieldHeat(x, z));
            double more = GeyserConfig.HOTSPOT_FEATURE_BOOST.get() - 1.0;
            geyser *= 1.0 + more * Math.max(field, crack);
            hotSpring *= 1.0 + more * Math.max(field, CRACK_FIELD * crack);
        }

        // --- Hotspot contribution -------------------------------------------
        // A plume works independently of any boundary, so it competes rather than adds: whichever
        // setting is more active wins. This is what puts a Yellowstone in the middle of a plate.
        if (hot.strength() > 0.0) {
            double h = hot.strength();
            // Inside the dome geysers cluster into basins, with quiet country between them.
            double basin = HotspotMap.basinStrength(level, x, z);
            double boost = 1.0 + (GeyserConfig.HOTSPOT_FEATURE_BOOST.get() - 1.0) * basin;
            // A collapsed caldera biome keeps its heat but gets no new cone, like Yellowstone.
            if (ThermalBiomes.allowsVolcano(level, x, z)) volcano = Math.max(volcano, 1.00 * h);
            geyser = Math.max(geyser, h * boost);   // the richest geyser fields on Earth
            hotSpring = Math.max(hotSpring, h * boost);
            reasonKey = basin > 0.15
                    ? "command.fts_geology.suitability.reason.hotspot_basin"
                    : "command.fts_geology.suitability.reason.hotspot";
        } else if (hot.onTrail()) {
            // The extinct chain the plate carried off the plume: old cones, no live heat.
            double remaining = 1.0 - hot.trailAge();
            volcano = Math.max(volcano, 0.35 * remaining);
            hotSpring = Math.max(hotSpring, 0.30 * remaining);
            reasonKey = "command.fts_geology.suitability.reason.hotspot_trail";
        }

        // Geyser and hot spring may exceed 1 inside a basin; capping them would throw the basin away.
        double ceiling = Math.max(1.0, GeyserConfig.HOTSPOT_FEATURE_BOOST.get());
        return new Suitability(
                Mth.clamp(volcano, 0.0, 1.0),
                Mth.clamp(geyser, 0.0, ceiling),
                Mth.clamp(hotSpring, 0.0, ceiling),
                reasonKey);
    }
}
