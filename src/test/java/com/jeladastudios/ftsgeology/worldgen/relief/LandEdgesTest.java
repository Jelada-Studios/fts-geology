// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.Role;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import java.util.List;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The edges that ran straight (LandEdges and Lowland.Edge, LOOSE_BORDERS). */
class LandEdgesTest {

    /** A world with a volcanic arc whose forest ended along three kilometres of a ruler. */
    private static final long SEED = -7311937619602995542L;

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

    /** The most the arc's edge strays from a straight line within any stretch of it four hundred blocks long, at the least. */
    private static double straightest() {
        int n = 100;
        double[] edge = new double[n];
        for (int i = 0; i < n; i++) {
            int z = 5000 + 16 * i, x = 4000, in = 0;
            for (; x < 5600 && in < 3; x += 16) {
                in = GeologyRoles.decide(SEED, Relief.params(), x + 2, z + 2) == Role.VOLCANIC_HIGHLAND ? in + 1 : 0;
            }
            edge[i] = x;
        }
        double least = 1e9;
        for (int i = 0; i + 25 < n; i++) {
            double most = 0;
            for (int k = 1; k < 25; k++) most = Math.max(most, Math.abs(edge[i + k] - edge[i] - (edge[i + 25] - edge[i]) * k / 25.0));
            least = Math.min(least, most);
        }
        return least;
    }

    @Test
    void theArcsEdgeRunsNowhereStraight() {
        open(138);
        assertTrue(straightest() < 14, "it was straight: " + straightest());
        open(WorldgenRevision.LOOSE_BORDERS);
        assertTrue(straightest() > 24, "" + straightest());
    }

    @Test
    void farInsideAndFarOutsideTheFieldHasItsWay() {
        open(WorldgenRevision.LOOSE_BORDERS);
        for (int i = 0; i < 300; i++) {
            int x = 4000 + 37 * i, z = 5000 + 23 * i;
            assertTrue(LandEdges.rift(SEED, x, z, 0.22) && !LandEdges.rift(SEED, x, z, -0.22));
            assertTrue(LandEdges.arc(SEED, x, z, 0.11, 0.4) && !LandEdges.arc(SEED, x, z, 0.11, -0.4) && !LandEdges.arc(SEED, x, z, -0.11, 0.4));
        }
    }

    @Test
    void aClimateIsReadAtOnePlaceForAWholeQuart() {
        open(WorldgenRevision.LOOSE_BORDERS);
        boolean moved = false;
        for (int i = 0; i < 400; i++) {
            int x = -9000 + 52 * i, z = 7000 - 44 * i;
            long place = Lowland.Edge.place(x, z);
            int px = (int) (place >> 32), pz = (int) place;
            assertEquals(0, px & 3);
            assertEquals(0, pz & 3);
            assertTrue(Math.abs(px - x) < 90 && Math.abs(pz - z) < 90, x + ", " + z + " at " + px + ", " + pz);
            assertEquals(place, Lowland.Edge.place(x + 3, z + 3));
            moved |= Math.abs(px - x) > 30;
        }
        assertTrue(moved);
        // The seas' own temperature is asked of the climate under the edge, at the same place.
        assertInstanceOf(Lowland.Edge.class, ClimateDensity.sea(new Lowland.Edge(DensityFunctions.constant(0.3))));
    }

    @Test
    void oneValueOfTheClimateIsTheWholeSamples() {
        DensityFunction none = DensityFunctions.constant(0), slope = DensityFunctions.yClampedGradient(-64, 320, -0.7312345, 0.9123456);
        for (double t : new double[] {-0.98765432, -0.15, 0.2, 0.5500001}) {
            for (DensityFunction f : new DensityFunction[] {DensityFunctions.constant(t), slope}) {
                Climate.Sampler s = new Climate.Sampler(f, f, none, none, none, none, List.of());
                Climate.TargetPoint p = s.sample(7, 0, -9);
                assertEquals(ClimateDensity.warmth(s, p, 7, -9), ClimateDensity.warmthAt(s, 7, -9));
                assertEquals(ClimateDensity.wetness(s, p, 7, -9), ClimateDensity.wetnessAt(s, 7, -9));
            }
        }
    }

    /** A rift's floor is savanna where the climate is dry and not cold, and nowhere else (CLIMATE_RIFTS). */
    @Test
    void aRiftWearsItsClimate() {
        for (int x = 0; x < 4000; x += 50) {
            assertTrue(LandEdges.dryRift(SEED, x, 7, 0.4, -0.3), "hot and dry");
            assertTrue(LandEdges.dryRift(SEED, x, 7, 0.0, -0.3), "mild and dry");
            assertTrue(!LandEdges.dryRift(SEED, x, 7, 0.4, 0.1), "hot and wet");
            assertTrue(!LandEdges.dryRift(SEED, x, 7, -0.3, -0.3), "cold and dry");
            assertTrue(!LandEdges.dryRift(SEED, x, 7, -0.3, 0.3), "cold and wet");
        }
    }

    /** On the climate's own line the two come and go: neither has it all, and the line is no ruler's. */
    @Test
    void aRiftsSavannaEndsRagged() {
        int in = 0, turns = 0;
        boolean was = false;
        for (int x = 0; x < 20000; x += 10) {
            boolean dry = LandEdges.dryRift(SEED, x, 7, 0.4, -0.1);
            if (dry) in++;
            if (dry != was) turns++;
            was = dry;
        }
        assertTrue(in > 600 && in < 1400, "share " + in / 2000.0);
        assertTrue(turns > 60, "turns " + turns);
    }
}
