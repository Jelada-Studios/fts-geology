package com.jeladastudios.ftsgeology.worldgen.terrain;

import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Climate;

/**
 * The climate of a column as the look of its ground reads it: the climate's own temperature and humidity (the values
 * vanilla picks its biomes by, -1 to 1), the mean yearly temperature at the sea and at a height, and the tree line, all
 * as {@link AltitudeBelts} works them out for the mountains' belts.
 */
public final class ColumnClimate {

    private ColumnClimate() {}

    /** A column's climate: temperature and humidity, -1 to 1. */
    public record At(double temperature, double humidity) {

        /** The mean yearly temperature at the sea, degrees Celsius. */
        public double yearAtSea() {
            return AltitudeBelts.seaLevel(temperature);
        }

        /** The mean yearly temperature at height {@code y}, cooled with height at the real rate. */
        public double yearAt(int y, int sea) {
            return AltitudeBelts.at(yearAtSea(), y, sea, metres());
        }

        /** The height of the tree line over a column, with the line's own wavering there. */
        public int treeLine(int x, int z, int sea) {
            return AltitudeBelts.treeLine(AltitudeBelts.summer(yearAtSea()) + AltitudeBelts.waver(x, z), sea, metres());
        }

        /** The height of the snow line over a column. */
        public int snowLine(int x, int z, int sea) {
            return AltitudeBelts.snowLine(AltitudeBelts.summer(yearAtSea()) + AltitudeBelts.waver(x, z), sea, metres());
        }

        /** Half the year's swing of the temperature at the sea, degrees: how far the summer stands over the year's mean. */
        public double swing() {
            return AltitudeBelts.summer(yearAtSea()) - yearAtSea();
        }

        /**
         * The height of the snow line over a column at a sea-level temperature of {@code seaC}, with the line's own
         * wavering there: the summer's line at {@link AltitudeBelts#summer}, the winter's at the year's mean less the
         * swing, the line of any day between (SeasonalSnow).
         */
        public int snowLineAt(double seaC, int x, int z, int sea) {
            return AltitudeBelts.snowLine(seaC + AltitudeBelts.waver(x, z), sea, metres());
        }

        /** Between this and another, {@code t} of the way. */
        public At lerp(double t, At o) {
            return new At(Mth.lerp(t, temperature, o.temperature), Mth.lerp(t, humidity, o.humidity));
        }
    }

    /** The climate the world's generator gives a column. */
    public static At at(ServerLevel level, int x, int z) {
        return at(level.getChunkSource().randomState().sampler(), x, z, overworld(level));
    }

    /**
     * The climate a sampler gives a column: the overworld's, so over Yellowstone's swell the swell's own climate
     * (YELLOWSTONE_CLIMATE, {@link #onSite}).
     */
    public static At at(Climate.Sampler sampler, int x, int z) {
        return at(sampler, x, z, true);
    }

    private static At at(Climate.Sampler sampler, int x, int z, boolean overworld) {
        Climate.TargetPoint p = sampler.sample(QuartPos.fromBlock(x), 0, QuartPos.fromBlock(z));
        At a = new At(Climate.unquantizeCoord(p.temperature()), Climate.unquantizeCoord(p.humidity()));
        return overworld ? onSite(a, x, z) : a;
    }

    /**
     * A column's climate with Yellowstone's drawn over it (YELLOWSTONE_CLIMATE): over the swell one temperature, its
     * floor's summer between the subalpine forest's and the tree line's, and a forest's humidity; off it as it was, the
     * edge between in proportion. So the belts, the snow and tree lines, the seasons' line and the soil all read one
     * country there, as the biomes do. Every column's own, from the seed and its place.
     */
    static At onSite(At a, int x, int z) {
        double w = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.climateWeight(x, z);
        if (w <= 0) return a;
        double t = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.siteTemperature();
        if (Double.isNaN(t)) return a;
        return new At(Mth.lerp(w, a.temperature(), t),
                Mth.lerp(w, a.humidity(), com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.SITE_HUMIDITY));
    }

