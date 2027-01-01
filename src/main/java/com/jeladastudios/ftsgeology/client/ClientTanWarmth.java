// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.compat.ToughAsNailsTemperature;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The warmth the server last told this client's player of (round 278, network/TanWarmthPacket), for Tough As Nails'
 * thermometer: the thermometer reads the temperature of the place the player stands, on the client, and so never saw
 * the stone house, the heated room or the geothermal ground, which are player modifiers on the server. The positional
 * modifier {@code ToughAsNailsTemperature.shown} asks {@link #at} and adds them where the player stands, and only
 * there: a thermometer in an item frame, or the place asked for any other reason, reads as before.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientTanWarmth {

    private ClientTanWarmth() {}

    /** The packed warmth, as the server sent it; render thread only. */
    private static int bits;

    /** From the packet, on the client's main thread. The first one hands the positional modifier its look-up. */
    public static void set(int b) {
        bits = b;
        if (ToughAsNailsTemperature.clientWarmth == null) ToughAsNailsTemperature.clientWarmth = ClientTanWarmth::at;
    }

    /**
     * The packed warmth for a place asked of Tough As Nails on the client: the server's word for this client's player
     * if the place is the block the player stands in, in the player's own level and on the client's own thread; else 0.
     */
    static int at(Level level, BlockPos pos) {
        int b = bits;
        if (b == 0) return 0;
        Minecraft mc = Minecraft.getInstance();
        if (!mc.isSameThread()) return 0;
        LocalPlayer p = mc.player;
        if (p == null || p.level() != level || !p.blockPosition().equals(pos)) return 0;
        return b;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        bits = 0;
    }
}
