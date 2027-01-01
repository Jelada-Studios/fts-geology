// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ceiling the carvers keep under beside water and houses (WHOLE_WATERS). */
class RavineCoverTest {

    /** The relief generator's class asks the game's registries for blocks as it loads, whichever test runs first. */
    @BeforeAll
    static void bootstrap() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @Test
    void theCeilingClimbsSteadilyAndIsGoneAtTheEnd() {
        double end = RavineCover.REACH - RavineCover.SIDE, last = 0;
        assertEquals(0, RavineCover.rise(-2, end));
        assertEquals(0, RavineCover.rise(0, end));
        for (double e = 0.5; e < end; e += 0.5) {
            double r = RavineCover.rise(e, end);
            assertTrue(r > last, "climbs at " + e);
            last = r;
        }
        // A slope and no step where the ravine goes under.
        for (double e = 0; e < 7; e++) assertTrue(RavineCover.rise(e + 1, end) - RavineCover.rise(e, end) < 2.5);
        assertTrue(RavineCover.rise(end, end) >= 1e5);
    }

    /** The bed and its bank stay whole, and a ravine is open again within the reach. */
    @Test
    void theBankIsWholeAndTheRavineOpensAgain() {
        double water = 70, base = water - 3 - RavineCover.UNDER, end = RavineCover.REACH - RavineCover.SIDE;
        int top = 73;
        assertEquals((int) base + 1, RavineCover.keptFrom(base, top));
        for (int d = 0; d <= RavineCover.SIDE + 4; d++) {
            assertTrue(RavineCover.keptFrom(base + RavineCover.rise(d - RavineCover.SIDE, end), top) <= top - 4, "kept at " + d);
        }
        assertEquals(Integer.MAX_VALUE, RavineCover.keptFrom(base + RavineCover.rise(end - 1, end), top));
    }

    /** No shell thinner than the cover is left standing over an opening. */
    @Test
    void aThinRoofIsNotLeft() {
        for (double c = 40; c < 90; c += 0.3) {
            int from = RavineCover.keptFrom(c, 70);
            assertTrue(from == Integer.MAX_VALUE || 70 - from + 1 >= RavineCover.COVER, "roof at " + c);
        }
    }

    @Test
    void theNearestPieceIsFound() {
        StructureGround g = new StructureGround(List.of(), List.of(), List.of(),
                List.of(new BoundingBox(0, 60, 0, 4, 70, 4), new BoundingBox(9, 60, 0, 12, 61, 4)));
        assertEquals(0, g.fromPiece(2, 3));
        assertEquals(2, g.fromPiece(7, 1));
        assertEquals(5, g.fromPiece(-3, -4));
        assertEquals(Double.MAX_VALUE, g.fromPiece(40, 0));
    }

    @Test
    void theLowerRoofCounts() {
        int[] a = new int[256], b = new int[256];
        a[3] = 9;
        b[3] = 4;
        assertEquals(4, ReliefChunkGenerator.lower(a, b)[3]);
        assertEquals(a, ReliefChunkGenerator.lower(a, null));
    }

    /** A cold dip a hundred blocks across is no snow country; the edge of a cold country and a deep cold stay. */
    @Test
    void aColdDipInAWarmPlaceIsNoSnowCountry() {
        assertTrue(ClimateZones.snowless(-0.5, (dx, dz) -> -0.3) > -0.45);
        assertEquals(-0.5, ClimateZones.snowless(-0.5, (dx, dz) -> dx <= 0 ? -0.6 : -0.3));
        assertEquals(-0.5, ClimateZones.snowless(-0.5, (dx, dz) -> dz > 0 ? -0.6 : -0.3));
        assertEquals(-0.8, ClimateZones.snowless(-0.8, (dx, dz) -> -0.3));
        assertEquals(-0.3, ClimateZones.snowless(-0.3, (dx, dz) -> -0.6));
        // The eight places lie all round, no two of them the same.
        java.util.Set<String> seen = new java.util.HashSet<>();
        ClimateZones.snowless(-0.5, (dx, dz) -> {
            seen.add(dx + " " + dz);
            assertEquals(ClimateZones.LONE_REACH, Math.hypot(dx, dz), 2.0);
            return 0;
        });
        assertEquals(8, seen.size());
    }
}
