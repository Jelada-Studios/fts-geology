// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.level.ChunkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The furnaces near the player that burn gas, as the server tells them ({@code network.GasFiredPacket}): no coal smoke
 * is drawn out of them. Forgotten with the level.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientGasFired {

    private ClientGasFired() {}

    private static final LongOpenHashSet FIRED = new LongOpenHashSet();

    public static void set(long pos, boolean on) {
        if (on) FIRED.add(pos);
        else FIRED.remove(pos);
    }

    public static boolean has(BlockPos pos) {
        return !FIRED.isEmpty() && FIRED.contains(pos.asLong());
    }

    /** A chunk out of view: the server tells its furnaces again as it comes back, but not of one that went out meanwhile. */
    @SubscribeEvent
    public static void onChunkUnload(ChunkEvent.Unload event) {
        if (FIRED.isEmpty() || event.getLevel() == null || !event.getLevel().isClientSide()) return;
        int cx = event.getChunk().getPos().x, cz = event.getChunk().getPos().z;
        FIRED.removeIf((long p) -> BlockPos.getX(p) >> 4 == cx && BlockPos.getZ(p) >> 4 == cz);
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) FIRED.clear();
    }
}
