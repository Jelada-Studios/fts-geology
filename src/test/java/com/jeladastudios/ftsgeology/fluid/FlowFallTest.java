// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.fluid;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The flowing texture's fall of round 394 (T5): it looks past lava as high as its own. */
class FlowFallTest {

    private static final float E = 0.125F;

    /** The first block beside is as vanilla's rule has it: lava lower, room over lava, room over ground, a wall. */
    @Test
    void nearestAsVanilla() {
        assertEquals(E, FlowFall.drop(2 * E, new int[]{FlowFall.SAME}, new float[]{E}, 1), 1e-6);
        assertEquals(E + 1.0F - E, FlowFall.drop(E, new int[]{FlowFall.OPEN}, new float[]{E}, 1), 1e-6);
        assertEquals(E, FlowFall.drop(E, new int[]{FlowFall.OPEN}, new float[]{0.0F}, 1), 1e-6);
        assertEquals(0.0F, FlowFall.drop(E, new int[]{FlowFall.SHUT}, new float[]{0.0F}, 1), 1e-6);
    }

    /** On a tread of even depth the lip two blocks on still gives a fall, half as strong; a wall past even lava none. */
    @Test
    void looksPastEvenLava() {
        float d = FlowFall.drop(E, new int[]{FlowFall.SAME, FlowFall.OPEN}, new float[]{E, E}, 2);
        assertEquals((E + 1.0F - E) / 2.0F, d, 1e-6);
        assertEquals(0.0F, FlowFall.drop(E, new int[]{FlowFall.SAME, FlowFall.SHUT}, new float[]{E, 0.0F}, 2), 1e-6);
        assertEquals(0.0F, FlowFall.drop(E, new int[]{FlowFall.SAME, FlowFall.SAME, FlowFall.SAME}, new float[]{E, E, E}, 3), 1e-6);
    }

    /** Out on a flat sheet the nearest open edge pulls hardest; a wall, nothing found, or too far pulls not at all. */
    @Test
    void edgePull() {
        assertEquals(1.0F, FlowFall.edge(0, FlowFall.OPEN), 1e-6);
        assertEquals(0.25F, FlowFall.edge(3, FlowFall.OPEN), 1e-6);
        assertEquals(0.0F, FlowFall.edge(2, FlowFall.SHUT), 1e-6);
        assertEquals(0.0F, FlowFall.edge(-1, FlowFall.SHUT), 1e-6);
        assertEquals(0.0F, FlowFall.edge(FlowFall.FAR, FlowFall.OPEN), 1e-6);
        // A place five blocks from one edge and nine from the other runs toward the nearer.
        float e = FlowFall.edge(4, FlowFall.OPEN) - FlowFall.edge(8, FlowFall.OPEN);
        org.junit.jupiter.api.Assertions.assertTrue(e > 0.0F);
    }

    @Test
    void aRenderModsCopyOfASectionEndsTwoBlocksPastIt() {
        org.junit.jupiter.api.Assertions.assertFalse(FlowFall.slice("net.minecraft.client.renderer.chunk.RenderChunkRegion"));
        org.junit.jupiter.api.Assertions.assertTrue(FlowFall.slice("me.jellysquid.mods.sodium.client.world.WorldSlice"));
        for (int from = 16; from < 32; from++) {
            for (int at = 0; at < 48; at++) assertEquals(at >= 14 && at <= 33, FlowFall.inSlice(from, at));
        }
        assertEquals(true, FlowFall.inSlice(-1, -18));
        assertEquals(false, FlowFall.inSlice(-1, -19));
        assertEquals(true, FlowFall.inSlice(-16, 1));
        assertEquals(false, FlowFall.inSlice(-16, 2));
    }
}
