// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;

/**
 * The rivers muddy after heavy rain: the water off the fields carries silt, and a river runs brown for a day or two
 * after a downpour before it clears. Kept on the client from the rain the player has had lately -- a light rain does not
 * do it, a downpour of an hour or so turns the rivers half brown -- and the river water's colour blended towards silt by
 * that much (see {@code RiverMudMixin}). The river water in sight is drawn again when it changes a step.
 */
public final class ClientRiverMud {

    private ClientRiverMud() {}

    /** The colour of silty water, and how far towards it the muddiest river goes. */
    private static final int SILT = 0x8A6E42;
    private static final float MOST = 0.85f;
    /** Steps the muddiness is drawn in: each a rebuild of the chunks round the player. */
    private static final int STEPS = 8;
    /** How fast heavy rain muddies the rivers, and how fast they clear: by half in a game day and a half. */
    private static final float MUDDY = 0.001f, CLEAR = 0.693f / 36000f;

    private static float turbid;
    private static int step;

    /** One client tick of the rain the player stands in: only the heavier part of it washes silt in. */
    static void tick(LocalPlayer player, float rain) {
        float wash = Math.max(0f, rain - 0.25f) / 0.75f;
        turbid += MUDDY * wash * (1f - turbid) - CLEAR * turbid;
        turbid = Mth.clamp(turbid, 0f, 1f);
        Minecraft mc = Minecraft.getInstance();
        if (mc.levelRenderer == null || mc.level == null) {
            REDRAW.clear();
            return;
        }
        redraw(mc);
        int now = Math.round(turbid * STEPS);
        if (now == step) return;
        step = now;
        // The river water in sight was drawn in the old colour: drawn again, a few chunks a tick.
        int cx = player.getBlockX() >> 4, cz = player.getBlockZ() >> 4, r = mc.options.getEffectiveRenderDistance();
        for (int x = cx - r; x <= cx + r; x++) {
            for (int z = cz - r; z <= cz + r; z++) REDRAW.add(net.minecraft.world.level.ChunkPos.asLong(x, z));
        }
    }

    /**
     * Chunks whose river water is to be drawn again, and how many a tick. Every change of colour used to build seventeen
     * chunks square again at once, four sections of each round the player's height, river or not: over a thousand
     * sections in a tick, every few seconds in a downpour; and a river further up or down kept its old colour.
     */
    private static final it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet REDRAW = new it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet();
    private static final int REDRAW_A_TICK = 16;

    /** Draws again the sections of the next few chunks that hold river water. */
    private static void redraw(Minecraft mc) {
        for (int n = 0; n < REDRAW_A_TICK && !REDRAW.isEmpty(); n++) {
            long key = REDRAW.removeFirstLong();
            int x = net.minecraft.world.level.ChunkPos.getX(key), z = net.minecraft.world.level.ChunkPos.getZ(key);
            net.minecraft.world.level.chunk.LevelChunk chunk = mc.level.getChunkSource().getChunk(x, z, false);
            if (chunk == null) continue;
            net.minecraft.world.level.chunk.LevelChunkSection[] sections = chunk.getSections();
            for (int i = 0; i < sections.length; i++) {
                net.minecraft.world.level.chunk.LevelChunkSection s = sections[i];
                if (s.hasOnlyAir() || !s.getStates().maybeHas(b -> b.getFluidState().getType()
                        instanceof com.jeladastudios.ftsgeology.fluid.RiverWaterFluid)) continue;
                mc.levelRenderer.setSectionDirty(x, chunk.getSectionYFromSectionIndex(i), z);
            }
        }
    }

    /** How muddy the rivers are drawn, 0 to 1. */
    public static float muddiness() {
        return step / (float) STEPS;
    }

    /** A river's water colour, blended towards silt as muddy as the rivers are now. */
    public static int tint(int water) {
        float t = muddiness() * MOST;
        if (t <= 0f) return water;
        int r = (int) ((water >> 16 & 255) * (1 - t) + (SILT >> 16 & 255) * t);
        int g = (int) ((water >> 8 & 255) * (1 - t) + (SILT >> 8 & 255) * t);
        int b = (int) ((water & 255) * (1 - t) + (SILT & 255) * t);
        return water & 0xFF000000 | r << 16 | g << 8 | b;
    }

    /** A new world, or a new server: clear water. */
    static void reset() {
        turbid = 0f;
        step = 0;
        REDRAW.clear();
    }

    /** For trying it out: the rivers this muddy now, 0 to 1. */
    public static void set(float muddy) {
        turbid = Mth.clamp(muddy, 0f, 1f);
    }
}
