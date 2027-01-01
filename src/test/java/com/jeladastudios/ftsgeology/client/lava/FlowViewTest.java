// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.volcano.lava.FieldTrack;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The client's store of a flow: a message works out the edge figures again only for the tiles it touched and those
 * round them, and gives the same figures as working out the whole flow; a tile left with nothing in it is let go.
 */
class FlowViewTest {

    /** Sets a column's newest top and arrival. */
    private static void col(FlowView v, int x, int z, int top, int arrive) {
        FlowView.Tile t = v.tile(x, z, true);
        t.next.set((z & 15) << 4 | (x & 15), (short) top, 16, 0, 0, arrive, 0);
    }

    private static void assertSame(FlowView a, FlowView b) {
        assertEquals(b.tiles.size(), a.tiles.size());
        for (FlowView.Tile tb : b.tiles.values()) {
            FlowView.Tile ta = a.tiles.get(FlowView.key(tb.tx, tb.tz));
            assertNotNull(ta, "tile " + tb.tx + "," + tb.tz);
            assertArrayEquals(tb.lo, ta.lo, "lo of " + tb.tx + "," + tb.tz);
            assertArrayEquals(tb.hi, ta.hi, "hi of " + tb.tx + "," + tb.tz);
            assertArrayEquals(tb.last, ta.last, "last of " + tb.tx + "," + tb.tz);
        }
    }

    /**
     * Twenty snapshots on a six by six tile flow, each changing a few columns at random (some across a tile's edge,
     * some in a tile just made), one store working out only what was touched and one the whole flow: the same figures.
     */
    @Test
    void touchedTilesGiveTheSameFiguresAsTheWholeFlow() {
        Random rnd = new Random(306);
        FlowView part = new FlowView(1, 0, 64, false), whole = new FlowView(1, 0, 64, false);
        for (int x = 0; x < 96; x++) {
            for (int z = 0; z < 96; z++) {
                if (rnd.nextInt(3) == 0) continue;
                int a = rnd.nextInt(2000);
                col(part, x, z, 16, a);
                col(whole, x, z, 16, a);
            }
        }
        part.endSnapshot();
        whole.endSnapshot();
        for (int s = 0; s < 20; s++) {
            part.beginSnapshot(5L * (s + 1), 5);
            whole.beginSnapshot(5L * (s + 1), 5);
            LongOpenHashSet touched = new LongOpenHashSet();
            for (int n = 0; n < 12; n++) {
                // Mostly on tile edges, where a change reaches the next tile; now and then just past the old flow.
                int x = rnd.nextInt(6) * 16 + (rnd.nextBoolean() ? 0 : 15), z = rnd.nextInt(112);
                boolean gone = rnd.nextInt(4) == 0;
                int a = rnd.nextInt(2000);
                if (gone) {
                    FlowView.Tile tp = part.tile(x, z, false);
                    if (tp == null) continue;
                    tp.next.set((z & 15) << 4 | (x & 15), FlowView.ABSENT, 0, 0, 0, FlowView.NOT_EXPECTED, 0);
                    whole.tile(x, z, false).next.set((z & 15) << 4 | (x & 15), FlowView.ABSENT, 0, 0, 0,
                            FlowView.NOT_EXPECTED, 0);
                } else {
                    col(part, x, z, 20, a);
                    col(whole, x, z, 20, a);
                }
                touched.add(FlowView.key(x >> 4, z >> 4));
            }
            part.endSnapshot(touched);
            whole.endSnapshot();
            assertSame(part, whole);
        }
    }

    @Test
    void aroundHoldsTheTileAndItsEightNeighbours() {
        LongOpenHashSet one = new LongOpenHashSet();
        one.add(FlowView.key(-1, 4));
        LongOpenHashSet near = FlowView.around(one);
        assertEquals(9, near.size());
        for (int dz = -1; dz <= 1; dz++) {
            for (int dx = -1; dx <= 1; dx++) assertTrue(near.contains(FlowView.key(-1 + dx, 4 + dz)));
        }
        one.add(FlowView.key(0, 4));
        assertEquals(12, FlowView.around(one).size());
    }

    /**
     * Two tiles sent by the server, then every column of one of them leaves the field: the client lets that tile go
     * (it no longer holds every tile the flow has ever crossed), and its figures still agree with a whole-flow pass.
     */
    @Test
    void aTileLeftEmptyIsLetGo() {
        FieldTrack track = new FieldTrack(7, 0, 0, 64);
        track.begin();
        for (int x = 0; x < 32; x++) {
            for (int z = 0; z < 4; z++) track.put(x, z, (short) 16, 16, 0, 0, 100 + x, 0);
        }
        FlowView v = new FlowView(7, 0, 64, false);
        ClientLavaFlows.apply(v, track.delta(5, 5, 0));
        assertEquals(2, v.tiles.size());
        track.begin();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 4; z++) track.put(x, z, (short) 16, 16, 0, 0, 100 + x, 0);
        }
        ClientLavaFlows.apply(v, track.delta(10, 5, 0));
        assertEquals(1, v.tiles.size());
        assertNotNull(v.tiles.get(FlowView.key(0, 0)));
        assertNull(v.tiles.get(FlowView.key(1, 0)));
        // The column at the old seam now has no lava east of it: its figures are as a whole pass gives them.
        FlowView.Tile t = v.tiles.get(FlowView.key(0, 0));
        double hi = t.hi[15], lo = t.lo[15], last = t.last[15];
        v.endSnapshot();
        assertEquals(hi, t.hi[15]);
        assertEquals(lo, t.lo[15]);
        assertEquals(last, t.last[15]);
    }
}
