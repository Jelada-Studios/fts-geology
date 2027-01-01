// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * /geology debug bluntthermal (round 180): the thermal biome lookups over a box asked as the server's own systems ask
 * them -- a geothermal probe, a turbine, a fissure eruption -- a few ticks after the command, when the server thread
 * reads the relief world's light tiles again; a command's own questions read the true ground.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class BluntProbe {

    private BluntProbe() {}

    private static ServerLevel level;
    private static int x, z, half, wait;

    static void queue(ServerLevel at, int px, int pz, int h) {
        level = at;
        x = px;
        z = pz;
        half = h;
        wait = 3;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || level == null) return;
        if (--wait > 0 || !com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.bluntHere()) return;
        ServerLevel at = level;
        level = null;
        com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.probe(at, x, z, half);
    }
}