    private static boolean overworld(ServerLevel level) {
        return level.dimension() == net.minecraft.world.level.Level.OVERWORLD;
    }

    /**
     * The mean temperature of a day at a block, degrees Celsius, on the terms the snow line and the belts are drawn on:
     * the year's mean at the sea with {@code warmth} of the year's swing on it (see SeasonLine), the lines' own wavering,
     * and the cooling with height over the sea; below the sea it is the sea's. Only the temperature noise is read: the
     * whole climate asks for the continentalness and erosion, which in the relief world are its own ground.
     */
    public static double today(ServerLevel level, net.minecraft.core.BlockPos pos, double warmth) {
        int qx = QuartPos.fromBlock(pos.getX()), qz = QuartPos.fromBlock(pos.getZ()), sea = level.getSeaLevel();
        double t = level.getChunkSource().randomState().sampler().temperature().compute(
                new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(QuartPos.toBlock(qx), 0, QuartPos.toBlock(qz)));
        double param = Climate.unquantizeCoord(Climate.quantizeCoord((float) t));
        // Over Yellowstone's swell its own climate, as at() has it (YELLOWSTONE_CLIMATE).
        if (overworld(level)) {
            param = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.temperature(pos.getX(), pos.getZ(), param);
        }
        At c = new At(param, 0);
        double seaC = c.yearAtSea() + c.swing() * warmth + AltitudeBelts.waver(pos.getX(), pos.getZ());
        return AltitudeBelts.at(seaC, Math.max(pos.getY(), sea), sea, metres());
    }

    /**
     * The four corners of a chunk from the generator the mod's world is built with, for a surface rule, which has no
     * level to ask; null where none is bound.
     */
    public static At[] corners(int x0, int z0) {
        Climate.Sampler s = RawGround.climate();
        if (s == null) return null;
        return new At[]{corner(s, x0, z0), corner(s, x0 + 16, z0), corner(s, x0, z0 + 16), corner(s, x0 + 16, z0 + 16)};
    }

    /**
     * The climate at each column of a chunk, from its four corners, which the chunks round it share: whatever is drawn
     * by it has no edge along the chunk's. {@code corners} are the corners' climates, north-west, north-east,
     * south-west, south-east.
     */
    public static At blend(At[] corners, int dx, int dz) {
        return corners[0].lerp(dx / 16.0, corners[1]).lerp(dz / 16.0, corners[2].lerp(dx / 16.0, corners[3]));
    }

    /** The four corners of a chunk, for {@link #blend}. */
    public static At[] corners(ServerLevel level, int x0, int z0) {
        Climate.Sampler s = level.getChunkSource().randomState().sampler();
        return new At[]{corner(s, x0, z0), corner(s, x0 + 16, z0), corner(s, x0, z0 + 16), corner(s, x0 + 16, z0 + 16)};
    }

    /** A chunk corner's climate: each is shared by four chunks and asked by the soil, the cliffs and the ground rules. */
    private static At corner(Climate.Sampler s, int x, int z) {
        long key = com.jeladastudios.ftsgeology.util.ColumnCache.key(x, z);
        At hit = CORNERS.get(key);
        if (hit != null) return hit;
        At a = at(s, x, z);
        CORNERS.put(key, a);
        return a;
    }

    private static final com.jeladastudios.ftsgeology.util.ColumnCache<At> CORNERS = new com.jeladastudios.ftsgeology.util.ColumnCache<>(14);

    /** Forgets the corners: the server is stopping, and the next world may be another. */
    public static void clear() {
        CORNERS.clear();
    }

    /** Metres a block of height stands for, at the world's own scale. */
    public static double metres() {
        return TerrainFields.METRES_PER_BLOCK / TerrainContext.params().horizontal();
    }
}
