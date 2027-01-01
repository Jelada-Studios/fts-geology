// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.map;

import com.jeladastudios.ftsgeology.worldgen.relief.Scree;
import com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The relief world's small surface work as the far view draws it (round 375): the half steps on its slopes, the scree
 * at the foot of its cliffs and the boulders on its mountains ({@link SurfaceSlabs}, {@link Scree}, from
 * SURFACE_SLABS on). The chunks lay them; the far view, drawn from the terrain map, had none of them, and close to the
 * spawn a fifth of its columns showed another surface than the chunks beside them (gravel and broken rock where it
 * drew grass and stone, a slab a block over the ground it drew).
 *
 * <p>The chunks decide all three from the terrain's heights alone, never from another chunk's blocks; the far view
 * decides them the same way, by the same functions and the same dice, with the heights read off the map between its
 * samples, which away from rivers are the very heights the chunks are filled from. A square of {@link #SQUARE} blocks
 * at a time, the size of Distant Horizons' finest request: the ground over it and the ring round it the scree reads,
 * worked out once and handed to the columns as their own ground ({@link #ground}), so a column's height is read once
 * either way; which of the heights are a cliff's foot; and its chunks' boulders. What a column then shows is the
 * column's own business ({@link LodColumn}).</p>
 *
 * <p>What the far view cannot know is left out: a structure's chunk, which the chunks leave bare, a plant or a trunk
 * on a step, which keeps the step off, and the blocks the ground has under the map's own surface. Not shared between
 * threads: each far view request and each comparison has its own.</p>
 */
public final class LodRubble {

    /** A side of the squares the ground is worked out in, and the ring of columns round one the scree reads. */
    public static final int SQUARE = 64, RING = Scree.REACH + 1;
    static final int SIDE = SQUARE + 2 * RING;
    /** How many squares are kept: a far view request lies in one, a comparison's row of them crosses a few. */
    private static final int KEPT = 16;

    /** Where the heights and biomes come from: the terrain map, between its samples. */
    public interface Ground {
        /** The ground's top at a column, fractional, as the map has it between its samples. */
        double at(int x, int z);

        /** The biome at a column, as the map names it. */
        String biome(int x, int z);

        /** The ground at {@code n} columns from {@code x, z0} southwards into {@code out} from {@code off}, as {@link #at}. */
        default void row(int x, int z0, int n, double[] out, int off) {
            for (int m = 0; m < n; m++) out[off + m] = at(x, z0 + m);
        }
    }

    /**
     * What the steps and the scree lay, by block id: the slab laid on each surface that takes one, the surfaces the
     * scree lies on, and which biomes are mountains (boulders). Built from the game's registries in a world
     * ({@link #ofWorld}), by hand in a test. {@code faces}: whether a named mountain lays its own rock on a steep face
     * at a column (LandmarkFaces), over the scree's gravel and broken stone, which it takes for soil. {@code flankSlabs}:
     * the slabs laid on a large volcano's flank ({@link SurfaceSlabs#flankSteps}).
     */
    public record Rules(long seed, Map<String, String> slabs, Set<String> rocks, Predicate<String> mountain, Faces faces,
                        Map<String, String> flankSlabs) {
        /** The rules of a world whose volcanoes take no half steps. */
        public Rules(long seed, Map<String, String> slabs, Set<String> rocks, Predicate<String> mountain, Faces faces) {
            this(seed, slabs, rocks, mountain, faces, Map.of());
        }
    }

    /** Whether a named mountain's own rock shows on a steep face at a column. */
    public interface Faces {
        boolean at(int x, int z);

        /** Whether a volcanic arc's mountains stand at a column: they bear boulders under any biome (Scree.arc). */
        default boolean arc(int x, int z) {
            return false;
        }

        /** Whether a named mountain may lay its rock anywhere in the square from {@code x0, z0}, {@code size} a side. */
        default boolean near(int x0, int z0, int size) {
            return true;
        }
    }

    /** Rise over run from which a named mountain's face takes its own rock (LandmarkFaces.FACE). */
    private static final double FACE = 0.7;

    /** One square's worth: the ground over it and its ring, its top blocks, which are a cliff's foot, its boulders. */
    static final class Square {
        int x0, z0;
        final double[] ground = new double[SIDE * SIDE];
        final int[] g = new int[SIDE * SIDE];
        final boolean[] foot = new boolean[SIDE * SIDE];
        /** How many blocks a boulder stands over each column's ground (0 for none), and its top block. */
        final byte[] boulder = new byte[SQUARE * SQUARE];
        final String[] boulderTop = new String[SQUARE * SQUARE];
        /** Whether a named mountain's crop reaches the square: elsewhere no face is asked about. */
        boolean faces;

        Square(int x0, int z0) {
            this.x0 = x0;
            this.z0 = z0;
        }
    }

    private final Rules rules;
    private final Ground source;
    private final int minY, maxY;
    private int originX, originZ;
    private final Map<Long, Square> squares = new HashMap<>();
    /** Squares worked out for an earlier request, their arrays kept to be filled again. */
    private final java.util.ArrayDeque<Square> spare = new java.util.ArrayDeque<>();
    private Square last;
    /** The last surface asked about, by identity (the map's names are shared), and whether it takes a slab and scree. */
    private String lastSurface;
    private String lastSlab;
    /** Whether it is a wood's litter, some of whose half steps stay grass (ForestFloor). */
    private boolean lastLitter;
    private boolean lastRock;
    /** The surfaces asked about lately: a wood's floor changes from grass to litter and back every few columns. */
    private final Look[] looks = new Look[4];
    private int nextLook;
    private com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.StepGrass stepGrass;

    private record Look(String surface, String slab, boolean litter, boolean rock) {}

    /** What the rules say of a surface, by identity from the last few asked. */
    private Look look(String surface) {
        for (Look l : looks) if (l != null && l.surface == surface) return l;
        String slab = rules.slabs.get(surface);
        Look l = new Look(surface, slab, slab != null && (surface.equals("minecraft:podzol") || surface.equals("minecraft:rooted_dirt")),
                rules.rocks.contains(surface));
        looks[nextLook] = l;
        nextLook = nextLook + 1 & 3;
        return l;
    }

    /**
     * The rubble over a world from {@code minY} to {@code maxY}, its squares laid out from {@code originX, originZ}:
     * a far view request's own corner, so the request is one square.
     */
    public LodRubble(Rules rules, Ground source, int minY, int maxY, int originX, int originZ) {
        this.rules = rules;
        this.source = source;
        this.minY = minY;
        this.maxY = maxY;
        this.originX = originX;
        this.originZ = originZ;
        this.shores = SurfaceSlabs.shores();
    }

    /**
     * EASY_WATERS: the ground a block over still water keeps its whole block behind the shore's half step (ShoreSteps); a
     * step is drawn a whole block high here, so with one it stood two blocks over the shore.
     */
    private final boolean shores;

    /**
     * The same rubble for another far view request, its squares laid out from the request's corner: the squares
     * already worked out are filled again for it, not made anew.
     */
    public LodRubble origin(int originX, int originZ) {
        this.originX = originX;
        this.originZ = originZ;
        spare.addAll(squares.values());
        squares.clear();
        last = null;
        return this;
    }

    private final boolean grassSteps = com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.grassSteps();

    private boolean grassStep(int x, int z) {
        if (stepGrass == null) stepGrass = new com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.StepGrass(rules.seed);
        return stepGrass.at(x, z);
    }

    /** What a column shows once the rubble is laid: its top block's height and what stands there, and under it. */
    public static final class Shown {
        public int top;
        public String surface, soil;
    }

    /** The ground at a column, fractional, as the map has it between its samples: the very value {@link Ground#at} gives. */
    public double ground(int x, int z) {
        Square q = square(x, z);
        return q.ground[(x - q.x0 + RING) * SIDE + z - q.z0 + RING];
    }

    /**
     * Lays the rubble on a dry column whose ground's top block is at {@code top}, showing {@code surface} over
     * {@code soil}: the scree's gravel or broken rock in place of the surface, a boulder's blocks over it, or a half
     * step's slab a block over it. {@code water} is the highest water of the samples round the column (NaN for none):
     * a step is not laid beside water. False, and {@code out} left alone, where nothing changes, or where the column's
     * height is not the one the rubble is worked out from (a river's bed or bank lowered between samples).
     */
    public boolean lay(int x, int z, int top, String surface, String soil, double water, Shown out) {
        Square q = square(x, z);
        int lx = x - q.x0, lz = z - q.z0, k = (lx + RING) * SIDE + lz + RING;
        int t = q.g[k];
        if (t != top) return false;
        if (surface != lastSurface) {
            lastSurface = surface;
            Look look = look(surface);
            lastSlab = look.slab;
            lastLitter = look.litter;
            lastRock = look.rock;
        }
        int b = q.boulder[lx * SQUARE + lz];
        boolean snow = b > 0 && "minecraft:snow_block".equals(surface);
        int n = q.g[k - 1], e = q.g[k + SIDE], so = q.g[k + 1], w = q.g[k - SIDE];
        // The scree: in the fill, before the trees and the steps. Never on snow (the surfaces it lies on are no snow).
        String s = surface, slab = lastSlab;
        if (lastRock) {
            // The dice first: past the share at a foot no foot turns it, and the further foot only counts for the lower
            // rolls; the distance asked only as far as the roll lets a foot count (the same answer, less looking).
            double roll = Scree.hash(rules.seed, x, z, 1);
            int reach = -1;
            while (reach < Scree.REACH && roll < Scree.share(reach + 1)) reach++;
            if (reach >= 0 && footWithin(q, lx, lz, reach)) {
                String p = piece(s, Scree.hash(rules.seed, x, z, 2));
                // A named mountain's face takes the gravel and the broken stone for soil and lays its rock over them.
                if (p.equals("minecraft:cobblestone") || !(q.faces && faced(t, n, e, so, w, x, z))) {
                    s = p;
                    slab = rules.slabs.get(p);
                }
            }
        }
        // A boulder stands where the steps would have gone: they find it in the way and leave the column.
        if (b > 0) {
            out.top = t + b;
            // Under the snow line the snow lies on it, as on the ground round it.
            out.surface = snow ? surface : q.boulderTop[lx * SQUARE + lz];
            out.soil = q.boulderTop[lx * SQUARE + lz];
            return true;
        }
        // A half step where the ground's own height puts one (SurfaceSlabs.halfStep, from the same heights). Snow on a
        // slope is made deeper in eighths: from far off still the snow on the ground (snow takes no slab here).
        if (slab != null && SurfaceSlabs.halfStep(q.ground[k], q.ground[k - 1], q.ground[k + SIDE], q.ground[k + 1], q.ground[k - SIDE])
                && !wetBeside(n, e, so, w, water) && !(shores && t == (int) water)) {
            out.top = t + 1;
            out.surface = slab;
            out.soil = s;
            if (lastLitter && grassSteps && grassStep(x, z)) {
                out.surface = rules.slabs.getOrDefault("minecraft:grass_block", slab);
                out.soil = "minecraft:grass_block";
            }
            return true;
        }
        if (s == surface) return false;
        out.top = t;
        out.surface = s;
        out.soil = soil;
        return true;
    }

    /**
     * Whether a swamp's pool lies on a dry column whose top block is at {@code top}, by the same heights as the chunks lay
     * them ({@code SwampPools}); the chunks also keep them off the trunks of the trees standing there.
     */
    public boolean pool(int x, int z, int top) {
        Square q = square(x, z);
        int k = (x - q.x0 + RING) * SIDE + z - q.z0 + RING;
        return q.g[k] == top && com.jeladastudios.ftsgeology.worldgen.relief.SwampPools.lies(rules.seed, x, z, top,
                q.g[k - 1], q.g[k + SIDE], q.g[k + 1], q.g[k - SIDE])
                && !com.jeladastudios.ftsgeology.worldgen.relief.SwampPools.broken(x, z, this::swamp);
    }

    /**
     * Whether a column is swamp as its chunk has it: by the biome cell it lies in, four blocks a side, whose corner is a
     * sample of the map. The nearest sample is another cell's for half the columns.
     */
    private boolean swamp(int x, int z) {
        String biome = source.biome(x & ~3, z & ~3);
        return biome != null && biome.endsWith("swamp");
    }

    /**
     * Lays a half step on a dry column of a large volcano's flank, as {@link #lay} does on the ground, by the flank's own
     * height and with its own slabs; no scree and no boulder lies there.
     */
    public boolean step(int x, int z, int top, String surface, double water, Shown out) {
        String slab = rules.flankSlabs.get(surface);
        if (slab == null) return false;
        Square q = square(x, z);
        int k = (x - q.x0 + RING) * SIDE + z - q.z0 + RING;
        if (q.g[k] != top || !SurfaceSlabs.halfStep(q.ground[k], q.ground[k - 1], q.ground[k + SIDE], q.ground[k + 1], q.ground[k - SIDE])
                || wetBeside(q.g[k - 1], q.g[k + SIDE], q.g[k + 1], q.g[k - SIDE], water)) return false;
        out.top = top + 1;
        out.surface = slab;
        out.soil = surface;
        return true;
    }

    /**
     * Whether water stands beside a step: in any of the four neighbours whose ground lies under the water of the
     * samples round the column, as the far view reads a column wet ({@link LodColumn}). The steps lay none by water.
     */
    static boolean wetBeside(int n, int e, int s, int w, double water) {
        if (Double.isNaN(water)) return false;
        return water > Math.min(Math.min(n, e), Math.min(s, w)) + 1;
    }

    /**
     * What a piece of scree is, as {@code Scree.piece} lays it: gravel, or the rock broken (stone, deepslate and
     * the soils to cobblestone or andesite, the other rocks themselves or cobblestone). Kept in step with it by hand.
     */
    static String piece(String ground, double roll) {
        if (roll < 0.45) return "minecraft:gravel";
        boolean soil = ground.equals("minecraft:grass_block") || ground.equals("minecraft:dirt")
                || ground.equals("minecraft:coarse_dirt") || ground.equals("minecraft:podzol");
        if (soil || ground.equals("minecraft:stone") || ground.equals("minecraft:deepslate") || ground.equals("minecraft:cobblestone")) {
            return roll < 0.8 ? "minecraft:cobblestone" : "minecraft:andesite";
        }
        return roll < 0.75 ? ground : "minecraft:cobblestone";
    }

    /**
     * The distance in blocks (0 to {@code Scree.REACH}) from a column of a square to the nearest cliff foot whose
     * ground is not more than a block under the column's own, or -1 for none: {@code Scree.footDistance}'s answer for
     * the one column, worked out by the same loop over the same heights.
     */
    static int footDistance(Square q, int lx, int lz) {
        int best = -1, t = q.g[(lx + RING) * SIDE + lz + RING];
        for (int ox = -Scree.REACH; ox <= Scree.REACH; ox++) {
            for (int oz = -Scree.REACH; oz <= Scree.REACH; oz++) {
                int d = Math.max(Math.abs(ox), Math.abs(oz));
                if (best >= 0 && d >= best) continue;
                int f = (lx + RING + ox) * SIDE + lz + RING + oz;
                if (q.foot[f] && t <= q.g[f] + 1) best = d;
            }
        }
        return best;
    }

    /**
     * Whether a cliff foot whose ground is not more than a block under the column's own lies within {@code reach}
     * blocks of it: {@link #footDistance} at most {@code reach}.
     */
    static boolean footWithin(Square q, int lx, int lz, int reach) {
        int t = q.g[(lx + RING) * SIDE + lz + RING];
        for (int ox = -reach; ox <= reach; ox++) {
            int f = (lx + RING + ox) * SIDE + lz + RING;
            for (int oz = -reach; oz <= reach; oz++) {
                if (q.foot[f + oz] && t <= q.g[f + oz] + 1) return true;
            }
        }
        return false;
    }

    /**
     * Whether a named mountain lays its own rock at a column, as LandmarkFaces judges a face: a drop of two blocks or
     * more to a neighbour, or a rise over run of {@link #FACE}, where its rock shows.
     */
    private boolean faced(int t, int n, int e, int s, int w, int x, int z) {
        int drop = Math.max(Math.max(t - e, t - w), Math.max(t - s, t - n));
        double gx = (e - w) / 2.0, gz = (s - n) / 2.0;
        if (drop < 2 && Math.sqrt(gx * gx + gz * gz) < FACE) return false;
        return rules.faces.at(x, z);
    }

    /** The square a column lies in, kept or worked out. */
    Square square(int x, int z) {
        Square l = last;
        if (l != null && x - l.x0 >= 0 && x - l.x0 < SQUARE && z - l.z0 >= 0 && z - l.z0 < SQUARE) return l;
        int x0 = originX + Math.floorDiv(x - originX, SQUARE) * SQUARE, z0 = originZ + Math.floorDiv(z - originZ, SQUARE) * SQUARE;
        Square q = last;
        if (q != null && q.x0 == x0 && q.z0 == z0) return q;
        long key = ((long) x0 << 32) ^ (z0 & 0xFFFFFFFFL);
        q = squares.get(key);
        if (q == null) {
            if (squares.size() >= KEPT) {
                spare.addAll(squares.values());
                squares.clear();
            }
            q = spare.poll();
            if (q == null) {
                q = new Square(x0, z0);
            } else {
                q.x0 = x0;
                q.z0 = z0;
                java.util.Arrays.fill(q.boulder, (byte) 0);
            }
            fill(q);
            squares.put(key, q);
        }
        last = q;
        return q;
    }

    private void fill(Square q) {
        q.faces = rules.faces.near(q.x0, q.z0, SQUARE);
        for (int i = 0; i < SIDE; i++) source.row(q.x0 + i - RING, q.z0 - RING, SIDE, q.ground, i * SIDE);
        for (int k = 0; k < SIDE * SIDE; k++) q.g[k] = (int) Math.floor(q.ground[k]);
        // The cliffs' feet, for the scree (none where the rules lay no scree).
        for (int i = 1; i < SIDE - 1 && !rules.rocks.isEmpty(); i++) {
            for (int j = 1; j < SIDE - 1; j++) {
                int up = Math.max(Math.max(q.g[(i - 1) * SIDE + j], q.g[(i + 1) * SIDE + j]),
                        Math.max(q.g[i * SIDE + j - 1], q.g[i * SIDE + j + 1]));
                q.foot[i * SIDE + j] = up - q.g[i * SIDE + j] >= Scree.CLIFF;
            }
        }
        // The chunks wholly inside the square: a far view request's corner is a chunk's.
        for (int cx = (q.x0 + 15) >> 4; cx < (q.x0 + SQUARE) >> 4; cx++) {
            for (int cz = (q.z0 + 15) >> 4; cz < (q.z0 + SQUARE) >> 4; cz++) boulders(q, cx, cz);
        }
    }

    /**
     * A chunk's boulders, as {@code Scree.boulder} lays them: the same dice for whether, where and how big, on high or
     * rocky ground no steeper than a mountain's slope, in a mountain biome. The block reads the chunk makes (no water, no ice, nothing in
     * the way) are not made here: the column's own water keeps a boulder's block off it ({@link LodColumn}).
     */
    private void boulders(Square q, int cx, int cz) {
        // None where the rules lay no scree: neither is drawn then.
        if (rules.rocks.isEmpty()) return;
        Scree.Boulder[] all = Scree.boulders(rules.seed, cx, cz);
        if (all.length == 0) return;
        int minX = cx << 4, minZ = cz << 4, feet = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                if (q.foot[(minX + dx - q.x0 + RING) * SIDE + minZ + dz - q.z0 + RING]) feet++;
            }
        }
        for (Scree.Boulder b : all) boulder(q, b, feet, minX, minZ);
    }

    private void boulder(Square q, Scree.Boulder b, int feet, int minX, int minZ) {
        long seed = rules.seed;
        int bx = b.x(), bz = b.z(), t0 = top(q, minX + bx, minZ + bz);
        if (t0 < minY || t0 > maxY - 5 || !Scree.bearsBoulders(t0, feet)) return;
        if (!rules.mountain.test(source.biome(minX + bx, minZ + bz)) && !rules.faces.arc(minX + bx, minZ + bz)) return;
        double r = b.r();
        int reach = b.reach();
        for (int ox = -reach; ox <= reach; ox++) {
            for (int oz = -reach; oz <= reach; oz++) {
                if (ox * ox + oz * oz > r * r + 0.5) continue;
                if (Math.abs(top(q, minX + bx + ox, minZ + bz + oz) - t0) > Scree.slope(reach)) return;
                // Another of the group's lies there already.
                if (q.boulder[(minX + bx + ox - q.x0) * SQUARE + minZ + bz + oz - q.z0] > 0) return;
            }
        }
        for (int ox = -reach; ox <= reach; ox++) {
            for (int oz = -reach; oz <= reach; oz++) {
                int x = minX + bx + ox, z = minZ + bz + oz, h = Scree.stands(seed, x, z, ox, oz, r, t0, top(q, x, z));
                if (h == 0) continue;
                double roll = Scree.hash(seed, x, z, 8 + h);
                int col = (x - q.x0) * SQUARE + z - q.z0;
                q.boulder[col] = (byte) h;
                q.boulderTop[col] = roll < 0.4 ? "minecraft:mossy_cobblestone" : roll < 0.7 ? "minecraft:stone"
                        : roll < 0.9 ? "minecraft:andesite" : "minecraft:cobblestone";
            }
        }
    }

    private static int top(Square q, int x, int z) {
        return q.g[(x - q.x0 + RING) * SIDE + z - q.z0 + RING];
    }

    /**
     * The rules of the world being played, from the game's registries: the steps' slabs and the scree's rocks by id,
     * and the mountain biomes by the game's tag. Null where the world lays none of it: not the relief world, a world
     * made before SURFACE_SLABS, or with TerraFirmaCraft, as the chunks have it.
     */
    public static Rules ofWorld(net.minecraft.server.level.ServerLevel level) {
        if (!com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() || !SurfaceSlabs.on()
                || com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active()
                || !com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) {
            return null;
        }
        // Which of it the far view draws (-Dfts.lodRubble=off|slabs|all): by default the half steps alone. The scree and
        // the boulders cost a third again of the far view's own work on its columns, over the limit set for it (a fifth);
        // the steps cost a fifth.
        String part = System.getProperty("fts.lodRubble", "slabs");
        if (part.equals("off")) return null;
        boolean all = !part.equals("slabs");
        Map<String, String> slabs = new HashMap<>();
        // Where the woods have a floor, the litter's steps too, which the map paints (FOREST_FLOOR).
        for (var e : SurfaceSlabs.stepsHere(com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor.on(level)).entrySet()) slabs.put(id(e.getKey()), id(e.getValue().getBlock()));
        Map<String, String> flankSlabs = new HashMap<>();
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.OWNER_420)) {
            for (var e : SurfaceSlabs.flankStepsHere().entrySet()) flankSlabs.put(id(e.getKey()), id(e.getValue().getBlock()));
        }
        Set<String> rocks = new java.util.HashSet<>();
        if (all) for (var b : Scree.rocks()) rocks.add(id(b));
        var registry = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BIOME);
        Map<String, Boolean> seen = new java.util.concurrent.ConcurrentHashMap<>();
        Predicate<String> mountain = !all ? biome -> false : biome -> seen.computeIfAbsent(biome, k -> {
            var key = net.minecraft.resources.ResourceLocation.tryParse(k);
            if (key == null) return false;
            return registry.getHolder(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.BIOME, key))
                    .map(h -> h.is(net.minecraft.tags.BiomeTags.IS_MOUNTAIN)).orElse(false);
        });
        Faces faces = new Faces() {
            @Override
            public boolean arc(int x, int z) {
                return com.jeladastudios.ftsgeology.worldgen.relief.Scree.arc(x, z);
            }

            @Override
            public boolean at(int x, int z) {
                return com.jeladastudios.ftsgeology.worldgen.LandmarkFaces.mapRock(x, z, 10.0) != null;
            }

            @Override
            public boolean near(int x0, int z0, int size) {
                // The crops are kilometres across: a square none of whose corners and middle lies in one has no face.
                long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
                var p = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
                for (int c = 0; c < 5; c++) {
                    int x = c == 4 ? x0 + size / 2 : x0 + (c & 1) * (size - 1), z = c == 4 ? z0 + size / 2 : z0 + (c >> 1) * (size - 1);
                    if (com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.near(seed, p, x, z) != null) return true;
                }
                return false;
            }
        };
        return new Rules(com.jeladastudios.ftsgeology.worldgen.relief.Relief.seed(), Map.copyOf(slabs), Set.copyOf(rocks), mountain, faces, Map.copyOf(flankSlabs));
    }

    private static String id(net.minecraft.world.level.block.Block b) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b).toString();
    }

    /** The terrain map as the rubble's ground: the tile asked about first, a neighbour's for the ring past its edge. */
    public static Ground of(TerrainMap map) {
        return new Ground() {
            private MapTile last, other;

            private MapTile tile(int x, int z) {
                int tx = MapTile.tileOf(x), tz = MapTile.tileOf(z);
                if (last != null && last.tx == tx && last.tz == tz) return last;
                if (other != null && other.tx == tx && other.tz == tz) {
                    MapTile t = other;
                    other = last;
                    last = t;
                    return t;
                }
                other = last;
                last = map.tile(tx, tz);
                return last;
            }

            @Override
            public double at(int x, int z) {
                return tile(x, z).groundAt(x, z);
            }

            @Override
            public void row(int x, int z0, int n, double[] out, int off) {
                // Tile by tile: the run of the row in each read in one go, as groundAt reads each column.
                int m = 0;
                while (m < n) {
                    int z = z0 + m;
                    int run = Math.min(n - m, ((MapTile.tileOf(z) + 1) << MapTile.SHIFT) - z);
                    tile(x, z).groundRow(x, z, run, out, off + m);
                    m += run;
                }
            }

            @Override
            public String biome(int x, int z) {
                MapTile t = tile(x, z);
                return t.biome(t.sampleAt(x, z));
            }
        };
    }
}
