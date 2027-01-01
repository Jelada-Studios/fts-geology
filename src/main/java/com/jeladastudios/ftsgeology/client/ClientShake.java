// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * The ground moving, as the person standing on it sees it.
 *
 * <p>Runs in {@link ViewportEvent.ComputeCameraAngles}, which adjusts only the camera for the frame
 * being drawn: the view shakes, the crosshair stays on target, and nothing goes back to the server.
 * Per frame, so the jitter is smooth at any frame rate.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientShake {

    private ClientShake() {}

    /** Current peak displacement in degrees, decaying towards zero. */
    private static float intensity;
    /** Ticks left of the decay. */
    private static int remaining;
    private static int total;
    /** How quick the swaying is; see ShakePacket. */
    private static float speed = 1.0f;
    /** The roll given to the camera this frame, degrees: for drawing that builds its own view of the sky. */
    private static float lastRoll;

    /**
     * Whether the shake running now is the ground's, sent by the server (ShakePacket: a quake's waves, a volcano's
     * tremor, and the jolts the server sends for a bomb landing near or a Vulcanian burst): a player flying or gliding on
     * an elytra ({@link com.jeladastudios.ftsgeology.quake.Aloft}) is off the ground and does not see it, from the moment
     * they take off. A shake made here on the client (a blast's jolt in VolcanoSigns, a caldera bomb's landing) is seen
     * aloft as well.
     */
    private static boolean ground;

    /** Game time the last instruction arrived, so two in one tick can be told from two in a row. */
    private static long lastAt = Long.MIN_VALUE;

    /**
     * The newest instruction wins; two arriving in the same tick take the stronger. Summing would
     * ratchet up as a rupture re-sends, and a running maximum would never let the shake fall as the
     * player walks away.
     */
    public static void add(float newIntensity, int ticks) {
        add(newIntensity, ticks, 1.0f);
    }

    public static void add(float newIntensity, int ticks, float newSpeed) {
        add(newIntensity, ticks, newSpeed, false);
    }

    /** The ground's shaking, from the server (ShakePacket): not seen by a player aloft (see {@link #ground}). */
    public static void addGround(float newIntensity, int ticks, float newSpeed) {
        if (com.jeladastudios.ftsgeology.quake.Aloft.of(Minecraft.getInstance().player)) return;
        add(newIntensity, ticks, newSpeed, true);
    }

    private static void add(float newIntensity, int ticks, float newSpeed, boolean fromGround) {
        long now = Minecraft.getInstance().level == null
                ? 0L : Minecraft.getInstance().level.getGameTime();

        float value = Math.min(newIntensity, 6.0f);      // a ceiling, so nothing can spin the view
        if (now == lastAt && intensity > value) {
            // The stronger of two in one tick, and whose it is with it.
            value = intensity;
            fromGround = ground;
        }

        lastAt = now;
        intensity = value;
        remaining = ticks;
        total = Math.max(1, ticks);
        speed = Math.max(0.1f, newSpeed);
        ground = fromGround;
    }

    /** Stops any shake at once. Used when leaving a world, so it cannot survive into the next one. */
    public static void clear() {
        intensity = 0.0f;
        remaining = 0;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        // A paused single-player game should not go on shaking behind the menu, and a player who
        // has left the world must not carry it into the next one.
        if (Minecraft.getInstance().level == null) { clear(); return; }
        if (Minecraft.getInstance().isPaused()) return;
        if (remaining > 0) remaining--;
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        lastRoll = 0.0f;
        if (remaining <= 0 || intensity <= 0.0f) return;
        if (ground && com.jeladastudios.ftsgeology.quake.Aloft.of(Minecraft.getInstance().player)) return;

        // Linear run-out. Anything cleverer is invisible next to the jitter itself, and a decay that
        // only ASYMPTOTES towards zero would leave the camera faintly trembling for ever.
        float fade = remaining / (float) total;
        // Scaled by the player's own setting (screenShake): 0 for anyone the swaying makes unwell.
        float amp = intensity * fade * com.jeladastudios.ftsgeology.config.ClientConfig.SCREEN_SHAKE.get().floatValue();
        if (amp <= 0.0f) return;

        // Several sine waves at unrelated speeds rather than a random offset per frame. Random
        // offsets read as a flicker; this reads as something heavy moving, and each axis gets its
        // own set so the three do not march in step.
        double t = (Minecraft.getInstance().level.getGameTime() + event.getPartialTick()) * 0.6 * speed;
        float yaw = wobble(t, 1.00, 2.31, 3.77) * amp;
        float pitch = wobble(t, 1.43, 2.71, 4.19) * amp * 0.7f;
        // Roll is the one that sells it - the horizon tipping is what a camera does in an
        // earthquake and what a player never normally sees, so it is given the most.
        float roll = wobble(t, 0.87, 1.97, 3.11) * amp * 1.3f;

        event.setYaw(event.getYaw() + yaw);
        event.setPitch(event.getPitch() + pitch);
        event.setRoll(event.getRoll() + roll);
        lastRoll = roll;
    }

    /** The roll this frame's shake gave the camera, degrees. */
    public static float roll() {
        return lastRoll;
    }

    private static float wobble(double t, double a, double b, double c) {
        return (float) ((Math.sin(t * a) + Math.sin(t * b) * 0.6 + Math.sin(t * c) * 0.35) / 1.95);
    }
}
