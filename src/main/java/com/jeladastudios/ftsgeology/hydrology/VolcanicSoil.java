package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.volcano.AshFall;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.volcano.VolcanoSoils;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.Event;

/**
 * Crops grow faster on volcanic soil.
 *
 * <p>Weathered ash makes some of the richest soil there is: it holds water and brings potash and phosphate up with
 * it, and people farm the slopes of Vesuvius, Etna and the volcanoes of Java for it, danger and all. Here a crop or a
 * melon or pumpkin stem on tilled soil grows {@code volcanicCropGrowth} times as often (twice, as set out of the box)
 * on and round a volcano (a large one's apron and {@link #FADE} blocks past it, a small or middling one's and
 * VolcanoSoils.FADE past it), in the volcanic highland and geothermal basin biomes, on Yellowstone's caldera, and
 * wherever an eruption's ash fell (volcano.AshFall, by 64-block squares) once that ash is {@link #FRESH} ticks old. Ash fresher than
 * that smothers a field: a crop grows only {@link #SMOTHERED} as often. Warm ground over a geyser basin adds a quarter
 * ({@link #WARM}); never more than {@link #MOST} times in all, whatever adds up.</p>
 *
 * <p>The reward grows with the danger: the richest ground is the volcano's own, and the soil from ash lies where the
 * last eruption reached. A dry field still dries (SoilWater, which runs after this and may refuse the growth).</p>
 */
public final class VolcanicSoil {

    private VolcanicSoil() {}

    /** Most times as fast a crop grows here, all told. */
    public static final double MOST = 3.0;
    /** Warm ground's share on top: a quarter more. */
    static final double WARM = 1.25;
    /** Ash this young, ticks, still smothers a field: two game days. */
    static final long FRESH = 48_000L;
    /** How often a crop under fresh ash still grows. */
    static final double SMOTHERED = 0.5;
    /** Blocks past a large volcano's apron over which its soil turns ordinary. */
    static final double FADE = 192.0;
    /** Yellowstone's caldera wall is ring 1; its soil runs out to this ring. */
    static final double CALDERA_OUT = 1.5;

    /** The biomes, made when first asked for (the game's registries are not there in a unit test). */
    private static final class Biomes {
        static final ResourceKey<Biome> VOLCANIC_HIGHLAND =
                ResourceKey.create(Registries.BIOME, new ResourceLocation(GeysersMod.MODID, "volcanic_highland"));
        static final ResourceKey<Biome> GEOTHERMAL_BASIN =
                ResourceKey.create(Registries.BIOME, new ResourceLocation(GeysersMod.MODID, "geothermal_basin"));
    }

    /**
     * The one listener for the rich soils, this and the floodplain's (AlluvialSoil): fresh ash smothers a field on
     * either, and a field on both grows by the richer.
     */
    public static void grow(BlockEvent.CropGrowEvent.Pre e) {
        if (e.getResult() != Event.Result.DEFAULT || !(e.getLevel() instanceof ServerLevel level)) return;
        Block block = e.getState().getBlock();
        if (!(block instanceof CropBlock) && !(block instanceof StemBlock)) return;
        BlockPos pos = e.getPos();
        if (!(level.getBlockState(pos.below()).getBlock() instanceof FarmBlock)) return;

        long fell = AshFall.lastFall(level, pos.getX(), pos.getZ());
        boolean ashed = fell != AshFall.NEVER;
        if (ashed && level.getGameTime() - fell < FRESH) {
            if (level.getRandom().nextDouble() >= SMOTHERED) e.setResult(Event.Result.DENY);
            return;
        }
        // The tick grows the crop by the game's own roll, one in (25 / speed) + 1; letting it grow besides with the
        // chance q makes the two together m times that roll, whatever the field round it.
        double m = Math.max(AlluvialSoil.rate(level, pos), volcanic(level, pos, ashed));
        if (m <= 1.0) return;
        double q = CropRate.extraChance(m, AlluvialSoil.roll(block, level, pos));
        if (level.getRandom().nextDouble() < q) e.setResult(Event.Result.ALLOW);
    }

    /** Times as fast a crop grows here for the volcano's soil, 1 off it. */
    private static double volcanic(ServerLevel level, BlockPos pos, boolean ashed) {
        Soil s = soil(level, pos, ashed);
        return s.share() <= 0 ? 1.0 : multiplier(GeyserConfig.VOLCANIC_CROP_GROWTH.get(), s.share(), s.warm());
    }

    /** The volcano's share of the soil at a place, 0 to 1, and whether the ground is warm. */
    record Soil(double share, boolean warm) {}

