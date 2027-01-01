// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.particle.LatePuff;
import net.minecraftforge.client.event.RenderLevelStageEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Lays the puffs gathered under a shader pack ({@link LatePuff}) over the pack's finished picture, with the mod's own
 * late layer ({@link PuffLayer}): farthest first, each seen through the ones before it, and behind whatever the level or
 * Distant Horizons drew nearer.
 */
final class LatePuffs {

    private LatePuffs() {}

    /** The layer, with room for all the puffs an island and its lava have at once; and the puffs kept to be filled again. */
    private static final PuffLayer LAYER = new PuffLayer(8000);
    private static final List<PuffLayer.Puff> KEPT = new ArrayList<>();
    /**
     * How much larger and more solid than its own a puff is laid: the layer's sprites are soft at the edge where the
     * campfire's are whole, and at their own size a plume was a row of faint dots. Steam closes to one body; grit keeps
     * the fingers of its jet.
     */
    private static final float STEAM_SIZE = 3.0f, STEAM_SOLID = 2.5f, GRIT_SIZE = 1.5f, GRIT_SOLID = 1.6f;
    /** The age a puff is held at, of a hundred ticks: its own fading is reckoned already, and there it is drawn whole. */
    private static final int AGE = 40;

    /**
     * What steam's colour is multiplied by, over the light the layer lays on all smoke ({@code smoke}, last frame's): that
     * light is an ash cloud's, in which white steam was grey at noon and black at night. By day it is lifted towards white
     * with the sun's height (its sine), not at sunset, when the land is dark; at night it is never under a dim grey.
     */
    static float steamLight(float sun, float smoke) {
        float t = Math.max(0, Math.min(1, (sun - 0.05f) / 0.45f));
        float day = 1 + 0.5f * t * t * (3 - 2 * t);
        return Math.max(day, LEAST_LIGHT / Math.max(0.01f, smoke));
    }

    /** The least light steam is drawn in. */
    private static final float LEAST_LIGHT = 0.2f;

    static void render(RenderLevelStageEvent event) {
        List<LatePuff> late = LatePuff.late();
        if (!late.isEmpty()) {
            LAYER.puffs.clear();
            float[] puff = EruptionLight.PUFF;
            float white = steamLight(EruptionLight.SUN_DIR[1], (puff[0] + puff[1] + puff[2]) / 3);
            for (int i = 0; i < late.size() && i < LAYER.most(); i++) {
                LatePuff m = late.get(i);
                if (i == KEPT.size()) KEPT.add(new PuffLayer.Puff());
                PuffLayer.Puff p = KEPT.get(i);
                p.x = m.at(0, true);
                p.y = m.at(1, true);
                p.z = m.at(2, true);
                p.vx = m.at(0, false) - p.x;
                p.vy = m.at(1, false) - p.y;
                p.vz = m.at(2, false) - p.z;
                boolean grit = m.grit();
                p.from = p.to = m.halfWidth() * (grit ? GRIT_SIZE : STEAM_SIZE);
                p.age = AGE;
                p.life = 100;
                p.trail = true;
                p.variant = m.look(6);
                p.strength = m.solid() * (grit ? GRIT_SOLID : STEAM_SOLID);
                float light = grit ? 1 : white;
                p.tintR = m.tint(0) * light;
                p.tintG = m.tint(1) * light;
                p.tintB = m.tint(2) * light;
                // The layer's glow is a share of the life, gone at its end: the share that leaves this much at that age.
                float glow = Math.min(0.55f, m.glow());
                p.hot = glow <= 0 ? 0 : AGE / 100f / (1 - glow);
                LAYER.puffs.add(p);
            }
            LAYER.render(event.getCamera(), event.getProjectionMatrix(), event.getPartialTick(), ClientCalderaPreview::sceneDepthNow);
        }
        LatePuff.lateDone();
    }
}
