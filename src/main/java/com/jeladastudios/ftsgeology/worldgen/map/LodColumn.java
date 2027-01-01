// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import com.jeladastudios.ftsgeology.compat.dh.DhSkyLight;

/**
 * One column of the far view as the terrain map draws it: the ground's top, the soil and the surface block on it, any
 * water over it, frozen over or open, and a forest's canopy, worked out from a {@link MapTile} alone. Kept apart from the Distant Horizons
 * generator, which names that mod's classes, so that the generator and the server's own comparison with the real
 * chunks ({@code /geology debug lodcmp}) read the very same column, and so that a test can build one on a tile made by
 * hand.
 *
 * <p>The object is filled again for every column asked about ({@link #read}) and hands its blocks out as spans from the
 * bottom of the world up ({@link #spans}), so a request of thousands of columns makes no garbage. It is not shared
 * between threads: each request has its own.</p>
 */
public final class LodColumn {

    /** The canopy over a forest: how high over the ground it starts and how thick it is. */
    public static final int CANOPY_FROM = 4, CANOPY_THICK = 4;
    /** Full sky light. */
    public static final int SKY = 15;
    public static final String AIR = "minecraft:air", STONE = "minecraft:stone", WATER = "minecraft:water";
    /** The liquid a tile names for still water frozen over: water under a lid of ice at its top. */
    public static final String ICE = "minecraft:ice";

    /** Where each span of a column goes: its blocks from {@code from} up to {@code to}, exclusive, and its sky light. */
    public interface Sink {
        void span(int from, int to, String block, int sky);
    }

    private final int minY, maxY;
    /** The relief world's half steps, scree and boulders, where the world lays them and the ground is read between samples. */
    private LodRubble rubble;
    private final LodRubble.Shown shown = new LodRubble.Shown();

    /** The map sample the column was read from. */
    public int sample;
    /** The ground as the map has it at the column, fractional, and the top block of the ground. */
    public double ground;
    public int top;
    /** Whether the column is a volcanic neck's: its own rock all the way down, not stone under a little soil. */
    public boolean rock;
    /** Whether water stands over the ground, and its top, exclusive (the block over the ground where dry). */
    public boolean wet;
    public int waterTop;
    /** The blocks: the surface on top of the ground, the soil under it, the liquid over it, any canopy (null if none). */
    public String surface, soil, liquid, leaves, biome;
    /** Where any canopy starts and ends, exclusive: a big tree's own heights, a forest's usual ones over the ground. */
    private int leavesFrom, leavesTo;

    public LodColumn(int minY, int maxY) {
        this.minY = minY;
        this.maxY = maxY;
    }

    /**
     * Draws the relief world's half steps, scree and boulders ({@link LodRubble}) on the columns read between samples
     * from here on; null for none, as in a world that lays none.
     */
    public LodColumn rubble(LodRubble rubble) {
        this.rubble = rubble;
        return this;
    }

    /**
     * Reads the column at {@code x, z} off its tile. {@code smooth}: the ground read between the four samples round
     * the column, as the far view does at its finest details; otherwise the nearest sample's, as it does further off.
     */
    public LodColumn read(MapTile tile, int x, int z, boolean smooth) {
        return read(tile, x, z, smooth, 1);
    }

