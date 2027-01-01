// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.util.ColumnCache;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyRoles.Role;

/**
 * What the terrain has already worked out about a four-block cell: the plate under it with its two nearest boundaries,
 * and the role it plays. The density functions and the biome source ask from every generator thread at once, and for
 * the same cell over and over - each column of a chunk asks for the cell it sits in, and the biome source asks again
 * for every level. Kept in {@link ColumnCache}s, for the seed they were worked out for.
 */
public final class TerrainCache {

    private TerrainCache() {}

    private static final ColumnCache<TectonicMap.Edges> PLATES = new ColumnCache<>(16);
    private static final ColumnCache<Role> ROLES = new ColumnCache<>(16);
    /** What searches on the server's thread were told of the relief world's landforms: near the chunks' roles, not always them. */
    private static final ColumnCache<Role> SEARCHED = new ColumnCache<>(12);
    private static volatile long forSeed;

    /** The plate against its nearest boundary and the next nearest. */
    public static TectonicMap.Edges edges(long seed, GeologyParams params, int x, int z) {
        checkSeed(seed);
        long key = ColumnCache.key(x >> 2, z >> 2);
        TectonicMap.Edges hit = PLATES.get(key);
        if (hit != null) return hit;
        TectonicMap.Edges e = TectonicMap.sampleSeededEdges(seed, (x & ~3) + 2, (z & ~3) + 2, params);
        PLATES.put(key, e);
        return e;
    }

    /** The role at a cell, worked out once; {@code decide} is the rule itself. See {@link GeologyRoles}. */
    static Role role(long seed, GeologyParams params, int x, int z) {
        checkSeed(seed);
        long key = ColumnCache.key(x >> 2, z >> 2);
        Role hit = ROLES.get(key);
        if (hit != null) return hit;
        boolean searching = WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS)
                && com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.searching();
        if (searching && (hit = SEARCHED.get(key)) != null) return hit;
        int mark = com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.mark();
        Role r = GeologyRoles.decide(seed, params, (x & ~3) + 2, (z & ~3) + 2);
        // Told from less than the finished ground (LOOSE_BORDERS, ServerThreadGround), it is not what a chunk there will
        // read, even where the ground's tile has been built meanwhile.
        if (!WorldgenRevision.has(WorldgenRevision.LOOSE_BORDERS)
                || com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.sure(mark)) ROLES.put(key, r);
        else if (searching) SEARCHED.put(key, r);
        return r;
    }

    private static void checkSeed(long seed) {
        if (seed == forSeed) return;
        clear();
        forSeed = seed;
    }

    public static void clear() {
        PLATES.clear();
        ROLES.clear();
        SEARCHED.clear();
    }
}
