// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Snow beside a lava flow (round 385): snow on the ground and snow that is the ground. */
class LavaSnowMeltTest {

    @Test
    void snowOnTheGroundMeltsAtTheLavasLevels() {
        assertTrue(LavaHeat.snowMelts(0, true, false));
        assertTrue(LavaHeat.snowMelts(2, true, true));
        assertFalse(LavaHeat.snowMelts(-1, true, true));
    }

    @Test
    void snowThatIsTheGroundMeltsWhereItsTopIsOpen() {
        assertTrue(LavaHeat.snowMelts(0, false, true));
        assertTrue(LavaHeat.snowMelts(1, false, true));
        // The snowfield level with the lava's ground: no moat round the flow.
        assertFalse(LavaHeat.snowMelts(-1, false, true));
        // Under more snow or rock: left, the snowfield is never hollowed out.
        assertFalse(LavaHeat.snowMelts(0, false, false));
    }

    @Test
    void groundSnowMeltsDownToAboutTheLavasFoot() {
        int foot = 64;
        // A riser two blocks over the foot melts down block by block...
        assertTrue(LavaHeat.snowMeltsOn(66, foot));
        assertTrue(LavaHeat.snowMeltsOn(65, foot));
        // ...to the lava's own foot and no deeper.
        assertFalse(LavaHeat.snowMeltsOn(64, foot));
        assertFalse(LavaHeat.snowMeltsOn(63, foot));
        assertFalse(LavaHeat.snowMeltsOn(60, foot));
    }

    @Test
    void eachLayerGoesInTurn() {
        int layers = 8, steps = 0;
        while (layers > 0) {
            layers = LavaHeat.snowAfter(layers);
            steps++;
        }
        assertEquals(8, steps);
    }
}
