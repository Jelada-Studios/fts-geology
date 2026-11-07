package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.concurrent.atomic.LongAdder;

/**
 * Travertine terraces (worlds since {@code WorldgenRevision.TRAVERTINE_TERRACES}): a warm spring on a limestone or marble
 * slope and the white stair of pools its water has built down the fall line, as at Pamukkale and Mammoth. Built once,
 * with the land; nothing about them changes later.
 *
 * <h2>Where</h2>
 * The hot springs come up where the heat is, the rifts and arcs, and limestone and marble lie on the quiet platforms and
 * in the fold belts: of 157 springs counted in the test worlds none stood on either (round 218). So the stairs have springs
 * of their own, warm ones that need no heat: a chunk whose site has limestone or marble for its first rock and falls at
 * least one in eight within 24 blocks gets one at {@link GeyserConfig#TRAVERTINE_TERRACE_CHANCE}. Where two springs' dice
 * fall near each other, each stair keeps to the ground nearer its own spring, {@link #MARGIN} blocks clear of the line
 * between them, the line drawn from the seed alone: neither reads or writes the other's ground, whichever is laid first.
 *
 * <h2>When, and why it is never cut at a chunk's edge</h2>
 * In the retrogen surface pass, on the server thread, like the hot springs: a chunk's pass waits until every chunk within
 * four is loaded and finished, and a stair keeps within {@link #REACH} blocks of a site in the middle twelve of its chunk,
 * three chunks, its tree clearing within four. So all the ground it reads and writes is there, whole, when it is laid.
 * Not at the feature stage: there a chunk sees its neighbours only as far as they have got, and under C2ME's parallel
 * lanes that differs from run to run (the volcanoes' pillars, round 170), and the heights the map gives are not the
 * blocks' (rivers, quantised ground). The plan is worked out from the ground alone ({@link TerraceLayout}) with dice
 * from the seed and the site, so the same chunk gets the same stair whatever order the land came in.
 */
public final class TravertineTerraces {

    private TravertineTerraces() {}

    /** How far a stair's cells go from its spring, blocks. */
    static final int REACH = 48;
    /** How far apart, chunks either way, springs are looked for whose stairs could meet this one's. */
    static final int APART = 7;
    /** How much nearer its own spring than any other a stair's ground is, blocks. */
    static final int MARGIN = 12;
    /** How far under the ground the first rock is looked for. */
    static final int ROCK_DEPTH = 10;
    /** The fall a site needs: this many blocks over {@link #SLOPE_RUN}, one in eight. */
    static final int SLOPE_DROP = 3, SLOPE_RUN = 24;

    private static final long SALT = 0x7A5EAC3EL;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final LongAdder QUALIFYING = new LongAdder(), ROLLED = new LongAdder(), BUILT = new LongAdder(),
            POOLS = new LongAdder(), DRY = new LongAdder(), WATER = new LongAdder(), SEALED = new LongAdder(),
            REFUSED = new LongAdder();

    /** For the cost readout. */
    public static String summary() {
        return "travertine terraces: " + ROLLED.sum() + " chunks rolled, " + QUALIFYING.sum() + " fit, " + BUILT.sum()
                + " built (" + POOLS.sum() + " pools, " + DRY.sum() + " dry, " + WATER.sum() + " water cells, "
                + SEALED.sum() + " sides sealed), " + REFUSED.sum() + " refused";
    }

