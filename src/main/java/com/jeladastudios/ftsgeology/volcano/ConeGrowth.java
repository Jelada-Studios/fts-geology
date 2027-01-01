// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.BasaltLayerBlock;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.volcano.lava.ConeRule;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * A volcano's cone growing from its eruptions at runtime (round 389, roadmap item 7; the rules in {@link ConeRule}).
 * Two things happen here: a crusted lid blown by a new eruption digs the crater out to the floor it had before its lake
 * ({@link #digCrater}, at once, as the blast), and the rock dug out, and the spatter of every eruption, falls round the
 * crater as layers of tephra, thickest at the rim ({@link #fall}). A fall is a job worked off a few eighths a tick
 * ({@link #EIGHTHS_A_TICK}), after the bombs' flight, never all at once, from the lava flows' tick ({@link LavaFlows}). Blocks only: no
 * generation is touched, and a world without eruptions is as it was.
 *
 * <p>Tephra is basalt layers (vanilla basalt's textures: dark grey scoria and spatter), added to a layer already on
 * top or laid over the ground; a full eighth block becomes basalt. Never on water, a block entity, a block a player
 * placed, or under a player's block; a column it cannot lie on takes nothing (its share is lost).</p>
 */
public final class ConeGrowth {

    private ConeGrowth() {}

    /**
     * Eighths a fall lays in one tick, at most, over all falls (round 389: 96 whole columns a tick before, which coated
     * the cone to its foot within a quarter of a second, before any bomb had landed). Each column gets an eighth a pass,
     * its columns in a scattered order ({@link ConeRule#scatter}), so the coat thickens all over the cone over some
     * seconds, thickest at the rim, as tephra settles.
     */
    static final int EIGHTHS_A_TICK = 16;
    /** Columns a fall looks at in one tick, at most, laying or not. */
    static final int LOOKS_A_TICK = 2048;
    /** Ticks after the blast before the fall starts: about the flight of the first bombs. */
    static final int FALL_DELAY = 50;
    /** The most blocks one blast digs out of a crater. */
    static final int MOST_DUG = 4096;
    /** Falls waiting at most; a new one past this is dropped (logged). */
    static final int MOST_FALLS = 16;

    /** One fall of tephra round a crater: its middle, radius, fall-off, eighths to share and where its raster is. */
    private static final class Fall {
        final ServerLevel level;
        final int x, z, reach;
        final double r, l, total, norm;
        final int side, n, step;
        /** Where the fall is: its pass (the eighth each column is given now) and its place in the scattered order. */
        int pass;
        long at;
        /** Whether a column was given an eighth in this pass: none means the fall is done. */
        boolean any;
        int wait = FALL_DELAY;
        long laid, lost;
        /** Eighths each column takes, by raster index, the rounding carried on (ConeRule#share); and what MOST cut. */
        final int[] share;
        final long over;

        Fall(ServerLevel level, int x, int z, double r, double l, double total) {
            this.level = level;
            this.x = x;
            this.z = z;
            this.r = r;
            this.l = l;
            this.total = total;
            this.norm = ConeRule.norm(r, l);
            this.reach = (int) Math.ceil(r + ConeRule.REACH * l);
            this.side = 2 * reach + 1;
            this.n = side * side;
            this.step = ConeRule.scatterStep(n);
            long[] cut = new long[1];
            this.share = ConeRule.share(reach, r, l, total, norm, step, cut);
            this.over = cut[0];
        }

        boolean done() {
            return pass < 0;
        }
    }

    private static final List<Fall> FALLS = new ArrayList<>();

    /** Queues a fall of {@code total} eighths round a crater at {@code (x, z)} of radius {@code r}, fall-off {@code l}. */
    static void fall(ServerLevel level, int x, int z, double r, double l, double total, String why) {
        if (total < 1.0) return;
        if (FALLS.size() >= MOST_FALLS) {
            GeysersMod.LOGGER.info("CONE_FALL dropped at {}, {}: {} falls waiting", x, z, FALLS.size());
            return;
        }
        FALLS.add(new Fall(level, x, z, r, l, total));
        GeysersMod.LOGGER.info(String.format(java.util.Locale.ROOT,
                "CONE_FALL %s at %d,%d: r=%.1f L=%.1f %.0f eighths queued", why, x, z, r, l, total));
    }

    /** Drops every fall waiting, with the levels they hold: the server has stopped (review of round 389). */
    static void clear() {
        FALLS.clear();
    }

    /** Whether falls are waiting: the flows' tick keeps running for them. */
    static boolean busy() {
        return !FALLS.isEmpty();
    }

    /** Works off up to {@link #EIGHTHS_A_TICK} eighths of the falls in this level, after each fall's delay. */
    static void tick(ServerLevel level) {
        if (FALLS.isEmpty()) return;
        int left = EIGHTHS_A_TICK, looks = LOOKS_A_TICK;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (Iterator<Fall> it = FALLS.iterator(); it.hasNext() && left > 0 && looks > 0; ) {
            Fall f = it.next();
            if (f.level != level) continue;
            if (f.wait > 0) {
                f.wait--;
                continue;
            }
            while (!f.done() && left > 0 && looks > 0) {
                int k = ConeRule.scatter(f.at, f.n, f.step);
                int dx = k % f.side - f.reach, dz = k / f.side - f.reach;
                looks--;
                if (f.share[k] > f.pass) {
                    f.any = true;
                    left--;
                    int put = lay(level, m, f.x + dx, f.z + dz, 1);
                    f.laid += put;
                    f.lost += 1 - put;
                }
                if (++f.at >= f.n) {
                    // A pass is over: the next gives the next eighth, and a pass that gave none ends the fall.
                    f.at = 0;
                    f.pass = f.any ? f.pass + 1 : -1;
                    f.any = false;
                }
            }
            if (f.done()) {
                GeysersMod.LOGGER.info("CONE_FALL done at {}, {}: {} eighths laid, {} lost, {} over the column cap",
                        f.x, f.z, f.laid, f.lost, f.over);
                it.remove();
            }
        }
    }

    /** The top of a column whose top block is {@code top} at {@code y}, eighths. */
    private static int eighths(BlockState top, int y) {
        return 8 * y + (top.is(ModBlocks.BASALT_LAYER.get()) ? top.getValue(BasaltLayerBlock.LAYERS) : 8);
    }

    /** The top of the column at {@code (x, z)}, eighths. */
    private static int topOf(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        return eighths(level.getBlockState(m.set(x, y, z)), y);
    }

    /** Lays {@code e} eighths of tephra on a column; returns the eighths laid. */
    private static int lay(ServerLevel level, BlockPos.MutableBlockPos m, int x, int z, int e) {
        if (!Loaded.near(level, x, z, 1)) return 0;
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        m.set(x, y, z);
        BlockState top = level.getBlockState(m);
        if (!top.getFluidState().isEmpty() || top.hasBlockEntity() || PlayerBuilt.contains(level, m)) return 0;
        // Tephra does not pile up on a column that stands alone: beside a molten vent only the few set columns would
        // take the fall and grow into pillars (round 428).
        if (ConeRule.standsAlone(eighths(top, y), topOf(level, m, x + 1, z), topOf(level, m, x - 1, z),
                topOf(level, m, x, z + 1), topOf(level, m, x, z - 1))) return 0;
        m.set(x, y, z);
        int laid = 0;
        if (top.is(ModBlocks.BASALT_LAYER.get())) {
            int have = top.getValue(BasaltLayerBlock.LAYERS);
            if (have < 8) {
                int add = Math.min(e, 8 - have);
                level.setBlock(m, top.setValue(BasaltLayerBlock.LAYERS, have + add).setValue(BasaltLayerBlock.SMOOTH, false),
                        Block.UPDATE_CLIENTS);
                laid += add;
            }
        } else if (!top.isFaceSturdy(level, m, Direction.UP) || top.is(ModBlocks.MOLTEN_LAVA.get())) {
            return 0;
        }
        while (laid < e) {
            m.move(Direction.UP);
            BlockState above = level.getBlockState(m);
            boolean free = above.isAir() || above.is(Blocks.SNOW) || (TerrainProbe.isVegetation(above) && above.getFluidState().isEmpty());
            if (!free || above.hasBlockEntity() || PlayerBuilt.contains(level, m)) break;
            int n = Math.min(8, e - laid);
            BlockState s = n == 8 ? TfcCompat.translate(level, m.immutable(), Blocks.BASALT.defaultBlockState())
                    : ModBlocks.BASALT_LAYER.get().defaultBlockState().setValue(BasaltLayerBlock.LAYERS, n);
            level.setBlock(m, s, Block.UPDATE_CLIENTS);
            laid += n;
        }
        return laid;
    }

    /**
     * A lid's blast digs the crater out (round 389): in every column within {@code rLake} of {@code (x, z)} whose top
     * is no higher than the old spill level and a little over (the lake's face, not the rim), the set lava and crusted
     * lava over its dug floor ({@link ConeRule#bowlFloor}: the old floor in the middle, rising to the spill level at the
     * lake's edge) is taken away from the top down, as far as such rock goes; a block a player placed, or a column a
     * running flow answers for, stops it. Returns the eighths dug out, for the fall round the rim.
     */
    static int digCrater(ServerLevel level, int x, int z, double rLake, int floorY, int spillY) {
        return digCrater(level, x, z, rLake, floorY, spillY, 0, 0, null);
    }

    /** Blocks a waking's blast cuts at most from the top of a wall column it widens the crater into, a block a widening. */
    static final int WALL_CUT = 2;
    /** The most blocks one waking's rampart lays round a crater's lip. */
    static final int MOST_RAMPART = 1500;

    /**
     * The same, for a dormant crater waking (round 395, the owner's E2): the blast throws out part of the crater's
     * inside as well as its lake's lid, so the bowl goes {@code deepen} blocks under the old floor in the middle, the
     * crater's own rock dug as well as set lava ({@link ConeRule#digsWaking}), and the wall is cut back by
     * {@code widen} blocks past the old lake, at most {@link #WALL_CUT} blocks a widening from each wall column's top
     * and never under a block over the old spill level, so the rim's notch is not lowered. With both 0, as before. The
     * columns in {@code melt} (as {@link LavaLakes#col} packs them; null for none) hold melt and are left alone.
     */
    static int digCrater(ServerLevel level, int x, int z, double rLake, int floorY, int spillY, int deepen, int widen,
                         it.unimi.dsi.fastutil.longs.LongOpenHashSet melt) {
        double rOut = rLake + Math.max(0, widen);
        boolean waking = deepen > 0 || widen > 0;
        int r = (int) Math.ceil(rOut);
        if (r < 1 || !Loaded.near(level, x, z, r + 1)) return 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int dug = 0, blocks = 0;
        for (int dz = -r; dz <= r && blocks < MOST_DUG; dz++) {
            for (int dx = -r; dx <= r && blocks < MOST_DUG; dx++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d > rOut) continue;
                int cx = x + dx, cz = z + dz;
                if (LavaFlows.owns(level, cx, cz) || melt != null && melt.contains(LavaLakes.col(cx, cz))) continue;
                int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz) - 1;
                boolean wall = d > rLake;
                int floor;
                if (wall) {
                    // The wall the blast widens the crater into: its top few blocks, never down to the notch's level.
                    if (y <= spillY + 1) continue;
                    floor = Math.max(spillY + 2, y - WALL_CUT * widen + 1);
                } else {
                    if (y > spillY + com.jeladastudios.ftsgeology.volcano.lava.CraterBook.RISE) continue;
                    // The floor's top block deepen under the old one (the old floor block is dug where it deepens).
                    floor = ConeRule.bowlFloor(d, rLake, deepen > 0 ? floorY - deepen + 1 : floorY, spillY);
                }
                for (; y >= floor && blocks < MOST_DUG; y--) {
                    m.set(cx, y, cz);
                    BlockState s = level.getBlockState(m);
                    // Waking, the blast throws out the old lake's melt under its lid as well (round 395, E2): left, it
                    // kept the crater's floor up where the lid had been, and the crater did not deepen.
                    boolean lid = LavaFlow.lidRock(s) || waking && s.is(ModBlocks.MOLTEN_LAVA.get());
                    boolean dig = waking ? ConeRule.digsWaking(y, floor, lid, craterRock(level, m, s)) : ConeRule.digs(y, floor, lid);
                    if (!dig || PlayerBuilt.contains(level, m)) break;
                    dug += s.is(ModBlocks.BASALT_LAYER.get()) ? s.getValue(BasaltLayerBlock.LAYERS)
                            : s.is(ModBlocks.MOLTEN_LAVA.get()) ? s.getValue(MoltenLavaBlock.LAYERS) : 8;
                    level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    blocks++;
                }
            }
        }
        return dug;
    }

    /**
     * Whether a block is the crater's own rock a waking's blast may throw out (round 395, E2): a whole solid block with
     * no fluid and no block entity, no harder than deepslate's ores (obsidian, bedrock and the like stay), and no
     * molten lava (that is the lake's, not the crater's).
     */
    static boolean craterRock(ServerLevel level, BlockPos pos, BlockState s) {
        if (s.isAir() || !s.getFluidState().isEmpty() || s.hasBlockEntity() || s.is(ModBlocks.MOLTEN_LAVA.get())) return false;
        float hard = s.getDestroySpeed(level, pos);
        return hard >= 0.0F && hard < 10.0F && s.isCollisionShapeFullBlock(level, pos);
    }

    /**
     * A waking's spatter rampart round a crater's lake (round 395, the owner's E2): every column in the ring round a
     * lake of radius {@code rLake} at {@code (x, z)}, from a block inside its edge to {@link ConeRule#LIP_W} past the
     * crater widened to {@code rWide}, that stands under the new lip {@code lipY} is raised towards it
     * ({@link ConeRule#rampart}), as basalt layers and basalt (scoria and spatter), so that the lake is held again inside
     * the new lip. Laid at once, before the pit is looked for again, at most {@link #MOST_RAMPART} blocks. Returns the
     * eighths laid.
     */
    static int rampart(ServerLevel level, int x, int z, double rLake, double rWide, int lipY, int lip) {
        double rIn = rLake - 1.0, rOut = rWide + ConeRule.LIP_W;
        int r = (int) Math.ceil(rOut);
        if (lip < 1 || !Loaded.near(level, x, z, r + 1)) return 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int laid = 0;
        for (int dz = -r; dz <= r && laid < 8 * MOST_RAMPART; dz++) {
            for (int dx = -r; dx <= r && laid < 8 * MOST_RAMPART; dx++) {
                double d = Math.sqrt(dx * dx + dz * dz);
                int cx = x + dx, cz = z + dz;
                if (d <= rIn || d > rOut || LavaFlows.owns(level, cx, cz)) continue;
                // The column's top block, in the levels the pit's floor and spill are measured in.
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz) - 1;
                int e = ConeRule.rampart(d, rIn, rOut, top, lipY, lip);
                if (e > 0) laid += lay(level, m, cx, cz, e);
            }
        }
        return laid;
    }

    /** The same round a single low spot of the rim ({@code (x, z)}, the pit's notch), a disc of a block and a half. */
    static int rampartAt(ServerLevel level, int x, int z, int lipY, int lip) {
        if (lip < 1 || !Loaded.near(level, x, z, 3)) return 0;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int laid = 0;
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                if (dx * dx + dz * dz > 2 || LavaFlows.owns(level, x + dx, z + dz)) continue;
                int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz) - 1;
                if (top >= lipY) continue;
                laid += lay(level, m, x + dx, z + dz, 8 * Math.min(lipY - top, lip + 1));
            }
        }
        return laid;
    }
}
