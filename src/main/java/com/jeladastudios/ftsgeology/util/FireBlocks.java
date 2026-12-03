package com.jeladastudios.ftsgeology.util;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.pmweather.PmWeatherCompat;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What counts as an open fire where this mod asks for one: to put it out, to take it for something hot, to light gas
 * by it, to count it. Vanilla's fire, and with PMWeather installed (mod id {@code pmweather}) the fire of its own
 * that it puts in vanilla's place: with its wildfires on, as they are unless a server turns them off, every vanilla
 * fire set down anywhere is turned into its block {@code pmweather:fire} at once, which is no fire block of vanilla's
 * kind and is in no fire tag. Asked for vanilla's fire alone, nothing an eruption or a gas flame lit would ever be
 * found again.
 *
 * <p>PMWeather is not bound to: its block is asked of the block registry by its id, once, the first time a fire is
 * asked about with PMWeather installed (long after every mod has registered its blocks), and a block that is not
 * there, under a later version say, never matches. Without PMWeather nothing is looked up at all. Where this mod
 * places a fire it places vanilla's, as before, and leaves the turning to PMWeather.</p>
 */
public final class FireBlocks {

    private FireBlocks() {}

    /** PMWeather's fire, looked up when first asked for (the holder idiom: once, whichever thread asks); null where absent. */
    private static final class PmWeather {
        static final Block FIRE = find();

        private static Block find() {
            try {
                Block b = BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("pmweather", "fire")).orElse(null);
                // The registry's default answer is air: never take that for a fire.
                if (b == null || b == Blocks.AIR) {
                    GeysersMod.LOGGER.info("FT's Geology found no block pmweather:fire; only vanilla's fire counts as fire");
                    return null;
                }
                return b;
            } catch (Throwable t) {
                GeysersMod.LOGGER.warn("FT's Geology could not look PMWeather's fire up ({}); only vanilla's fire counts as fire", t.toString());
                return null;
            }
        }
    }

    /** Whether this is the fire PMWeather puts in vanilla's place; never without PMWeather. */
    public static boolean isPmWeatherFire(BlockState s) {
        return PmWeatherCompat.active() && PmWeather.FIRE != null && s.is(PmWeather.FIRE);
    }

    /**
     * Whether this is an open fire: vanilla's ({@code minecraft:fire}), or PMWeather's that stands in its place. Not
     * soul fire nor another mod's: a place that takes those too asks for them beside this, as it did before.
     */
    public static boolean isFire(BlockState s) {
        return s.is(Blocks.FIRE) || isPmWeatherFire(s);
    }
}
