// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.tectonics.FaultType;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which scheduled shocks a lesson holds back: nature's own, not those of a quake the teacher started. */
class HeldShocksTest {

    private static Aftershocks.Shock shock(boolean main, boolean natural) {
        return new Aftershocks.Shock(100L, 10, 20, 6.1, FaultType.TRANSFORM, 1, 0, main, natural);
    }

    @Test
    void naturesOwnAreHeldBack() {
        assertTrue(shock(true, true).heldBack(true));
        assertTrue(shock(false, true).heldBack(true));
        assertFalse(shock(false, false).heldBack(true));
        assertFalse(shock(true, true).heldBack(false));
    }

    @Test
    void theScheduleKeepsWhoseTheyAre() {
        assertEquals(shock(false, true), Aftershocks.Shock.load(shock(false, true).save()));
        // An older world's schedule does not say: its aftershocks go on as before.
        CompoundTag old = shock(false, true).save();
        old.remove("Natural");
        assertFalse(Aftershocks.Shock.load(old).natural());
    }
}
