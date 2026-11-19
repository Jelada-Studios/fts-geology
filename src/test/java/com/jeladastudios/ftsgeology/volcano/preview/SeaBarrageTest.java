package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.volcano.BombFlight;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SeaBarrageTest {

    @Test
    void throwLandsOnItsMark() {
        double[] v = SeaBarrage.throwFor(0, 180, 0, 900, 63, -400, 120);
        BombFlight f = new BombFlight(0, 180, 0, v[0], v[1], v[2]);
        for (int i = 0; i < 120; i++) f.step();
        assertEquals(900, f.x(), 1e-6);
        assertEquals(63, f.y(), 1e-6);
        assertEquals(-400, f.z(), 1e-6);
        assertTrue(f.vy() < 0, "coming down when it lands");
    }

    @Test
    void neverOnThePlayer() {
        SeaBarrage.Track t = new SeaBarrage.Track();
        t.x = 100;
        t.z = 50;
        t.vx = 0.3;
        t.vz = -0.1;
        for (int i = 0; i < 400; i++) {
            double a = (i % 20) / 19.0, b = (i / 20) / 19.0;
            double[] s = SeaBarrage.target(t, 100, (i % 2) * 0.9, a, b, i % 3 == 0 ? SeaBarrage.GRAZE : SeaBarrage.LEAST);
            double cx = t.x + t.vx * 100, cz = t.z + t.vz * 100;
            double off = Math.hypot(s[0] - cx, s[1] - cz);
            assertTrue(off >= (i % 3 == 0 ? SeaBarrage.GRAZE : SeaBarrage.LEAST) - 1e-9, "too near: " + off);
            assertTrue(off <= SeaBarrage.LEAST + 2 + Math.max(SeaBarrage.AHEAD, SeaBarrage.BESIDE) + 10, "too far: " + off);
        }
        // Standing still: still never on them.
        t.vx = 0;
        t.vz = 0;
        double[] s = SeaBarrage.target(t, 100, 0.7, 0.3, 0.5, SeaBarrage.LEAST);
        assertTrue(Math.hypot(s[0] - t.x, s[1] - t.z) >= SeaBarrage.LEAST - 1e-9);
    }

    @Test
    void someLandOnThem() {
        SeaBarrage.Track t = new SeaBarrage.Track();
        t.x = -40;
        t.z = 300;
        t.vx = -0.5;
        t.vz = 0.2;
        for (int i = 0; i < 100; i++) {
            double[] s = SeaBarrage.onThem(t, 120, i / 100.0, (i * 7 % 100) / 100.0);
            double off = Math.hypot(s[0] - (t.x + t.vx * 120), s[1] - (t.z + t.vz * 120));
            assertTrue(off <= SeaBarrage.ON_THEM + 1e-9, "off their place: " + off);
        }
    }
}