    /** The same for a column that stands for {@code step} blocks a side: a stream too narrow for it is left out ({@link LodRiver#seen}). */
    public LodColumn read(MapTile tile, int x, int z, boolean smooth, int step) {
        int k = tile.sampleAt(x, z);
        sample = k;
        // With the rubble the ground comes from its square, worked out row by row: the same value, read once.
        ground = !smooth ? tile.ground(k) : rubble != null ? rubble.ground(x, z) : tile.groundAt(x, z);
        top = clamp((int) Math.floor(ground));
        float water = tile.water(k);
        wet = !Float.isNaN(water) && water > top + 1;
        waterTop = wet ? clamp((int) water) : top + 1;
        surface = tile.surface(k, top);
        soil = tile.soil(k);
        rock = tile.rock(k);
        liquid = tile.liquid(k);
        biome = tile.biome(k);
        leaves = wet ? null : tile.cover(k);
        int crown = k;
        if (smooth) {
            boolean byRiver = river(tile, x, z, step);
            if (!wet && tile.driestAt(x, z) >= 0 && !Float.isNaN(tile.water(k))) crown = tile.driestAt(x, z);
            if (!byRiver && !wet) shore(tile, x, z);
            if (!byRiver && !wet && !Float.isNaN(tile.water(k))) bank(tile, x, z);
            if (rubble != null && !wet && !byRiver && biome != null && biome.endsWith("swamp") && rubble.pool(x, z, top)) pool();
            if (rubble != null && !wet) rubble(tile, x, z, byRiver);
        } else if (step > 1) {
            coarseRiver(tile, k, step);
        }
        if (leaves != null) {
            boolean own = tile.crowned(crown);
            int lift = own ? 0 : crownLift(tile, crown);
            leavesFrom = clamp(own ? Math.max(tile.crownFrom(crown), top + 1) : top + 1 + CANOPY_FROM + lift);
            leavesTo = clamp(own ? tile.crownTop(crown, x, z, step) : top + 1 + CANOPY_FROM + CANOPY_THICK + lift);
            if (leavesTo <= leavesFrom) leaves = null;
        }
        return this;
    }

    /**
     * How much higher or lower than the usual one the crown over a sample stands, in blocks: by its place alone, so each
     * column under one crown says the same. All of one height, a forest far off was a flat green sheet over the land,
     * where the trees of a real one stand from three blocks to ten over it.
     */
    static int crownLift(MapTile tile, int k) {
        int h = (tile.tx * 0x1F1F1F1F ^ tile.tz * 0x3C6EF372) + k * 0x9E3779B1;
        h = (h ^ h >>> 15) * 0x2C1B3C6D;
        return ((h ^ h >>> 13) >>> 8) % 6 - 3;
    }

    /** A swamp's pool on a dry column: its top block water over mud, under whatever tree leans over it. */
    private void pool() {
        wet = true;
        waterTop = top + 1;
        top = clamp(top - 1);
        ground = top + 0.5;
        surface = soil = "minecraft:mud";
        liquid = WATER;
    }

    /**
     * The rubble on a dry column: the scree's surface in place of the map's, a boulder over the ground, or a half
     * step's slab a block over it, drawn as the block it is. Distant Horizons draws a slab of a real chunk a whole block
     * high, in its colour; so it is drawn here. The water a step is not laid beside is the samples' round the column,
     * and by a river ({@code byRiver}) the river's read between them.
     */
    private void rubble(MapTile tile, int x, int z, boolean byRiver) {
        // On a volcano's cone, its apron or a neck the chunks lay none: they lay it on the ground buried under it. On the
        // flank of a large cone they lay the half steps alone, by the flank's own height (OWNER_420).
        boolean flank = tile.flankRound(x, z);
        if (!flank && tile.raisedRound(x, z)) return;
        int corner = tile.cornerAt(x, z);
        double water = Double.NaN;
        for (int q = 0; q < 4; q++) {
            float w = tile.water(corner + (q & 1) * MapTile.N + (q >> 1));
            if (!Float.isNaN(w) && (Double.isNaN(water) || w > water)) water = w;
        }
        if (byRiver) {
            double river = Math.floor(tile.riverWaterAt(x, z)) + 1;
            if (Double.isNaN(water) || river > water) water = river;
        }
        if (!(flank ? rubble.step(x, z, top, surface, water, shown) : rubble.lay(x, z, top, surface, soil, water, shown))) return;
        if (shown.top != top) {
            top = clamp(shown.top);
            ground = top + 0.5;
            waterTop = top + 1;
        }
        surface = shown.surface;
        soil = shown.soil;
    }

