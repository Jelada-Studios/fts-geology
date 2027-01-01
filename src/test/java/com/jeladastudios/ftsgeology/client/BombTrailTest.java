// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** The bombs' trails laid from their arcs: whole at any coarseness, never jumping, and within their room. */
class BombTrailTest {

    private static BombTrail.Arc arc(Random r, int id) {
        double up = 60 + 100 * r.nextDouble(), side = 20 + 80 * r.nextDouble(), turn = r.nextDouble() * 6.283;
        double start = 14 * Math.pow(r.nextDouble(), 1.6);
        return new BombTrail.Arc(start, 0, 390, 0, Math.cos(turn) * side, up, Math.sin(turn) * side, 30,
                start + 2 * up / 30 + r.nextDouble(), (float) (2 + 4 * r.nextDouble()), id);
    }

    /** Whether each of 200 places on the way flown lies within a puff thick enough to see. */
    private static void whole(BombTrail.Arc a, double t, float level) {
        boolean[] covered = new boolean[200];
        BombTrail.lay(a, a.start() + t, level, (x, y, z, size, alpha, hot, shape, frame, along, key) -> {
            if (alpha < 0.1) return;
            for (int k = 0; k < covered.length; k++) {
                double s = k / 199.0 * t;
                double dx = a.x() + a.vx() * s - x, dy = a.y() + a.vy() * s - a.g() * s * s / 2 - y, dz = a.z() + a.vz() * s - z;
                if (dx * dx + dy * dy + dz * dz <= 1.3 * size * size) covered[k] = true;
            }
            assertTrue(along * (a.end() - a.start()) <= t + 1e-6, "ahead of its bomb");
        });
        // The last little way is the bomb's own glow's.
        for (int k = 0; k < 176; k++) assertTrue(covered[k], "bomb " + a.id() + " at " + t + ", level " + level + ": bare at " + k);
    }

    @Test
    void aTrailHasNoGapFromTheCraterToTheBomb() {
        Random r = new Random(5);
        for (int n = 0; n < 300; n++) {
            BombTrail.Arc a = arc(r, n);
            whole(a, (a.end() - a.start()) * (0.1 + 0.9 * r.nextDouble()), (float) (0.8 + 9 * r.nextDouble() * r.nextDouble()));
        }
    }

    @Test
    void aTrailIsNeverLeftOutHoweverLittleRoomThereIs() {
        // A short flight in thick smoke, at levels no picture asks for: some of it is still there, the crater's end too.
        BombTrail.Arc a = new BombTrail.Arc(0, 0, 100, 0, 15, 45, 0, 30, 3, 5, 1);
        for (float level : new float[]{12, 16, 40, 1_000}) {
            for (double t = 0.1; t <= 3; t += 0.1) {
                boolean[] first = {false};
                assertTrue(BombTrail.lay(a, t, level, (x, y, z, size, alpha, hot, shape, frame, along, key) ->
                        first[0] |= along == 0 && alpha > 0.3) > 0);
                assertTrue(first[0], "level " + level + " at " + t);
            }
        }
    }

    @Test
    void theTrailsKeepToTheirRoomAndNoneJumps() {
        Random r = new Random(9);
        BombTrail.Arc[] arcs = new BombTrail.Arc[500];
        for (int i = 0; i < arcs.length; i++) arcs[i] = arc(r, i);
        float[] level = new float[arcs.length];
        // How much each trail hides at some places along it, a tick ago: it must not change much from one to the next.
        int places = 24;
        double[][] before = new double[arcs.length][places];
        int most = 0, jumps = 0, looked = 0;
        for (double t = 0.05; t < 30; t += 0.05) {
            BombTrail.levels(arcs, arcs.length, t, -1_434, 190, 40, 900, 3_000, level);
            Set<Long> keys = new HashSet<>();
            for (int i = 0; i < arcs.length; i++) {
                BombTrail.Arc a = arcs[i];
                double fly = a.end() - a.start();
                double[] through = new double[places];
                Arrays.fill(through, 1);
                BombTrail.lay(a, t, level[i], (x, y, z, size, alpha, hot, shape, frame, along, key) -> {
                    assertTrue(keys.add(key), "two of one key");
                    assertTrue(shape >= 0 && shape < 6 && frame >= 0 && frame < 4 && hot <= 1);
                    for (int k = 0; k < places; k++) {
                        double s = (k + 0.5) / places * fly;
                        double dx = a.x() + a.vx() * s - x, dy = a.y() + a.vy() * s - a.g() * s * s / 2 - y, dz = a.z() + a.vz() * s - z;
                        if (dx * dx + dy * dy + dz * dz <= 1.3 * size * size) through[k] *= 1 - 0.8 * Math.min(1, alpha);
                    }
                });
                for (int k = 0; k < places; k++) {
                    // Not in the first moment behind the bomb, whose own glow is there.
                    if (t - a.start() > (k + 0.5) / places * fly + 0.4) {
                        looked++;
                        if (Math.abs(through[k] - before[i][k]) > 0.45) jumps++;
                    }
                    before[i][k] = through[k];
                }
            }
            most = Math.max(most, keys.size());
        }
        assertTrue(jumps < looked / 1_000, jumps + " jumps in " + looked);
        assertTrue(most > 1_500 && most < 3_900, "puffs " + most);
    }
}
