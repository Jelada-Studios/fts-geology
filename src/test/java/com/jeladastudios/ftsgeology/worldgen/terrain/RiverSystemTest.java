// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.Kind;
import org.junit.jupiter.api.Test;

/** Whose rivers a new world gets: Dynamic Waters' only where Dynamic Waters is there, in a world of the older types. */
class RiverSystemTest {

    @Test
    void dynamicWatersComesOnlyFromTheModBeingThere() {
        assertEquals(Kind.DYNAMIC_WATERS, RiverSystem.pick(false, true, false, null, null));
        assertEquals(Kind.DYNAMIC_WATERS, RiverSystem.pick(false, true, true, Kind.OURS, Kind.STREAMS));
    }

    @Test
    void askedForWithoutTheModAWorldKeepsItsWater() {
        // Without Streams: the mod's own, whatever the screen or the config says.
        assertEquals(Kind.OURS, RiverSystem.pick(false, false, false, Kind.DYNAMIC_WATERS, Kind.DYNAMIC_WATERS));
        assertEquals(Kind.OURS, RiverSystem.pick(true, false, false, null, Kind.DYNAMIC_WATERS));
        // With Streams: Streams' streams round the mod's rivers, the default.
        assertEquals(Kind.STREAMS, RiverSystem.pick(false, false, true, null, Kind.DYNAMIC_WATERS));
        assertEquals(Kind.STREAMS, RiverSystem.pick(false, false, true, Kind.DYNAMIC_WATERS, Kind.OURS));
        assertEquals(Kind.STREAMS, RiverSystem.pick(true, false, true, null, null));
    }

    @Test
    void reliefWorldsNeverGetDynamicWaters() {
        // The caller does not count Dynamic Waters in a relief world; asked anyway, the relief world keeps its rivers.
        assertEquals(Kind.OURS, RiverSystem.pick(true, true, false, null, null));
        assertEquals(Kind.STREAMS, RiverSystem.pick(true, true, true, null, Kind.DYNAMIC_WATERS));
        assertEquals(Kind.OURS, RiverSystem.pick(true, true, true, Kind.OURS, Kind.STREAMS));
    }

    @Test
    void streamsChoicesAsBefore() {
        assertEquals(Kind.OURS, RiverSystem.pick(false, false, true, Kind.OURS, Kind.STREAMS));
        assertEquals(Kind.STREAMS, RiverSystem.pick(false, false, true, Kind.STREAMS, Kind.OURS));
        assertEquals(Kind.OURS, RiverSystem.pick(false, false, true, null, Kind.OURS));
        assertEquals(Kind.STREAMS, RiverSystem.pick(false, false, true, null, Kind.STREAMS));
    }
}
