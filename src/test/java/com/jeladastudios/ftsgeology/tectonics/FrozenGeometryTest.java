// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.LargeForm;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The plates, arcs and rifts every world already made stands on, frozen (round 179). A change that moves them changes
 * the ground of the worlds out there, the user's long-term relief world among them, and must go behind a new
 * WorldgenRevision instead; these fail first, long before a golden run would. The numbers are what the code gave on
 * 2026-10-20 (terrain-167, c36abe7), over a grid of points at the default settings, folded into one hash each.
 */
class FrozenGeometryTest {

    private static final long[] SEEDS = {12345L, 424242L};

    /** The relief world's keys name registries, which want the game's own registries set up. */
    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @AfterEach
    void close() {
        Relief.close();
        com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.setForTests(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CURRENT);
    }

    @Test
    void seedHashIsFrozen() {
        assertEquals(EXPECTED_HASH, SeedHash.hash(12345L, 10, -20, 0x9C0FL));
        assertEquals(EXPECTED_MIX, SeedHash.mix(1L));
        assertEquals(EXPECTED_COLUMN, SeedHash.columnSeed(424242L, -7, 99));
    }

    @Test
    void tallPlatesAreFrozen() {
        GeologyParams p = GeologyParams.defaults().scaled(2.5);
        for (int i = 0; i < SEEDS.length; i++) assertEquals(EXPECTED_TALL[i], plates(SEEDS[i], p), "seed " + SEEDS[i]);
    }

    @Test
    void reliefPlatesArcsAndRiftsAreFrozen() {
        // The geometry of the worlds made up to RELIEF_ARCS, the long-running ones among them.
        com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.setForTests(com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.RELIEF_ARCS);
        for (int i = 0; i < SEEDS.length; i++) {
            GeologyParams p = Relief.widen(GeologyParams.defaults().scaled(2.5));
            Relief.open(SEEDS[i], p);
            assertEquals(EXPECTED_RELIEF[i], plates(SEEDS[i], p), "plates, seed " + SEEDS[i]);
            long h = 0;
            for (int x = -40000; x <= 40000; x += 997) {
                for (int z = -40000; z <= 40000; z += 991) {
                    h = fold(h, Math.round(LargeForm.arcAt(SEEDS[i], p, x, z) * 1e6));
                    h = fold(h, Math.round(LargeForm.grabenAt(SEEDS[i], p, x, z) * 1e6));
                }
            }
            assertEquals(EXPECTED_KERNELS[i], h, "arcs and rifts, seed " + SEEDS[i]);
            Relief.close();
        }
    }

    /** Every point's nearest boundary: its kind, its distance to a sixteenth of a block, the two plates' crusts. */
    private static long plates(long seed, GeologyParams p) {
        long h = 0;
        for (int x = -40000; x <= 40000; x += 613) {
            for (int z = -40000; z <= 40000; z += 619) {
                PlateSample s = TectonicMap.sampleSeededEdges(seed, x, z, p).first();
                h = fold(h, s.boundaryType().ordinal());
                h = fold(h, Math.round(s.faultDistance() * 16.0));
                h = fold(h, s.plateKind().ordinal() * 8L + s.neighbourKind().ordinal());
            }
        }
        return h;
    }

    private static long fold(long h, long v) {
        return SeedHash.mix(h * 31 + v);
    }

    private static final long EXPECTED_HASH = 5014088393407710495L, EXPECTED_MIX = -5451962507482445012L,
            EXPECTED_COLUMN = -3546491761674036337L;
    private static final long[] EXPECTED_TALL = {-1511146808326183784L, 8346562809052370973L},
            EXPECTED_RELIEF = {9091956672224789007L, -8550613089550245341L},
            EXPECTED_KERNELS = {-852898851584139263L, 4316137987865351289L};
}