    /**
     * Water decided column by column by a river, where the ground is read between samples and all four samples round the
     * column lie by one: wet where the channel's floor, worked out from what is read between them, holds the water read between them, as the river's
     * own water fill decides it (LodRiver), and dry where it does not, whatever the nearest sample says. The bed is taken
     * down to the floor there. False where the four do not all lie by a river: the sea's and the lakes' water is the
     * {@link #shore} rule's.
     *
     * <p>The shore rule alone read a river's water as flat round a column: in the mountains, where a river falls a block or
     * two between samples, the bank beside a sample upstream came out wet (round 333).</p>
     */
    private boolean river(MapTile tile, int x, int z, int step) {
        double edge = tile.riverEdgeAt(x, z), bed = tile.riverBedAt(x, z), water = tile.riverWaterAt(x, z);
        if (Double.isNaN(edge) || Double.isNaN(bed) || Double.isNaN(water)) return false;
        // Between two banks closer than the samples lie apart, by its middle: the edge read between them stands on the banks.
        if (edge < LodRiver.NARROW) {
            double crossing = tile.riverCrossingAt(x, z);
            if (crossing < edge) edge = crossing;
        }
        if (step > 1 && LodRiver.near(edge, bed, water, step)) edge = LodRiver.seen(edge, tile.riverHalf(tile.sampleAt(x, z)), bed, water, step);
        double floor = LodRiver.floor(bed, edge);
        if (LodRiver.holds(floor, water)) {
            waterTop = clamp((int) Math.floor(water) + 1);
            // The bed slopes up to the water's edge (MEETING_BEDS): dug to the flat bed's depth, every river far off was a
            // tub, over the samples' own floors.
            double wall = (Math.floor(water) - 0.5 - bed) / LodRiver.WALL, half = tile.riverHalf(tile.sampleAt(x, z));
            floor = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.metFloor(floor, water, wall - edge,
                    Double.isNaN(half) ? wall : half + wall);
            int dug = Math.min((int) Math.floor(floor), waterTop - 2);
            // Between four samples under water the bed is theirs.
            if (com.jeladastudios.ftsgeology.hydrology.RiverNetwork.bedsMeet() && tile.driestAt(x, z) < 0) dug = Math.max(dug, Math.min(top, waterTop - 2));
            if (dug < top) {
                top = clamp(dug);
                ground = Math.min(ground, top + 0.5);
            }
            wet = true;
            surface = LodRiver.bed(waterTop - top);
            soil = surface;
            liquid = WATER;
            leaves = null;
        } else if (!Float.isNaN(tile.water(sample))) {
            bank(tile, x, z);
        }
        return true;
    }

    /**
     * A dry column whose nearest sample lies under water, by the ground read between the samples or by the river: the
     * bank's ground, not that sample's bed. With the bed kept, a stream's banks were rows of sand four blocks a side and a
     * lake's shore a line of sand dashes (block 440). A column with no dry sample round it keeps what it has.
     */
    private void bank(MapTile tile, int x, int z) {
        int dry = tile.driestAt(x, z);
        if (dry < 0) return;
        wet = false;
        waterTop = top + 1;
        surface = tile.surface(dry, top);
        soil = tile.soil(dry);
        liquid = tile.liquid(dry);
        leaves = tile.cover(dry);
    }

    /**
     * Water decided column by column where the ground is read between samples: a column whose ground dips under the
     * water of one of the four samples round it is wet, under the highest such water, with that sample's bed and
     * liquid. With only the nearest sample's water the blended ground along every coast and bank fell under the water
     * level beside a dry sample, and the far view showed dry pits and holes in the water along the shore (round 333).
     */
    private void shore(MapTile tile, int x, int z) {
        int corner = tile.cornerAt(x, z);
        int best = wetter(tile, corner, -1);
        best = wetter(tile, corner + MapTile.N, best);
        best = wetter(tile, corner + 1, best);
        best = wetter(tile, corner + MapTile.N + 1, best);
        if (best < 0) return;
        wet = true;
        waterTop = clamp((int) tile.water(best));
        surface = tile.surface(best);
        soil = tile.soil(best);
        liquid = tile.liquid(best);
        leaves = null;
    }

