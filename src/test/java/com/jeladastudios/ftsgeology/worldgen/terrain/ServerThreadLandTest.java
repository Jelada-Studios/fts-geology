// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.worldgen.relief.Lowland;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround;
import com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.Role;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The landforms asked for on the server's thread (LOOSE_BORDERS): no swamp or plain that is not there, no tile built, and
 * nothing left in the tables the chunks read.
 */
class ServerThreadLandTest {

    private static final long SEED = 12345L;
    /** Country with swamps in it, and a filled hollow with a plain in it. */
    private static final int X = 5000, Z = -3400, PLAIN_X = -12500, PLAIN_Z = 12300, STEP = 90, SIDE = 45;

    @BeforeAll
    static void boot() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
    }

    @BeforeEach
    void open() {
        WorldgenRevision.setForTests(WorldgenRevision.LOOSE_BORDERS);
        Relief.open(SEED, Relief.widen(GeologyParams.defaults().scaled(2.5)));
        TerrainCache.clear();
    }

    @AfterEach
    void close() {
        ServerThreadGround.standInForTests(null);
        Relief.close();
        TerrainCache.clear();
        WorldgenRevision.setForTests(WorldgenRevision.CURRENT);
    }

    /** What is told of a stretch of country: its role, whether a swamp can lie there, and whether it is open country. */
    private static String[] told() {
        return told(X, Z);
    }

    private static String[] told(int x0, int z0) {
        String[] t = new String[SIDE * SIDE];
        for (int i = 0; i < SIDE; i++) {
            for (int j = 0; j < SIDE; j++) {
                int x = x0 + i * STEP, z = z0 + j * STEP;
                t[i * SIDE + j] = TerrainCache.role(SEED, Relief.params(), x, z) + (Lowland.wet(x, z) ? " wet" : "") + (Lowland.open(x, z) ? " open" : "");
            }
        }
        return t;
    }

    private static int count(String[] told, String what) {
        int n = 0;
        for (String s : told) if (s.contains(what)) n++;
        return n;
    }

    @Test
    void aPassingQuestionIsToldOfNoSwampAndNoPlain() {
        ServerThreadGround.standInForTests(Thread.currentThread());
        long built = ReliefGround.computed();
        String[] passing = told();
        assertEquals(0, count(passing, "wet"));
        assertEquals(0, count(told(PLAIN_X, PLAIN_Z), Role.ALLUVIAL_PLAIN.name()));
        assertEquals(built, ReliefGround.computed());
        ServerThreadGround.standInForTests(null);
        String[] after = told();
        assertTrue(count(after, "wet") > 20, "wet " + count(after, "wet"));
        int plain = count(told(PLAIN_X, PLAIN_Z), Role.ALLUVIAL_PLAIN.name());
        assertTrue(plain > 20, "plain " + plain);
        open();
        assertEquals(List.of(told()), List.of(after));
    }

    @Test
    void aSearchLeavesNothingToTheChunks() {
        String[] chunks = told();
        open();
        ServerThreadGround.standInForTests(Thread.currentThread());
        long built = ReliefGround.computed();
        ServerThreadGround.enterExact();
        String[] search;
        try {
            search = told();
            assertEquals(List.of(search), List.of(told()));
        } finally {
            ServerThreadGround.exitExact();
        }
        assertEquals(built, ReliefGround.computed());
        int same = 0;
        for (int i = 0; i < search.length; i++) if (search[i].equals(chunks[i])) same++;
        assertTrue(same > 0.95 * search.length, same + " of " + search.length);
        ServerThreadGround.standInForTests(null);
        assertEquals(List.of(chunks), List.of(told()));
    }

    @Test
    void noNeighbourTileIsBuiltForAPassingQuestion() {
        String[] chunks = told();
        open();
        // One tile alone is there, those round it are not.
        ReliefGround.tileAt(X, Z);
        ServerThreadGround.standInForTests(Thread.currentThread());
        long built = ReliefGround.computed();
        int x0 = X >> 8 << 8, z0 = Z >> 8 << 8;
        for (int x = x0; x < x0 + 256; x += 12) {
            for (int z = z0; z < z0 + 256; z += 12) {
                Lowland.wet(x, z);
                Lowland.open(x, z);
                TerrainCache.role(SEED, Relief.params(), x, z);
            }
        }
        assertEquals(built, ReliefGround.computed());
        ServerThreadGround.standInForTests(null);
        assertEquals(List.of(chunks), List.of(told()));
    }
}
