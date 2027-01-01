// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RailsTest {

    @Test
    void createRailwayBlocksAreRails() {
        assertTrue(Rails.trainClass("com.simibubi.create.content.trains.track.TrackBlock"));
        assertTrue(Rails.trainClass("com.simibubi.create.content.trains.track.ITrackBlock"));
        assertTrue(Rails.trainClass("com.simibubi.create.content.trains.track.FakeTrackBlock"));
        assertTrue(Rails.trainClass("com.simibubi.create.content.trains.station.StationBlock"));
        assertTrue(Rails.trainClass("com.simibubi.create.content.trains.bogey.AbstractBogeyBlock"));
        assertTrue(Rails.trainClass("com.simibubi.create.content.trains.signal.SignalBlock"));
        assertTrue(Rails.trainClass("com.simibubi.create.content.decoration.girder.GirderBlock"));
    }

    @Test
    void otherBlocksAreNot() {
        assertFalse(Rails.trainClass(null));
        assertFalse(Rails.trainClass("net.minecraft.world.level.block.RailBlock"));
        assertFalse(Rails.trainClass("com.simibubi.create.content.kinetics.belt.BeltBlock"));
        assertFalse(Rails.trainClass("com.simibubi.create.content.decoration.palettes.ConnectedPillarBlock"));
        // An addon's own class is known only by the Create class it comes from (see Rails#isRail).
        assertFalse(Rails.trainClass("com.railwayteam.railways.content.custom_tracks.CustomTrackBlock"));
    }

    @Test
    void shakingSparesRailsOnlyWithTheOptionOn() {
        assertTrue(Rails.shakingSpares(true, true));
        assertFalse(Rails.shakingSpares(true, false));
        assertFalse(Rails.shakingSpares(false, true));
        assertFalse(Rails.shakingSpares(false, false));
    }
}
