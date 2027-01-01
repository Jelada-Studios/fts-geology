// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.Role;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The lowlands (Lowland, LOOSE_BORDERS): the plain and the swamps on ground that suits them, and older worlds as they were. */
class LowlandTest {

    private static final long SEED = 12345L;

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @AfterEach
    void close() {
        Relief.close();
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    private static void open(int revision) {
        WorldgenRevision.setForTests(revision);
        Relief.open(SEED, Relief.widen(GeologyParams.defaults().scaled(2.5)));
    }

    private static Role role(int x, int z) {
        return GeologyRoles.decide(SEED, Relief.params(), (x & ~3) + 2, (z & ~3) + 2);
    }

    /** The ground's rise over sixty blocks across a column, the steeper way of the two. */
    private static double fall(int x, int z) {
        return Math.max(Math.abs(ReliefGround.groundAt(x + 28, z) - ReliefGround.groundAt(x - 28, z)),
                Math.abs(ReliefGround.groundAt(x, z + 28) - ReliefGround.groundAt(x, z - 28)));
    }

    @Test
    void theRolesOfOlderWorldsAreAsTheyWere() {
        // Worked out with the jar before the change, on the same lattice.
        for (int revision : new int[] {135, 138}) {
            open(revision);
            long h = 1;
            for (int x = -24000; x < 24000; x += 160) {
                for (int z = -24000; z < 24000; z += 160) h = h * 31 + role(x, z).ordinal();
            }
            assertEquals(-4768946499586809313L, h, "revision " + revision);
        }
    }

    @Test
    void thePlainAtTheFootOfTheRangeIsLevel() {
        open(WorldgenRevision.LOOSE_BORDERS);
        int plain = 0, steep = 0;
        for (int x = -7600; x < -2500; x += 40) {
            for (int z = -7000; z < -1900; z += 40) {
                if (role(x, z) != Role.ALLUVIAL_PLAIN) continue;
                plain++;
                if (fall(x, z) > 4.0) steep++;
            }
        }
        assertTrue(plain > 500, "only " + plain);
        assertEquals(0, steep, "of " + plain);
    }

    @Test
    void theClimatesCountryStandsInAFilledPlain() {
        open(WorldgenRevision.LOOSE_BORDERS);
        int plain = 0, all = 0;
        for (int x = -12500; x < -10800; x += 40) {
            for (int z = 12300; z < 14500; z += 40) {
                if (!Lowland.level(x, z)) continue;
                all++;
                if (role(x, z) == Role.ALLUVIAL_PLAIN) plain++;
            }
        }
        assertTrue(plain > 0.3 * all && plain < 0.9 * all, plain + " of " + all);
    }

    @Test
    void aSwampsGroundIsLevelAndNotHigh() {
        open(WorldgenRevision.LOOSE_BORDERS);
        int wet = 0, steep = 0;
        for (int x = 5000; x < 9000; x += 40) {
            for (int z = -3400; z < 1600; z += 40) {
                if (!Lowland.wet(x, z)) continue;
                wet++;
                assertTrue(Lowland.level(x, z), x + ", " + z);
                if (fall(x, z) > 4.0) steep++;
            }
        }
        assertTrue(wet > 50, "only " + wet);
        assertTrue(steep <= 0.01 * wet, steep + " of " + wet);
    }

    @Test
    void theLevelFloorOfAFilledHollowIsOpenCountry() {
        open(WorldgenRevision.LOOSE_BORDERS);
        int level = 0, open = 0;
        for (int x = -12500; x < -10800; x += 40) {
            for (int z = 12300; z < 14500; z += 40) {
                if (Lowland.hills(x, z)) assertTrue(!Lowland.open(x, z), x + ", " + z);
                if (!Lowland.level(x, z)) continue;
                level++;
                if (Lowland.open(x, z)) open++;
            }
        }
        assertTrue(open > 0.6 * level, open + " of " + level);
    }

    @Test
    void thePatchesAreEven() {
        int[] tenths = new int[10];
        int n = 0;
        for (int x = 0; x < 60000; x += 310) {
            for (int z = 0; z < 60000; z += 310, n++) tenths[Math.min(9, (int) (10 * Lowland.patch(SEED, x, z)))]++;
        }
        for (int i = 0; i < 10; i++) assertEquals(0.1, tenths[i] / (double) n, 0.03, "tenth " + i);
    }

    @Test
    void thePlainIsAllTheRiversBesideIt() {
        assertEquals(1.0, Lowland.byRiver(0, 20, 0.4), 1e-9);
        assertEquals(0.4, Lowland.byRiver(400, 20, 0.4), 1e-9);
        double last = 2;
        for (double off = 0; off < 400; off += 5) {
            double s = Lowland.byRiver(off, 12, 0.4);
            assertTrue(s <= last);
            last = s;
        }
    }

    @Test
    void theAnswerIsTheSameInAnyOrder() {
        open(WorldgenRevision.LOOSE_BORDERS);
        Role[] forth = new Role[400];
        for (int i = 0; i < 400; i++) forth[i] = role(-15000 + 13 * i, 11000 + 7 * i);
        open(WorldgenRevision.LOOSE_BORDERS);
        for (int i = 399; i >= 0; i--) assertEquals(forth[i], role(-15000 + 13 * i, 11000 + 7 * i));
    }
}