    static boolean on(ServerLevel level) {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.TRAVERTINE_TERRACES)
                && !com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active()
                && com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level);
    }

    /** A chunk's roll, 0 to 1. */
    static double roll(long seed, int cx, int cz) {
        return SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT));
    }

    /** The other springs whose dice fell within {@link #APART} chunks of this one: their sites. */
    static java.util.List<int[]> rolledNear(long seed, int cx, int cz, double chance) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        for (int dx = -APART; dx <= APART; dx++) {
            for (int dz = -APART; dz <= APART; dz++) {
                if ((dx != 0 || dz != 0) && roll(seed, cx + dx, cz + dz) < chance) out.add(site(seed, cx + dx, cz + dz));
            }
        }
        return out;
    }

    /**
     * Whether a column is a stair's own ground: {@link #MARGIN} blocks nearer its spring at x, z than any of the others.
     */
    static boolean own(int px, int pz, int x, int z, java.util.List<int[]> others) {
        double me = Math.hypot(px - x, pz - z);
        for (int[] o : others) {
            if (Math.hypot(px - o[0], pz - o[1]) - me < MARGIN) return false;
        }
        return true;
    }

    /** The site in a chunk: in its middle twelve. */
    static int[] site(long seed, int cx, int cz) {
        long h = SeedHash.hash(seed, cx, cz, SALT + 1);
        return new int[]{cx * 16 + 2 + (int) ((h >>> 8) % 12), cz * 16 + 2 + (int) ((h >>> 24) % 12)};
    }

    /** The retrogen surface pass's turn for a chunk. */
    static void tryChunk(ServerLevel level, ChunkPos cp) {
        double chance = GeyserConfig.TRAVERTINE_TERRACE_CHANCE.get();
        // The dice first: the world and the ground are asked about only in the few chunks they pick.
        if (chance <= 0 || roll(level.getSeed(), cp.x, cp.z) >= chance || !on(level)) return;
        ROLLED.increment();
        int[] s = site(level.getSeed(), cp.x, cp.z);
        // On its own ground alone: a neighbour's stair, laid before it or not, never decides this one.
        java.util.List<int[]> others = rolledNear(level.getSeed(), cp.x, cp.z, chance);
        if (!fits(level, s[0], s[1], others)) return;
        QUALIFYING.increment();
        build(level, s[0], s[1], SeedHash.hash(level.getSeed(), s[0], s[1], SALT + 2), false, others);
    }

    /** Places a stair here for {@code /geology place terraces}, on any rock and without the dice. */
    public static boolean placeAt(ServerLevel level, int x, int z) {
        int cx = x >> 4, cz = z >> 4;
        if (!RetrogenHandler.areaLoaded(level, cx - RetrogenHandler.SURFACE_REACH, cz - RetrogenHandler.SURFACE_REACH,
                cx + RetrogenHandler.SURFACE_REACH, cz + RetrogenHandler.SURFACE_REACH)) return false;
        return build(level, x, z, SeedHash.hash(level.getSeed(), x, z, SALT + 2), true, java.util.List.of());
    }

    /**
     * Yellowstone's Mammoth terraces: a hillside of them round {@code x, z}, out to {@code reach} blocks. Each chunk of it
     * lays its own share from its own surface pass, as the natural stairs do -- one stair at its own site, on any rock,
     * sharing the slope with its neighbours' -- and whitens its own columns with old dry travertine; so nothing is
     * written further out than a stair of its own would be.
     */
    public static boolean mammothChunk(ServerLevel level, ChunkPos cp, int x, int z, int reach) {
        double off = Math.hypot(cp.getMiddleBlockX() - x, cp.getMiddleBlockZ() - z);
        if (off > reach + 8) return false;
        long seed = level.getSeed();
        int[] s = site(seed, cp.x, cp.z);
        java.util.List<int[]> others = new java.util.ArrayList<>();
        // A stair every third chunk each way: one a chunk, or one every other, they shared the slope out so finely
        // that none had room.
        boolean mine = Math.floorMod(cp.x, 3) == 0 && Math.floorMod(cp.z, 3) == 0;
        for (int cx = cp.x - 6; cx <= cp.x + 6; cx++) {
            for (int cz = cp.z - 6; cz <= cp.z + 6; cz++) {
                if (cx == cp.x && cz == cp.z || Math.floorMod(cx, 3) != 0 || Math.floorMod(cz, 3) != 0) continue;
                if (Math.hypot(cx * 16 + 8 - x, cz * 16 + 8 - z) <= reach) others.add(site(seed, cx, cz));
            }
        }
        boolean built = mine && off <= reach && build(level, s[0], s[1], SeedHash.hash(seed, s[0], s[1], SALT + 2), true, others);
        whiten(level, cp, x, z, reach + 8);
        return built;
    }

    /**
     * The dry old travertine between the live stairs, in one chunk: the hillside white and grey, thinning out at its
     * edge, where grass and trees stood. The stairs themselves are left as they are.
     */
    private static void whiten(ServerLevel level, ChunkPos cp, int x, int z, int reach) {
        BlockState old = ModBlocks.TRAVERTINE.get().defaultBlockState(), white = Blocks.CALCITE.defaultBlockState();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        long seed = level.getSeed();
        for (int px = cp.getMinBlockX(); px <= cp.getMaxBlockX(); px++) {
            for (int pz = cp.getMinBlockZ(); pz <= cp.getMaxBlockZ(); pz++) {
                double d = Math.hypot(px - x, pz - z) / reach;
                // Its edge ragged at the rim only: inside, the hillside is white all over, as the real one is.
                double edge = d + 0.2 * (SeedHash.rand01(SeedHash.hash(seed, px >> 2, pz >> 2, SALT + 7)) - 0.5) * d;
                if (d > 0.95) continue;
                int g = TerrainProbe.groundY(level, px, pz);
                if (g == Integer.MIN_VALUE) continue;
                // No tree stands on it: the hot water killed them, and they are long gone.
                for (int y = g + 1; y < g + 30; y++) {
                    BlockState t = level.getBlockState(m.set(px, y, pz));
                    if (t.isAir()) continue;
                    if (!TerrainProbe.isTreePart(t) && !TerrainProbe.isVegetation(t)) break;
                    level.setBlock(m, Blocks.AIR.defaultBlockState(), FLAGS);
                }
                if (edge > 0.85) continue;
                BlockState top = level.getBlockState(m.set(px, g, pz));
                if (!top.is(Blocks.GRASS_BLOCK) && !top.is(Blocks.DIRT) && !top.is(Blocks.PODZOL) && !top.is(Blocks.COARSE_DIRT)) continue;
                boolean pale = SeedHash.rand01(SeedHash.hash(seed, px, pz, SALT + 8)) < 0.3;
                level.setBlock(m.set(px, g, pz), pale ? white : old, FLAGS);
                if (level.getBlockState(m.set(px, g - 1, pz)).is(Blocks.DIRT)) level.setBlock(m, old, FLAGS);
            }
        }
    }

    /** Limestone or marble for the site's first rock, and a fall of one in eight off it. */
    static boolean fits(ServerLevel level, int x, int z, java.util.List<int[]> others) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE || g <= level.getSeaLevel() + 2) return false;
        if (!level.getBlockState(new BlockPos(x, g + 1, z)).getFluidState().isEmpty()) return false;
        if (!carbonate(firstRock(level, x, g, z))) return false;
        if (ExplosionCraters.near(level, x, z, 48) || GiantPools.near(level, x, z, 48)) return false;
        if (!own(x, z, x, z, others)) return false;
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            int px = x + (int) Math.round(SLOPE_RUN * Math.cos(a)), pz = z + (int) Math.round(SLOPE_RUN * Math.sin(a));
            if (!own(px, pz, x, z, others)) continue;
            int h = TerrainProbe.groundY(level, px, pz);
            if (h != Integer.MIN_VALUE && g - h >= SLOPE_DROP) return true;
        }
        return false;
    }

    /** The first rock under the soil, within {@link #ROCK_DEPTH} of the ground; air where there is none. */
    static BlockState firstRock(ServerLevel level, int x, int g, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int y = g; y > g - ROCK_DEPTH; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir() || !s.getFluidState().isEmpty() || TerrainProbe.isVegetation(s) || soil(s)) continue;
            return s;
        }
        return Blocks.AIR.defaultBlockState();
    }

    private static boolean soil(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.MUD)
                || s.is(BlockTags.SNOW) || s.is(Blocks.FARMLAND) || s.is(Blocks.DIRT_PATH)
                || s.is(ModBlocks.VOLCANIC_ASH.get()) || s.is(ModBlocks.GOLD_GRAVEL.get());
    }

    static boolean carbonate(BlockState s) {
        return s.is(Blocks.CALCITE) || s.is(ModBlocks.MARBLE.get());
    }

    /** What a column may not be built on or cut: a build, a block entity, the floor of the world, ice, a geothermal feature. */
    private static boolean untouchable(BlockState s) {
        return s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s) || s.is(Blocks.BEDROCK) || s.is(BlockTags.ICE)
                || s.is(ModBlocks.HOT_SPRING.get()) || s.is(ModBlocks.GEYSER_NOZZLE.get()) || s.is(ModBlocks.STEAM_VENT.get())
                || s.is(ModBlocks.MUD_POT.get()) || s.is(ModBlocks.TRAVERTINE_RIM.get());
    }

    /** The ground round a site as {@link TerraceLayout} reads it. */
    static int[] groundGrid(ServerLevel level, int x, int z, int r, java.util.List<int[]> others) {
        int size = 2 * r + 1;
        int[] out = new int[size * size];
        int sea = level.getSeaLevel();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                int px = x - r + i, pz = z - r + j;
                if (!own(px, pz, x, z, others)) {
                    out[i * size + j] = TerraceLayout.INVALID;
                    continue;
                }
                int g = TerrainProbe.groundY(level, px, pz);
                if (g == Integer.MIN_VALUE || g <= sea + 2
                        || !level.getBlockState(m.set(px, g + 1, pz)).getFluidState().isEmpty()
                        || untouchable(level.getBlockState(m.set(px, g, pz)))) {
                    out[i * size + j] = TerraceLayout.INVALID;
                } else {
                    out[i * size + j] = g;
                }
            }
        }
        return out;
    }

    /**
     * Plans and lays a stair from a spring at x, z.
     *
     * @param anyRock for the command: on any rock
     * @param others  the other springs near, whose ground this stair keeps off
     */
    static boolean build(ServerLevel level, int x, int z, long dice, boolean anyRock, java.util.List<int[]> others) {
        int g0 = TerrainProbe.groundY(level, x, z);
        if (g0 == Integer.MIN_VALUE) return refused(x, z, "no ground");
        if (!anyRock && !carbonate(firstRock(level, x, g0, z))) return refused(x, z, "not on limestone or marble");
        int r = REACH + 1;
        TerraceLayout plan = TerraceLayout.plan(groundGrid(level, x, z, r, others), r, dice);
        if (plan.empty()) return refused(x, z, "no stair of three pools fits the slope");
        lay(level, x - r, z - r, plan);
        return true;
    }

    private static boolean refused(int x, int z, String why) {
        REFUSED.increment();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Travertine terraces at {},{} refused: {}", x, z, why);
        return false;
    }

    /** Writes a plan: trees off, solids, then any open side closed, then the water last, into a basin already whole. */
    static void lay(ServerLevel level, int ox, int oz, TerraceLayout plan) {
        int size = plan.size();
        BlockState rimLive = ModBlocks.TRAVERTINE_RIM.get().defaultBlockState();
        BlockState old = ModBlocks.TRAVERTINE.get().defaultBlockState();
        BlockState white = Blocks.CALCITE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

        // Trees and plants off every column the stair takes.
        it.unimi.dsi.fastutil.longs.LongOpenHashSet stripped = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet trunks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                if (plan.kind(i, j) == TerraceLayout.NONE) continue;
                int px = ox + i, pz = oz + j;
                minX = Math.min(minX, px); maxX = Math.max(maxX, px); minZ = Math.min(minZ, pz); maxZ = Math.max(maxZ, pz);
                int g = plan.ground(i, j);
                stripped.add(key(px, pz));
                int top = Math.min(g + 40, level.getHeight(Heightmap.Types.WORLD_SURFACE, px, pz));
                for (int y = g + 1; y <= top; y++) {
                    BlockState s = level.getBlockState(m.set(px, y, pz));
                    if (s.isAir()) continue;
                    if (!TerrainProbe.isTreePart(s) && !TerrainProbe.isVegetation(s)) break;
                    if (s.is(BlockTags.LOGS) || s.is(Blocks.MUSHROOM_STEM)) trunks.add(key(px, pz));
                    level.setBlock(m, air, FLAGS);
                }
            }
        }
        int reach = TerrainProbe.LEAF_REACH;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet looked = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (long t : trunks) {
            int tx = (int) (t >> 32), tz = (int) t;
            for (int a = -reach; a <= reach; a++) {
                for (int b = -reach; b <= reach; b++) {
                    long k = key(tx + a, tz + b);
                    if (stripped.contains(k) || !looked.add(k)) continue;
                    TerrainProbe.dropLooseCrowns(level, tx + a, tz + b);
                }
            }
        }

        // Solids: floors, dams, what they stand on; cut down to the water where the ground stood higher.
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                byte k = plan.kind(i, j);
                if (k == TerraceLayout.NONE) continue;
                int px = ox + i, pz = oz + j, g = plan.ground(i, j), w = plan.level(i, j);
                boolean live = k == TerraceLayout.WATER || k == TerraceLayout.RIM;
                BlockState fill = live ? white : old;
                if (k == TerraceLayout.WATER || k == TerraceLayout.DRY) {
                    boolean eye = live && i * size + j == plan.eyeCell();
                    int floor = eye ? w - 2 : w - 1;
                    for (int y = g + 1; y < floor; y++) put(level, m.set(px, y, pz), fill);
                    put(level, m.set(px, floor, pz), fill);
                    for (int y = floor + 1; y <= Math.max(g, w + 1); y++) put(level, m.set(px, y, pz), air);
                    underFill(level, m, px, Math.min(floor, g) - 1, pz, fill);
                } else {
                    // A dam: up to the water's level, over ground lower than that; a bank a block or two higher is cut
                    // down to it, so the dam is white and level with the water; a hillside standing higher is left.
                    if (g > w + TerraceLayout.CUT) continue;
                    for (int y = w + 1; y <= g; y++) put(level, m.set(px, y, pz), air);
                    for (int y = g + 1; y < w; y++) put(level, m.set(px, y, pz), fill);
                    put(level, m.set(px, w, pz), live ? rimLive : old);
                    underFill(level, m, px, Math.min(w, g) - 1, pz, fill);
                }
            }
        }

        // Every side of the water closed: a cave in a bank, a plant left, a leaf in the way all get the fill.
        int sealed = 0;
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                if (plan.kind(i, j) != TerraceLayout.WATER) continue;
                int px = ox + i, pz = oz + j, w = plan.level(i, j);
                boolean eye = i * size + j == plan.eyeCell();
                int low = eye ? w - 1 : w;
                if (!holds(level, m.set(px, low - 1, pz))) { put(level, m, white); sealed++; }
                for (int y = low; y <= w; y++) {
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        int ni = i + d.getStepX(), nj = j + d.getStepZ();
                        if (ni >= 0 && nj >= 0 && ni < size && nj < size && plan.kind(ni, nj) == TerraceLayout.WATER
                                && plan.level(ni, nj) == w && (y == w || ni * size + nj == plan.eyeCell())) continue;
                        m.set(px + d.getStepX(), y, pz + d.getStepZ());
                        if (!holds(level, m)) { put(level, m, white); sealed++; }
                    }
                }
            }
        }

        // The water last.
        int waterCells = 0;
        BlockState water = Blocks.WATER.defaultBlockState();
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                if (plan.kind(i, j) != TerraceLayout.WATER) continue;
                int px = ox + i, pz = oz + j, w = plan.level(i, j);
                if (i * size + j == plan.eyeCell()) level.setBlock(m.set(px, w - 1, pz), water, FLAGS);
                level.setBlock(m.set(px, w, pz), water, FLAGS);
                waterCells++;
            }
        }
        int dry = 0;
        for (TerraceLayout.Pool p : plan.pools()) if (p.dry()) dry++;
        BUILT.increment();
        POOLS.add(plan.pools().size());
        DRY.add(dry);
        WATER.add(waterCells);
        SEALED.add(sealed);
        TerraceLayout.Pool top = plan.pools().get(0), bottom = plan.pools().get(plan.pools().size() - 1);
        com.jeladastudios.ftsgeology.util.Diagnostics.info(
                "Travertine terraces at {},{}: {} pools ({} dry), {} water cells, levels {}..{}, {} sides sealed, box {},{} {},{}",
                ox + plan.radius(), oz + plan.radius(), plan.pools().size(), dry, waterCells, top.level(), bottom.level(), sealed,
                minX, minZ, maxX, maxZ);
    }

    /** How far under a floor or a dam an overhang's hollow is filled, blocks. */
    static final int UNDER_FILL = 6;

    /**
     * Fills the hollow under a floor or a dam laid on a ledge of the ground that hangs over air (the relief world has
     * such ledges on its slopes): down from {@code top}, the block under the lowest one laid or kept, while it is air
     * or plants, and only where ground closes the hollow within {@link #UNDER_FILL}: a deeper hollow is left open, not
     * hung with a column that stops in mid-air.
     */
    private static void underFill(ServerLevel level, BlockPos.MutableBlockPos m, int x, int top, int z, BlockState fill) {
        int bottom = Integer.MIN_VALUE;
        for (int y = top; y > top - UNDER_FILL - 1; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (!s.isAir() && !TerrainProbe.isVegetation(s)) { bottom = y; break; }
        }
        if (bottom == Integer.MIN_VALUE) return;
        for (int y = top; y > bottom; y--) put(level, m.set(x, y, z), fill);
    }

    /** Whether a block keeps water out of its place: whole, solid, no fluid in it. */
    private static boolean holds(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return s.getFluidState().isEmpty() && s.isCollisionShapeFullBlock(level, p);
    }

    private static void put(ServerLevel level, BlockPos p, BlockState s) {
        BlockState was = level.getBlockState(p);
        if (was == s || was.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(was) || was.hasBlockEntity()) return;
        level.setBlock(p, s, FLAGS);
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }
}
