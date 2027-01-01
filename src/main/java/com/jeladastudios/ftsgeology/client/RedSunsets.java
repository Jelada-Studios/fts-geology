// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.network.VolcanicWinterPacket;
import com.jeladastudios.ftsgeology.weather.LocalWeather;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Red sunsets and sunrises through a volcanic winter (round 423; the colours are {@link RedSunset}'s). How strong they
 * are is read off the winter the server already tells of (VolcanicWinterPacket): the cold it brings the whole world is
 * its haze's, which builds over the first days, holds, and fades by the winter's end, and is everywhere, not only round
 * the volcano. Nothing more is sent.
 *
 * <p>The game's own glow is turned where the game asks for it (DimensionSpecialEffectsRedSunsetMixin), so the disc of it
 * round the sun, the far fog on the sun's side and the light on an eruption's cloud follow together; the sky and the
 * clouds with the ash's own changes (ClientLevelAshSkyMixin); the far fog away from the sun here. Under a shader pack
 * the same: a pack that makes its sunset from the game's sky colour (Complementary) reddens a little, another not.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class RedSunsets {

    private RedSunsets() {}

    /** How fast the strength follows the winter's, the share of the way a tick: some two seconds. */
    private static final float FOLLOW = 0.03f;
    /** How far the sky, the clouds and the fog away from the sun go towards the purple at the most. */
    private static final float SKY = 0.62f, CLOUDS = 0.55f, FOG = 0.45f;

    private static float strength;
    private static final float[] GLOW = new float[4];
    private static final double[] DUSK = new double[3];

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            strength = 0f;
            return;
        }
        VolcanicWinterPacket w = ClientAshSky.winter();
        float want = 0f;
        if (w != null && ClientConfig.RED_SUNSETS.get() && w.dimension().equals(level.dimension().location())) {
            want = RedSunset.strength(w.far());
            // Not through the rain's deck, nor under the ash itself, which hides the sun and its glow.
            want *= 1f - Mth.clamp((LocalWeather.active() ? LocalWeather.storm(1f) : level.getRainLevel(1f)) * 3f, 0f, 1f);
            want *= 1f - Mth.clamp(ClientAshSky.overhead() * 1.5f, 0f, 1f);
        }
        strength += (want - strength) * FOLLOW;
        if (Math.abs(want - strength) < 0.002f) strength = want;
    }

    private static boolean off() {
        return strength <= 0.002f;
    }

    /** The sun's height as {@link RedSunset} has it. */
    private static float height(float timeOfDay) {
        return Mth.cos(timeOfDay * Mth.TWO_PI);
    }

    /** The game's glow at a time of day, as the haze has it; the game's own (null with none) with no haze. */
    public static float[] glow(float[] game, float timeOfDay) {
        if (game == null || off()) return game;
        RedSunset.glow(game, height(timeOfDay), strength, GLOW);
        return GLOW;
    }

    /** The sky's colour with the haze's purple in it while the sun is near the horizon. */
    public static Vec3 sky(ClientLevel level, Vec3 colour, float partial) {
        return dusk(level, colour, partial, SKY);
    }

    /** The clouds' colour, the same. */
    public static Vec3 cloud(ClientLevel level, Vec3 colour, float partial) {
        return dusk(level, colour, partial, CLOUDS);
    }

    private static Vec3 dusk(ClientLevel level, Vec3 colour, float partial, float share) {
        if (off()) return colour;
        float height = height(level.getTimeOfDay(partial));
        if (RedSunset.twilight(height) <= 0f) return colour;
        RedSunset.dusk(colour.x, colour.y, colour.z, height, strength, share, DUSK);
        return new Vec3(DUSK[0], DUSK[1], DUSK[2]);
    }

    /** The far fog with a little of the purple, before the weather's and the ash's own colours, which win. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onFogColour(ViewportEvent.ComputeFogColor event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || event.getCamera().getFluidInCamera() != FogType.NONE || off()) return;
        float height = height(level.getTimeOfDay((float) event.getPartialTick()));
        if (RedSunset.twilight(height) <= 0f) return;
        RedSunset.dusk(event.getRed(), event.getGreen(), event.getBlue(), height, strength, FOG, DUSK);
        event.setRed((float) DUSK[0]);
        event.setGreen((float) DUSK[1]);
        event.setBlue((float) DUSK[2]);
    }
}
