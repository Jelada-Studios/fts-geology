// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DhScreenHoldTest {

    @Test
    void knowsItsScreensByPackage() {
        assertTrue(DhScreenHold.dhName("com.seibel.distanthorizons.common.wrappers.gui.classicConfig.DhConfigScreen"));
        assertTrue(DhScreenHold.dhName("com.seibel.distanthorizons.common.wrappers.gui.MinecraftScreen"));
        assertFalse(DhScreenHold.dhName("net.minecraft.client.gui.screens.PauseScreen"));
        assertFalse(DhScreenHold.dhName("com.seibel.distanthorizonsx.Other"));
        assertFalse(DhScreenHold.dhName(null));
    }

    @Test
    void openThenClose() {
        DhScreenHold h = new DhScreenHold();
        Object dh = new Object();
        assertFalse(h.released());
        assertTrue(h.opening(dh, true));
        assertTrue(h.released());
        assertFalse(h.closing(dh));
        assertFalse(h.released());
    }

    @Test
    void otherScreensDoNotLetGo() {
        DhScreenHold h = new DhScreenHold();
        Object pause = new Object();
        assertFalse(h.opening(pause, false));
        assertFalse(h.closing(pause));
        assertFalse(h.opening(null, true));
    }

    @Test
    void pageToPageStaysLetGoEitherOrder() {
        Object a = new Object(), b = new Object();
        // Opening told first, then the old page's closing.
        DhScreenHold h = new DhScreenHold();
        h.opening(a, true);
        assertTrue(h.opening(b, true));
        assertTrue(h.closing(a));
        assertFalse(h.closing(b));
        // Closing told first.
        DhScreenHold k = new DhScreenHold();
        k.opening(a, true);
        assertFalse(k.closing(a));
        assertTrue(k.opening(b, true));
        assertTrue(k.released());
    }

    @Test
    void leavingForAnotherModsScreenHoldsAgain() {
        DhScreenHold h = new DhScreenHold();
        Object dh = new Object(), pause = new Object();
        h.opening(dh, true);
        assertFalse(h.opening(pause, false));
        assertFalse(h.closing(dh));
    }
}