    /**
     * A river on a column a sample stands for, coarser than the samples: drawn as wide as keeps it whole or left out with
     * its bed ({@link LodRiver#seen}), by the nearest sample of dry ground beside it.
     */
    private void coarseRiver(MapTile tile, int k, int step) {
        double edge = tile.riverEdge[k];
        if (Double.isNaN(edge)) return;
        double bed = tile.riverBed[k], water = tile.riverWater[k];
        double seen = LodRiver.seen(edge, tile.riverHalf(k), bed, water, step);
        boolean holds = LodRiver.holds(LodRiver.floor(bed, seen), water);
        if (holds == wet) return;
        if (holds) {
            // The bank of a river drawn wider than it is, taken down to its water.
            waterTop = clamp((int) Math.floor(water) + 1);
            top = clamp(Math.min(top, waterTop - 2));
            ground = Math.min(ground, top + 0.5);
            wet = true;
            surface = soil = LodRiver.bed(waterTop - top);
            liquid = WATER;
            leaves = null;
        } else if (seen == Double.POSITIVE_INFINITY) {
            int dry = tile.dryBy(k);
            if (dry < 0) return;
            wet = false;
            top = clamp((int) Math.floor(tile.ground(dry)));
            ground = tile.ground(dry);
            waterTop = top + 1;
            surface = tile.surface(dry, top);
            soil = tile.soil(dry);
            liquid = tile.liquid(dry);
            leaves = tile.cover(dry);
        }
    }

    /** Whether the water over the ground is frozen over at its top. */
    public boolean iced() {
        return wet && ICE.equals(liquid);
    }

    /** The sample {@code c} if water stands over this column's ground there higher than at {@code best}, else {@code best}. */
    private int wetter(MapTile tile, int c, int best) {
        float w = tile.water(c);
        if (Float.isNaN(w) || w <= top + 1) return best;
        return best < 0 || w > tile.water(best) ? c : best;
    }

    /** The highest block of the column that is not air: the canopy's top, the water's, or the ground's. */
    public int highest() {
        if (wet) return waterTop - 1;
        if (leaves != null) return leavesTo - 1;
        return top;
    }

    /** The column's blocks, bottom to top, as spans: stone, soil, the surface, then water or a canopy, then air. */
    public void spans(Sink out) {
        int y = minY;
        y = span(out, y, top - TerrainMap.SOIL + 1, rock ? soil : STONE, 0);
        y = span(out, y, top, soil, 0);
        // The ground's own light is the light over its top face: full in the open, less under water.
        int light = wet ? DhSkyLight.ground(waterTop - (top + 1)) : SKY;
        y = span(out, y, top + 1, surface, light);
        if (iced()) {
            y = span(out, y, waterTop - 1, WATER, SKY);
            y = span(out, y, waterTop, ICE, SKY);
        } else if (wet) {
            y = span(out, y, waterTop, liquid, SKY);
        } else if (leaves != null) {
            y = span(out, y, leavesFrom, AIR, SKY);
            y = span(out, y, leavesTo, leaves, SKY);
        }
        span(out, y, maxY, AIR, SKY);
    }

    /** Hands out the span from {@code from} up to {@code to}, exclusive, if it holds anything, and returns where the next starts. */
    private int span(Sink out, int from, int to, String block, int sky) {
        to = Math.min(to, maxY);
        if (to <= from) return from;
        out.span(from, to, block, sky);
        return to;
    }

    private int clamp(int y) {
        return Math.max(minY + 1, Math.min(maxY - 1, y));
    }
}
