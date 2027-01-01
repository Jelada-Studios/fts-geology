// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.network;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClientReportPacketTest {

    @Test
    void whatAGameSendsIsHeldToSaneFigures() {
        JsonObject j = new ClientReportPacket(-5, Float.NaN, -1, 1e9f, -3, 999, "plinian", "x", "none").json();
        assertEquals(0, j.get("seconds").getAsInt());
        assertEquals(0, j.get("fpsMean").getAsDouble());
        assertEquals(0, j.get("fpsLow").getAsInt());
        assertEquals(1000, j.get("cloudMs").getAsDouble());
        assertEquals(0, j.get("particles").getAsInt());
        assertEquals(128, j.get("view").getAsInt());
    }

    @Test
    void ordinaryFiguresPassAsTheyAre() {
        JsonObject j = new ClientReportPacket(60, 87.456f, 41, 2.5f, 1830, 12, "small", "ComplementaryReimagined", "none").json();
        assertEquals(60, j.get("seconds").getAsInt());
        assertEquals(87.46, j.get("fpsMean").getAsDouble(), 1e-9);
        assertEquals(41, j.get("fpsLow").getAsInt());
        assertEquals("ComplementaryReimagined", j.get("shader").getAsString());
    }
}
