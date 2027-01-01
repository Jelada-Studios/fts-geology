// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.network.CurrentFieldPacket;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.DoubleBinaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/** The current's field as it goes to the clients, and the client's and the server's reading of it against each other. */
class CurrentFieldTest {

    /** Hills some hundreds of blocks across, a ridge high enough to hold the dense base back, and steep small valleys. */
    private static final DoubleBinaryOperator LAND = (x, z) -> 120 + 45 * Math.sin(x / 260.0) * Math.cos(z / 190.0)
            + 150 * Math.exp(-Math.pow((x - 700) / 60, 2)) - 25 * Math.exp(-Math.pow((z - 90) / 18, 2));

    private static CurrentRunout.Field field(double space) {
        return CurrentRunout.build(1000.5, -700.5, 0.4, space, 63, (x, z) -> LAND.applyAsDouble(x - 1000.5, z + 700.5));
    }

    private static CurrentRunout.Field sent(CurrentRunout.Field f, double space) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CurrentFieldPacket.encode(CurrentFieldPacket.of(42, space, f), buf);
        // Far under the megabyte a packet to a client may hold.
        assertTrue(buf.readableBytes() < 80_000, "bytes " + buf.readableBytes());
        CurrentFieldPacket got = CurrentFieldPacket.decode(buf);
        assertEquals(0, buf.readableBytes());
        assertEquals(42, got.seed());
        assertEquals(space, got.full());
        return got.field();
    }

    @Test
    void theFieldComesThroughThePacketAsItWas() {
        for (double space : new double[] {1, 0.35}) {
            CurrentRunout.Field f = field(space), g = sent(f, space);
            for (double a = 0; a < 6.2; a += 0.1) {
                for (double r = 20; r < 5_500 * space; r += 37) {
                    double x = f.ox + r * Math.cos(a), z = f.oz + r * Math.sin(a);
                    assertEquals(f.arrive(x, z), g.arrive(x, z), 0.51 / CurrentFieldPacket.STEPS, x + " " + z);
                }
            }
        }
    }

    @Test
    void noFieldIsToldAsNone() {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        CurrentFieldPacket.encode(CurrentFieldPacket.of(7, 1, null), buf);
        CurrentFieldPacket got = CurrentFieldPacket.decode(buf);
        assertEquals(7, got.seed());
        assertNull(got.field());
    }

    /** The heights of a lattice {@code side} a side whose first point is at a block. */
    private static double[] heights(int x0, int z0, int side) {
        double[] h = new double[side * side];
        for (int i = 0; i < side; i++) {
            for (int j = 0; j < side; j++) {
                h[i * side + j] = Math.floor(LAND.applyAsDouble(x0 + i * CurrentRunout.LATTICE, z0 + j * CurrentRunout.LATTICE));
            }
        }
        return h;
    }

    @Test
    void serverAndClientGiveAColumnTheSameTime() {
        double space = 0.35;
        CurrentRunout.Field server = field(space), client = sent(server, space);
        // The client's lattice round a viewer, the server's round each chunk.
        int side = 128, first = -64;
        float[] seen = CurrentRunout.factors(heights(first * 8, first * 8, side), side);
        int small = 2 * CurrentRunout.AROUND / CurrentRunout.LATTICE + 3;
        double most = 0;
        for (int cx = -12; cx <= 12; cx += 3) {
            for (int cz = -12; cz <= 12; cz += 3) {
                float[] own = CurrentRunout.factors(heights(cx * 16 - CurrentRunout.AROUND, cz * 16 - CurrentRunout.AROUND, small), small);
                for (int dx = 0; dx < 16; dx += 3) {
                    for (int dz = 0; dz < 16; dz += 3) {
                        int x = cx * 16 + dx, z = cz * 16 + dz;
                        double a = server.arrive(1000.5 + x, -700.5 + z) * CurrentRunout.between(own, small,
                                (dx + CurrentRunout.AROUND) / 8.0, (dz + CurrentRunout.AROUND) / 8.0);
                        double b = client.arrive(1000.5 + x, -700.5 + z) * CurrentRunout.between(seen, side,
                                x / 8.0 - first, z / 8.0 - first);
                        most = Math.max(most, Math.abs(a - b));
                    }
                }
            }
        }
        // Under a thousandth of the reach: two blocks of a Plinian current's nineteen hundred.
        assertTrue(most < 0.001, "apart by " + most);
    }

    @Test
    void theTouchFollowsTheCloudAndTakesAllItsGroundAtTheEnd() {
        for (double grown = 0.02; grown < 0.9; grown += 0.05) {
            // What is just touched stands LAG inside the drawn front.
            double drawn = 1 / (1 + CurrentRunout.lag(grown));
            assertEquals(1 - CurrentRunout.LAG, drawn, 0.003);
        }
        assertEquals(0, CurrentRunout.lag(1), 1e-9);
        // It never goes back as the front grows.
        double before = Double.MAX_VALUE;
        for (double grown = 0.05; grown <= 1.0001; grown += 0.005) {
            double now = (1 + CurrentRunout.lag(grown)) / grown;
            assertTrue(now < before, "at " + grown);
            before = now;
        }
    }

    @Test
    void valleysAreReachedSoonerAndRidgesLater() {
        int side = 15;
        double[] h = new double[side * side];
        for (int i = 0; i < side; i++) for (int j = 0; j < side; j++) h[i * side + j] = 100;
        assertEquals(1, CurrentRunout.factors(h, side)[7 * side + 7], 1e-6);
        for (int i = 0; i < side; i++) for (int j = 6; j <= 8; j++) h[i * side + j] = 60;
        assertEquals(1 - CurrentRunout.VALLEY, CurrentRunout.factors(h, side)[7 * side + 7], 1e-6);
        for (int i = 0; i < side; i++) for (int j = 6; j <= 8; j++) h[i * side + j] = 140;
        assertEquals(1 + CurrentRunout.RIDGE, CurrentRunout.factors(h, side)[7 * side + 7], 1e-6);
        // Nothing known: neither.
        java.util.Arrays.fill(h, Double.NaN);
        assertEquals(1, CurrentRunout.factors(h, side)[7 * side + 7], 1e-6);
    }

    @Test
    void theBoxHoldsAllTheGroundReached() {
        CurrentRunout.Field f = field(1);
        for (double level : new double[] {0.1, 0.35, 0.7, 1.0, 1.13}) {
            double out = f.out(level);
            for (int j = 0; j < f.nv; j++) {
                for (int i = 0; i < f.nu; i++) {
                    if (f.arriveAt(i, j) > level) continue;
                    assertTrue(Math.hypot((i - (f.nu - 1) / 2.0) * f.cell, (j - (f.nv - 1) / 2.0) * f.cell) <= out);
                }
            }
            assertTrue(out < 9_000);
        }
    }

    @Test
    void aPlaceOverTheLandIsReadForTheEllipse() {
        CalderaSight.Current ellipse = new CalderaSight.Current(5_500, 3_000, 1, 1, 0, (x, z) -> 0);
        CalderaSight.Current west = new CalderaSight.Current(5_500, 3_000, 1, 1, 0, (x, z) -> 0, -200, true,
                (x, z) -> x < 0 ? 0.6 : 1.5);
        assertTrue(CalderaSight.inCurrent(3_000, 10, 0, ellipse, 1_000) > 0);
        assertTrue(CalderaSight.inCurrent(3_000, 10, 0, west, 1_000) < 0);
        assertTrue(CalderaSight.inCurrent(-3_000, 10, 0, west, 1_000) > 0);
    }

    /** The arrival's rise against the ellipse's along its short way: as many times as steep, within bounds. */
    @Test
    void aFrontHeldBackIsSteep() {
        int nu = 41, nv = 31;
        for (double times : new double[] {1, 3, 50}) {
            float[] arrive = new float[nu * nv];
            for (int j = 0; j < nv; j++) for (int i = 0; i < nu; i++) arrive[j * nu + i] = (float) (0.2 + Math.abs(j - 15) * times * 0.02);
            CurrentRunout.Field f = CurrentRunout.Field.arrivals(nu, nv, 20, 0, 0, 0, arrive);
            assertEquals(Math.min(6, times), f.steep(20, times > 5 ? 16 : 18, 1_000), 0.01);
            assertTrue(f.steep(0, 0, 1_000) >= 1);
        }
    }

    /** The shader turns the lattice's bytes back into shares by the rule's own numbers. */
    @Test
    void theShaderReadsTheSharesByTheRulesNumbers() throws IOException {
        String s = Files.readString(Path.of("src/main/resources/assets/fts_geology/shaders/core/caldera_cloud.fsh"),
                StandardCharsets.US_ASCII);
        String want = String.format(java.util.Locale.ROOT, "(%.2f + %.2f * textureLod(CurrentDips", 1 - CurrentRunout.VALLEY,
                CurrentRunout.VALLEY + CurrentRunout.RIDGE);
        assertTrue(s.contains(want), want);
    }
}
