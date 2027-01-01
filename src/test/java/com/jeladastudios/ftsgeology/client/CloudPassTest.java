// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudPassTest {

    @Test void distantHorizonsWithItsDepthTakesTheClouds() {
        assertTrue(CloudPass.own(true, true, false, false, false, true, false));
        assertTrue(CloudPass.own(true, true, false, false, false, true, true));
    }

    @Test void withoutDistantHorizonsTheGameKeepsThemWhileItCallsForThem() {
        assertFalse(CloudPass.own(true, false, false, false, false, true, true));
        assertFalse(CloudPass.own(true, false, false, false, false, false, true));
    }

    @Test void theCloudsOptionOffTheOwnPassDrawsThem() {
        // Round 382: the option off where clouds are still wanted (Distant Horizons switched it off, round 383).
        assertTrue(CloudPass.own(true, false, false, false, false, false, false));
        assertTrue(CloudPass.own(true, false, false, false, true, false, false));
    }

    @Test void cloudsWantedWhereTheOptionIsOn() {
        assertTrue(CloudPass.wanted(true, false, false));
        assertTrue(CloudPass.wanted(true, true, false));
    }

    @Test void theOptionOffByThePlayerWantsNoClouds() {
        assertFalse(CloudPass.wanted(false, false, false));
        // Distant Horizons there but not switching the option off: its clouds on say nothing then.
        assertFalse(CloudPass.wanted(false, false, true));
    }

    @Test void theOptionOffByDistantHorizonsFollowsItsCloudSetting() {
        assertTrue(CloudPass.wanted(false, true, true));
        assertFalse(CloudPass.wanted(false, true, false));
    }

    @Test void aShaderPackOrFabulousKeepsTheGamesCall() {
        assertFalse(CloudPass.own(true, true, true, false, false, true, false));
        assertFalse(CloudPass.own(true, true, false, true, false, true, false));
        assertFalse(CloudPass.own(true, false, true, false, false, false, false));
        assertFalse(CloudPass.own(true, false, false, true, false, false, false));
    }

    @Test void distantHorizonsOwnCloudsAreLeftAlone() {
        assertFalse(CloudPass.own(true, true, false, false, true, true, false));
    }

    @Test void noDepthNoOwnPass() {
        assertFalse(CloudPass.own(true, true, false, false, false, false, false));
    }

    @Test void notWhereTheCloudsAreNotWanted() {
        assertFalse(CloudPass.own(false, true, false, false, false, true, false));
        assertFalse(CloudPass.own(false, false, false, false, false, false, false));
    }

    @Test void distantHorizonsCloudsHeldOffWhereTheWeathersAreDrawn() {
        assertTrue(CloudPass.holdFarCloudsOff(true, true, false, false, true, true, false));
        assertTrue(CloudPass.holdFarCloudsOff(true, true, false, false, false, false, false));
        assertFalse(CloudPass.holdFarCloudsOff(false, true, false, false, true, true, false));
        assertFalse(CloudPass.holdFarCloudsOff(true, true, true, false, true, true, false));
        assertFalse(CloudPass.holdFarCloudsOff(true, true, false, true, true, true, false));
    }

    @Test void notHeldWhereNoCloudsAreWanted() {
        assertFalse(CloudPass.holdFarCloudsOff(true, false, false, false, true, true, false));
        assertFalse(CloudPass.holdFarCloudsOff(true, false, false, false, false, true, false));
    }

    @Test void notHeldWhereThePassCannotDrawOverItsTerrain() {
        // Round 383 (F1): no cloud shader for its far terrain, or its depth missed lately.
        assertFalse(CloudPass.holdFarCloudsOff(true, true, false, false, true, false, false));
        assertFalse(CloudPass.holdFarCloudsOff(true, true, false, false, true, true, true));
        // Without its far terrain neither matters: the pass draws with the game's own cloud shader.
        assertTrue(CloudPass.holdFarCloudsOff(true, true, false, false, false, false, true));
    }

    @Test void aMissCountsOnlyOnceItHasDrawn() {
        // Review R3: before its first frame its depth is missing as a matter of course.
        assertFalse(CloudPass.countsMiss(true, false, false));
        assertTrue(CloudPass.countsMiss(true, false, true));
        assertFalse(CloudPass.countsMiss(true, true, true));
        assertFalse(CloudPass.countsMiss(false, false, true));
    }

    @Test void backFacesAreLeftOutOnlyOutsideFancyCloudsPastTheFarPlane() {
        // Under a storm at a short render distance, and over it.
        assertTrue(CloudPass.cullsBack(true, true, 70, 309, 460));
        assertTrue(CloudPass.cullsBack(true, true, 500, 309, 460));
        // Among the clouds, and just under them.
        assertFalse(CloudPass.cullsBack(true, true, 320, 309, 460));
        assertFalse(CloudPass.cullsBack(true, true, 308.5, 309, 460));
        // At a longer render distance, with fast clouds, or with none in the mesh.
        assertFalse(CloudPass.cullsBack(false, true, 70, 309, 460));
        assertFalse(CloudPass.cullsBack(true, false, 70, 309, 460));
    }
}
