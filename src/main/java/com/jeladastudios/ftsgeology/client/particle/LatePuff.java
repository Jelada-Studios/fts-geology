// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.particle;

import com.jeladastudios.ftsgeology.client.ShaderWater;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.TextureSheetParticle;

import java.util.ArrayList;
import java.util.List;

/**
 * A puff of steam or smoke that a shader pack is not left to draw (round 427): the steam and grit of an island being
 * born ({@link IslandParticles}) and the steam off lava ({@link LavaSteamParticle}).
 *
 * <p>With no shader pack it is an ordinary particle. Under a pack its thinness was lost: one pack drew each puff as a
 * solid ball in the sun's colour, so that a plume was a string of balls, and another drew those in front of Distant
 * Horizons' sea black. So there the particle engine's pass draws nothing: the puffs it found in view are gathered, and
 * laid over the pack's finished picture with the mod's own puff shader, as a waterfall's mist and the bombs' trails
 * are.</p>
 */
public abstract class LatePuff extends TextureSheetParticle {

    /** Whether a shader pack draws this frame's world, and the frame that was asked in: once, not puff by puff. */
    private static boolean pack;
    private static int asked = -1;
    /** The puffs in this frame's view under a shader pack, and the frame's count: a pack's passes may ask twice. */
    private static final List<LatePuff> LATE = new ArrayList<>();
    private static int frame;
    private int gathered = -1;
    /** Which of the late layer's looks it has, always the same for a puff. */
    private final int look = this.random.nextInt(1 << 16);

    LatePuff(ClientLevel level, double x, double y, double z) {
        super(level, x, y, z);
    }

    LatePuff(ClientLevel level, double x, double y, double z, double vx, double vy, double vz) {
        super(level, x, y, z, vx, vy, vz);
    }

    /** The puffs in view this frame, where a shader pack is in use: to be drawn after its picture is done. */
    public static List<LatePuff> late() {
        return LATE;
    }

    /** This frame's are drawn, or are not going to be. */
    public static void lateDone() {
        LATE.clear();
        frame++;
    }

    @Override
    public void render(VertexConsumer buffer, Camera camera, float partial) {
        if (asked != frame) {
            asked = frame;
            pack = ShaderWater.packInUse();
        }
        if (pack) {
            if (gathered != frame) LATE.add(this);
            gathered = frame;
            return;
        }
        super.render(buffer, camera, partial);
    }

    /** Where it was a tick ago and is. */
    public double at(int axis, boolean before) {
        return axis == 0 ? before ? xo : x : axis == 1 ? before ? yo : y : before ? zo : z;
    }

    public float halfWidth() {
        return quadSize;
    }

    public float solid() {
        return alpha;
    }

    /** One of {@code of} looks. */
    public int look(int of) {
        return look % of;
    }

    /** Its own colour in full daylight: red, green, blue. */
    public float tint(int channel) {
        return channel == 0 ? rCol : channel == 1 ? gCol : bCol;
    }

    /** Whether it is grit or ash and not steam: the late layer keeps it dense and does not make it lighter. */
    public boolean grit() {
        return false;
    }

    /** How much it glows of itself, 0 to 1. */
    public float glow() {
        return 0;
    }
}
