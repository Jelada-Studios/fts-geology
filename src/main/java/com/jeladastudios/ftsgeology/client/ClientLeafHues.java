// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.TreeLeavesBlock;
import com.jeladastudios.ftsgeology.compat.SereneSeasons;
import com.jeladastudios.ftsgeology.compat.dh.DhRedraw;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.worldgen.tree.LeafHues;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Hands the big trees' leaves their colour ({@link LeafHues}), by the place and, with Serene Seasons, by the season. The
 * year is read in steps of a twenty-fourth: the chunks are drawn again only when it moves on a step, and only where there
 * are seasons at all. Without Serene Seasons the player's own setting says whether the three that turn stand in autumn or
 * in summer ({@link ClientConfig#LEAF_COLOUR}); a change of it is seen here and the chunks and the far view are drawn again.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientLeafHues {

    private ClientLeafHues() {}

    private static final int STEPS = 24;
    private static volatile double year = Double.NaN;
    private static int wait;
    /** Whether the leaves were last drawn as in summer. */
    private static boolean drawnSummer;

    static int color(BlockState state, BlockAndTintGetter level, BlockPos pos, int tint) {
        if (!(state.getBlock() instanceof TreeLeavesBlock leaves)) return -1;
        if (pos == null) return inHand(leaves.kind);
        return summer() ? LeafHues.summer(leaves.kind, pos.getX(), pos.getY(), pos.getZ())
                : LeafHues.color(leaves.kind, pos.getX(), pos.getY(), pos.getZ(), year);
    }

    static int inHand(LeafHues.Leaves kind) {
        return LeafHues.inHand(kind, summer());
    }

    /** Whether the woods that turn are green: the player's setting, which only speaks where no season does. */
    static boolean summer() {
        return !SereneSeasons.active() && ClientConfig.LEAF_COLOUR.get() == ClientConfig.LeafColour.SUMMER;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (!SereneSeasons.active()) {
            boolean now = summer();
            if (now == drawnSummer) return;
            drawnSummer = now;
            if (mc.level == null) return;
            if (mc.levelRenderer != null) mc.levelRenderer.allChanged();
            DhRedraw.colours();
            return;
        }
        if (++wait < 40) return;
        wait = 0;
        if (mc.level == null) return;
        double now = SereneSeasons.phase(mc.level);
        if (!Double.isNaN(now)) now = (Math.floor(now * STEPS) + 0.5) / STEPS;
        double was = year;
        if (Double.compare(now, was) == 0) return;
        year = now;
        if (mc.levelRenderer != null) mc.levelRenderer.allChanged();
    }
}
