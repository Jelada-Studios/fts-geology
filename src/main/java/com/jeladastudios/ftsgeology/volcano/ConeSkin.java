// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a small volcano's weathered ground is, where its skin used to be plain grass (VOLC_FIELDS, round 382).
 *
 * <p>The small cones' skins put grass low on the cone and over the whole apron whatever stood round them: a green cone
 * in a desert, a green cone in a steaming sinter basin, a green cone that erupted last week. Grass comes only of soil,
 * and soil on fresh scoria takes centuries; in a dry country it hardly comes at all, and over a geothermal basin the
 * hot water lays sinter instead. So in a world made with the change the place where a small cone's skin would have
 * been grass asks this table, by how alive the cone is, the climate it stands in and whether it stands on hot ground:
 *
 * <ul>
 *   <li>an active cone is fresh scoria to its foot (sinter and sinter crust among it on hot ground);</li>
 *   <li>a dormant one has a thin tephra soil, partly grassed where it rains, coarse dirt and sand where it is dry;</li>
 *   <li>an extinct one is grassed over where it rains, as before, but sand and coarse dirt in the dry country, podzol
 *       and gravel in the cold.</li>
 * </ul>
 *
 * <p>The shares are drawn with the skins' own fine value noise, not a die per column, so they come in patches. The
 * choice itself ({@link #cover}) is pure and unit-tested; {@link #block} turns it into a block, and {@link #climateAt}
 * reads the cone's climate once, from the biome at its own base. The large volcanoes keep their own rules.
 */
public final class ConeSkin {
    private ConeSkin() {}

    /** The climate a cone stands in, read from the biome at its base. */
    public enum Climate { HUMID, HUMID_HOT, DRY, BADLANDS, COLD }

    /** What lies on top, before it is a block. SCORIA stands for the fresh scoria mix. */
    public enum Cover { GRASS, MOSS, PODZOL, COARSE_DIRT, SAND, RED_SAND, TERRACOTTA, GRAVEL, TUFF, SINTER, SINTER_CRUST, MUD,
        SCORIA }

    private static final Cover G = Cover.GRASS, M = Cover.MOSS, P = Cover.PODZOL, CD = Cover.COARSE_DIRT,
            S = Cover.SAND, RS = Cover.RED_SAND, T = Cover.TERRACOTTA, GR = Cover.GRAVEL, TU = Cover.TUFF,
            SI = Cover.SINTER, SC = Cover.SINTER_CRUST, MU = Cover.MUD, SO = Cover.SCORIA;

    /**
     * The cover where a small cone's skin would have been grass. {@code noise} in [0, 1) picks within the row's shares
     * (patches, as the caller's value noise comes); {@code geothermal} is hot ground under the cone, which lays sinter
     * whatever the climate.
     */
    public static Cover cover(VolcanoActivity activity, Climate climate, boolean geothermal, double noise) {
        VolcanoActivity a = activity == null ? VolcanoActivity.ACTIVE : activity;
        Climate k = climate == null ? Climate.HUMID : climate;
        return switch (a) {
            case ACTIVE -> geothermal ? pick(noise, SC, 30, SI, 20, SO, 50) : SO;
            case DORMANT -> geothermal ? pick(noise, SI, 40, SC, 20, CD, 20, SO, 20) : switch (k) {
                case HUMID -> pick(noise, G, 55, CD, 25, SO, 20);
                case HUMID_HOT -> pick(noise, G, 45, M, 20, CD, 15, SO, 20);
                case DRY -> pick(noise, CD, 35, S, 25, SO, 40);
                case BADLANDS -> pick(noise, CD, 30, RS, 30, SO, 40);
                case COLD -> pick(noise, CD, 35, GR, 25, P, 20, SO, 20);
            };
            case EXTINCT -> geothermal ? pick(noise, SI, 50, CD, 30, MU, 10, SO, 10) : switch (k) {
                case HUMID -> pick(noise, G, 80, CD, 20);
                case HUMID_HOT -> pick(noise, G, 70, M, 15, P, 15);
                case DRY -> pick(noise, S, 35, CD, 35, TU, 15, SO, 15);
                case BADLANDS -> pick(noise, RS, 40, CD, 30, T, 30);
                case COLD -> pick(noise, P, 35, CD, 35, G, 15, GR, 15);
            };
        };
    }

    /** Picks from (cover, share) pairs whose shares add up to 100. */
    static Cover pick(double noise, Object... pairs) {
        double n = Math.max(0, Math.min(0.999999, noise)) * 100;
        double sum = 0;
        for (int i = 0; i < pairs.length; i += 2) {
            sum += ((Integer) pairs[i + 1]).intValue();
            if (n < sum) return (Cover) pairs[i];
        }
        return (Cover) pairs[pairs.length - 2];
    }

    /**
     * The fresh scoria mix: blackstone 35, black volcanic sand 25, basalt 15, red terracotta (oxidised scoria) 15,
     * tuff 10, picked by {@code noise} in [0, 1).
     */
    static int scoriaIndex(double noise) {
        double n = Math.max(0, Math.min(0.999999, noise)) * 100;
        return n < 35 ? 0 : n < 60 ? 1 : n < 75 ? 2 : n < 90 ? 3 : 4;
    }

    /** The block of a cover; {@code noise2} in [0, 1) picks within the scoria mix. */
    public static BlockState block(Cover cover, double noise2) {
        return switch (cover) {
            case GRASS -> Blocks.GRASS_BLOCK.defaultBlockState();
            case MOSS -> Blocks.MOSS_BLOCK.defaultBlockState();
            case PODZOL -> Blocks.PODZOL.defaultBlockState();
            case COARSE_DIRT -> Blocks.COARSE_DIRT.defaultBlockState();
            case SAND -> Blocks.SAND.defaultBlockState();
            case RED_SAND -> Blocks.RED_SAND.defaultBlockState();
            case TERRACOTTA -> Blocks.TERRACOTTA.defaultBlockState();
            case GRAVEL -> Blocks.GRAVEL.defaultBlockState();
            case TUFF -> Blocks.TUFF.defaultBlockState();
            case SINTER -> ModBlocks.SINTER.get().defaultBlockState();
            case SINTER_CRUST -> ModBlocks.SINTER_CRUST.get().defaultBlockState();
            case MUD -> Blocks.MUD.defaultBlockState();
            case SCORIA -> switch (scoriaIndex(noise2)) {
                case 0 -> Blocks.BLACKSTONE.defaultBlockState();
                case 1 -> ModBlocks.VOLCANIC_BLACK_SAND.get().defaultBlockState();
                case 2 -> Blocks.BASALT.defaultBlockState();
                case 3 -> Blocks.RED_TERRACOTTA.defaultBlockState();
                default -> Blocks.TUFF.defaultBlockState();
            };
        };
    }

    /**
     * The skin of a column of a small cone where it used to be grass: the cover by the cone's activity, climate and
     * hot ground, drawn with two fine value noises of the column so the shares come as patches.
     */
    public static BlockState at(VolcanoActivity activity, Climate climate, boolean geothermal, int gx, int gz) {
        double n1 = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + 1709, gz - 2203, 5.0);
        double n2 = 0.5 + 0.5 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - 3307, gz + 4111, 3.0);
        return block(cover(activity, climate, geothermal, n1), n2);
    }

    /** The climate at a cone's base, from the biome there (the base column's own chunk). */
    public static Climate climateAt(ServerLevel level, BlockPos base) {
        Holder<Biome> h = level.getBiome(base);
        if (h.is(BiomeTags.IS_BADLANDS)) return Climate.BADLANDS;
        Biome b = h.value();
        if (b.coldEnoughToSnow(base)) return Climate.COLD;
        if (!b.hasPrecipitation()) return Climate.DRY;
        if (b.getBaseTemperature() > 0.9f) return Climate.HUMID_HOT;
        return Climate.HUMID;
    }
}
