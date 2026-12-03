package com.jeladastudios.ftsgeology.compat.pmweather;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/**
 * This mod's blocks' own effects near the player while PMWeather is installed: the steam of a vent or a hot spring, a
 * mud pot's bubbles, a seep's shimmer, the river's foam.
 *
 * <p>The game rolls for them every client tick, some 1300 blocks picked round the player, the nearer the likelier.
 * PMWeather takes that loop over so its fires are seen from far away: it reaches out to 256 blocks and drops nine
 * rolls in ten for every block but its fire, so a block next to the player is asked about a fifteenth as often
 * ({@link PmWeatherMath#gameCalls} against {@link PmWeatherMath#pmWeatherCalls}). A hot spring a few steps away gave a
 * wisp where it had steamed. So while PMWeather is installed, whatever its weather setting here, the rolls it leaves
 * out near the player are made again for this mod's own blocks and fluids alone: every other block is left as
 * PMWeather has it. Farther than 32 blocks nothing is added; there PMWeather shows more of them than the game did.</p>
 *
 * <p>Costs what the game's own loop costs without the calls into other mods' blocks: a block read a roll. Nothing of
 * PMWeather's is named or read.</p>
 */
@EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class PmWeatherAnimate {

    private PmWeatherAnimate() {}

    private static final String OURS = "com.jeladastudios.";

    /** Whether a block's or a fluid's class is this mod's, kept by class: asked some 900 times a tick. */
    private static final ClassValue<Boolean> OWN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return type.getName().startsWith(OURS);
        }
    };

    private static final RandomSource RANDOM = RandomSource.create();
    private static final BlockPos.MutableBlockPos AT = new BlockPos.MutableBlockPos();

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!PmWeatherCompat.active()) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.player == null || mc.isPaused()) return;
        int x = mc.player.getBlockX(), y = mc.player.getBlockY(), z = mc.player.getBlockZ();
        for (int n = 0; n < PmWeatherMath.OWN_ROLLS_16; n++) roll(level, x, y, z, 16);
        for (int n = 0; n < PmWeatherMath.OWN_ROLLS_32; n++) roll(level, x, y, z, 32);
    }

    /** One roll as the game makes it, for a block or a fluid of this mod's only. */
    private static void roll(ClientLevel level, int x, int y, int z, int range) {
        AT.set(x + RANDOM.nextInt(range) - RANDOM.nextInt(range),
                y + RANDOM.nextInt(range) - RANDOM.nextInt(range),
                z + RANDOM.nextInt(range) - RANDOM.nextInt(range));
        BlockState state = level.getBlockState(AT);
        if (OWN.get(state.getBlock().getClass())) state.getBlock().animateTick(state, level, AT, RANDOM);
        FluidState fluid = state.getFluidState();
        if (!fluid.isEmpty() && OWN.get(fluid.getType().getClass())) fluid.animateTick(level, AT, RANDOM);
    }
}
