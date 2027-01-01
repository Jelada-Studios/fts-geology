// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The light the eruptions' ash is lit by, worked out from the game's own sky once a frame, for the shaded cloud
 * (caldera_cloud.fsh: SunDir, SunColor, SkyColor, LightState) and for the puffs (PuffLayer: the bombs' trails, the
 * small volcanoes' bombs, the steam and ash before a great eruption) alike, so that the two always match each other
 * and the land round them.
 *
 * <p>Read from the game: the sun's height (warm and weak low in the sky), the glow the game itself lays round the sun
 * at sunrise and sunset (its own sunrise colour), the moon and how full it is after dark, the sky's colour where the
 * eye is (the biome's, already greyed and darkened by the game in rain and thunder), and the rain and thunder
 * themselves. In rain the sun stands behind the rain clouds: most of its direct light is gone, and a part of it comes
 * from all round instead, grey, so the ash is darker, flatter and greyer, with less between its lit and shaded sides.
 * At night the moon lights it dimly in a grey-blue, and the fire at the vents (the shader's glow, by LightState) shows
 * the more, as it does under a dark storm sky too.</p>
 *
 * <p>Clear noon gives what round 310 gave: the look stays, only its surroundings now change it.</p>
 */
final class EruptionLight {

    private EruptionLight() {}

    /** Towards the sun (or the moon after dark), with the slight tilt the cloud has always had. */
    static final float[] SUN_DIR = new float[3];
    /** The direct light, red, green, blue. */
    static final float[] SUN = new float[3];
    /** The light from all round: the sky's, with the share of the sun the rain clouds spread. */
    static final float[] SKY = new float[3];
    /** What a puff's own colour in full daylight is multiplied by: about 1 at clear noon. */
    static final float[] PUFF = new float[3];
    /** How much it is day, 0 to 1, the sun over the horizon (before the weather). */
    static float day;
    /** How dark it is for the fire's glow: 0 at clear noon, 1 at night; a storm counts a little. */
    static float nightness;
    /** The rain, 0 to 1. */
    static float overcast;

    private static long lastTick = Long.MIN_VALUE;
    private static float lastPartial = Float.NaN;
    private static ClientLevel lastLevel;

    /**
     * Brings the light up to date for this frame (once a frame however many ask), the sky's colour read where the eye
     * is.
     */
    static void update(ClientLevel level, Vec3 eye, float partial) {
        long tick = level.getGameTime();
        if (level == lastLevel && tick == lastTick && partial == lastPartial) return;
        lastLevel = level;
        lastTick = tick;
        lastPartial = partial;
        // Vanilla turns the sun about the north-south axis: overhead at noon, in the east (+x) at dawn.
        double angle = level.getSunAngle(partial);
        float sx = (float) -Math.sin(angle), sy = (float) Math.cos(angle);
        float sun = smooth(-0.05f, 0.10f, sy), night = smooth(-0.05f, 0.10f, -sy);
        float warm = smooth(0.0f, 0.40f, sy);
        float r, g, b;
        if (sun >= night) {
            r = 1.30f * sun;
            g = (0.62f + 0.36f * warm) * 1.30f * sun;
            b = (0.36f + 0.56f * warm) * 1.30f * sun;
            // The game's own glow round the sun as it rises and sets: the light takes some of its colour.
            float[] glow = level.effects().getSunriseColor(level.getTimeOfDay(partial), partial);
            if (glow != null) {
                float k = 0.25f * glow[3];
                r = Mth.lerp(k, r, glow[0] * 1.30f * sun);
                g = Mth.lerp(k, g, glow[1] * 1.30f * sun);
                b = Mth.lerp(k, b, glow[2] * 1.30f * sun);
            }
            SUN_DIR[0] = sx;
            SUN_DIR[1] = sy;
        } else {
            // The moon: a little brighter full than new.
            float moon = night * (0.55f + 0.45f * level.getMoonBrightness());
            r = 0.10f * moon;
            g = 0.12f * moon;
            b = 0.17f * moon;
            SUN_DIR[0] = -sx;
            SUN_DIR[1] = -sy;
        }
        SUN_DIR[2] = 0.12f;
        day = sun;
        nightness = 1 - Mth.clamp((r + g + b) / 3f * 1.6f, 0f, 1f);
        float rain = level.getRainLevel(partial), thunder = level.getThunderLevel(partial);
        overcast = rain;
        // The weather: the sun behind the rain clouds, its light greyed; a part of what is lost spread all round. A
        // mild tint only since round 315 (0.8 of the rain, 0.6 greyed, before): the ash went dull and flat in rain.
        float hidden = Mth.clamp(0.4f * rain + 0.1f * thunder, 0f, 0.5f);
        float grey = (r + g + b) / 3f;
        float spread = grey * hidden * 0.12f;
        SUN[0] = Mth.lerp(0.3f * rain, r, grey) * (1 - hidden);
        SUN[1] = Mth.lerp(0.3f * rain, g, grey) * (1 - hidden);
        SUN[2] = Mth.lerp(0.3f * rain, b, grey) * (1 - hidden);
        // The sky's light before the ash took it: the shader darkens the cloud under its own umbrella itself, and the
        // ashed sky here took it down a second time (the umbrella's underside near black without a shader pack).
        // After dark a faint grey-blue of the moon's from all round: the night sky's own colour is near black.
        Vec3 sky = ClientAshSky.unashed(level.getSkyColor(eye, partial));
        float moonAll = night * (0.55f + 0.45f * level.getMoonBrightness()) * (1 - 0.6f * rain);
        SKY[0] = (float) sky.x + 0.015f + spread * 0.95f + 0.045f * moonAll;
        SKY[1] = (float) sky.y + 0.015f + spread + 0.055f * moonAll;
        SKY[2] = (float) sky.z + 0.020f + spread * 1.06f + 0.085f * moonAll;
        // A dark storm sky shows the fire's glow more, as dusk does.
        nightness = Math.max(nightness, 0.15f * rain + 0.05f * thunder);
        // The puffs lit as the cloud's surface is on the whole (as its pressure wave's ring is, caldera_cloud.fsh):
        // the sky's light greyed and a little warmed, and the direct light; about 1 at clear noon.
        float skyGrey = (SKY[0] + SKY[1] + SKY[2]) / 3f;
        PUFF[0] = (Mth.lerp(0.2f, skyGrey * 1.04f, SKY[0]) * 0.75f + SUN[0] * 0.4f) / 1.05f;
        PUFF[1] = (Mth.lerp(0.2f, skyGrey, SKY[1]) * 0.75f + SUN[1] * 0.4f) / 1.05f;
        PUFF[2] = (Mth.lerp(0.2f, skyGrey * 0.93f, SKY[2]) * 0.75f + SUN[2] * 0.4f) / 1.05f;
    }

    private static float smooth(float a, float b, float v) {
        float t = Math.max(0, Math.min(1, (v - a) / (b - a)));
        return t * t * (3 - 2 * t);
    }
}