    private static Soil soil(ServerLevel level, BlockPos pos, boolean ashed) {
        if (GeyserConfig.VOLCANIC_CROP_GROWTH.get() <= 1.0 || level.dimension() != Level.OVERWORLD) return new Soil(0, false);
        Holder<Biome> biome = level.getBiome(pos);
        boolean basin = biome.is(Biomes.GEOTHERMAL_BASIN);
        // The large volcanoes only once their cell is worked out: asked before, it would be worked out here, on the
        // server's thread (it is queued instead, and the field grows as anywhere else meanwhile).
        boolean cells = GeyserConfig.LARGE_VOLCANOES.get() && VolcanoField.readyAround(level, pos.getX(), pos.getZ(), 0);
        double share = ashed || basin || biome.is(Biomes.VOLCANIC_HIGHLAND) ? 1.0 : landShare(level, pos.getX(), pos.getZ(), cells);
        if (share <= 0) return new Soil(0, false);
        boolean warm = basin || ReliefYellowstone.thermal(pos.getX(), pos.getZ()) > 0.3
                || cells && VolcanoField.onCalderaFloor(level, pos.getX(), pos.getZ());
        return new Soil(share, warm);
    }

    /**
     * How much of the soil here is a volcano's, 0 to 1: all of it on a large volcano and its apron, fading over
     * {@link #FADE} blocks past it; on a small or middling one and its apron, fading over VolcanoSoils.FADE; all of it
     * inside Yellowstone's caldera wall, fading out to {@link #CALDERA_OUT}. A volcano cell not worked out yet reads
     * as none (and is queued), so the server's thread never waits on it.
     */
    static double landShare(ServerLevel level, int x, int z, boolean cells) {
        double share = 0;
        double[] l = ReliefYellowstone.local(x, z);
        if (l != null) share = Mth.clamp((CALDERA_OUT - l[2]) / (CALDERA_OUT - 1.0), 0.0, 1.0);
        if (share < 1) share = Math.max(share, VolcanoSoils.share(level, x, z));
        if (share < 1 && cells) {
            share = Math.max(share, fade(VolcanoField.largeMargin(level, x, z)));
        }
        return share;
    }

    /**
     * What the hammer reads of the soil struck (GeologistsHammerItem): how much faster crops grow on it and why, or
     * under fresh ash how long until it does; null for ordinary soil that is not tilled (tilled, it says so).
     */
    public static Component reading(ServerLevel level, BlockPos pos, boolean tilled) {
        long fell = AshFall.lastFall(level, pos.getX(), pos.getZ());
        boolean ashed = fell != AshFall.NEVER;
        if (ashed && level.getGameTime() - fell < FRESH) {
            long days = Math.max(1, (FRESH - (level.getGameTime() - fell) + 23_999) / 24_000);
            return Component.translatable("message.fts_geology.hammer.soil.fresh_ash", days).withStyle(ChatFormatting.DARK_GRAY);
        }
        Soil s = soil(level, pos, ashed);
        double volcanic = s.share() <= 0 ? 1.0 : multiplier(GeyserConfig.VOLCANIC_CROP_GROWTH.get(), s.share(), s.warm());
        double alluvial = AlluvialSoil.rate(level, pos);
        String rate;
        String key;
        if (volcanic > 1.0 && volcanic >= alluvial) {
            rate = times(volcanic);
            key = s.warm() ? "volcanic_warm" : "volcanic";
        } else if (alluvial > 1.0) {
            rate = times(alluvial);
            key = "alluvial";
        } else {
            return tilled ? Component.translatable("message.fts_geology.hammer.soil.plain").withStyle(ChatFormatting.GRAY) : null;
        }
        return Component.translatable("message.fts_geology.hammer.soil." + key, rate).withStyle(ChatFormatting.GREEN);
    }

    /** A rate as the reading prints it: one decimal, rounded down so it never promises more than it gives. */
    static String times(double m) {
        return String.format(java.util.Locale.ROOT, "%.1f", Math.floor(m * 10 + 1e-9) / 10.0);
    }

    /** A volcano's share at {@code margin} blocks outside its apron: 1 on it, 0 from {@link #FADE} out. */
    static double fade(double margin) {
        return Mth.clamp(1.0 - margin / FADE, 0.0, 1.0);
    }

    /** Times as fast a crop grows: the set rate by the volcano's share of the soil, a quarter more warm, at most 3. */
    static double multiplier(double base, double share, boolean warm) {
        double m = 1.0 + (base - 1.0) * Mth.clamp(share, 0.0, 1.0);
        if (warm) m *= WARM;
        return Math.min(MOST, m);
    }
}
