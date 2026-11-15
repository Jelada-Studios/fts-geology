package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.network.CalderaGroundPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaSight;
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.phys.Vec3;

/**
 * What the caldera preview's bombs and dust are hidden behind, on the client: the coarse ground round the vent the
 * server sends (CalderaGround, a near square and a wider far one, each sent again as more of it is worked out), the
 * loaded chunks' own heights where there are any, and the blocks right round the viewer.
 *
 * <p>The puffs are drawn after the level and tested against the depth the game leaves there; but Distant Horizons'
 * far terrain is not in that depth, and a shader pack may leave a depth of its own, so smoke kilometres off showed
 * through the hills in front of it. Here the line from the eye to a puff is tested against the ground itself
 * ({@link CalderaSight}), whatever draws the terrain: near the eye block by block for walls and roofs (full blocks,
 * and slabs, stairs, walls and the like where the line passes through their own shape, and leaves; glass lets the
 * sky through), farther on against the heights.</p>
 *
 * <p>The block-by-block walk is the dear part, so it is kept by direction while the eye stays put, and it stops where
 * the line has risen over every block near by (the top of the highest part of the chunks round the eye, found again
 * each time the eye moves).</p>
 */
public final class ClientCalderaGround {

    /** How far from the eye the line is walked block by block, blocks; past it, the heights are read. */
    private static final double NEAR = 32;
    /** Steps along that walk, blocks. */
    private static final double STEP = 0.8;
    /** The bins the near walk is kept by: lines this close in direction share it, radians. */
    private static final double BIN = Math.toRadians(1.0);
    /** Ground the heights do not show may stand this far over their highest, blocks. */
    private static final int HEADROOM = 48;

    private static long seed = Long.MIN_VALUE;
    /** The near square and the far one, each null till it comes. */
    private static CalderaSight.Grid near, far;
    /** Counts the squares come in, so what is drawn from them is made again when one does. */
    private static int version;

    static int version() {
        return version;
    }

    /** The ground's height the squares give here, the near one first; NaN where neither knows it. */
    static double heightAt(double x, double z) {
        CalderaSight.Grid n = near, f = far;
        double h = n == null ? Double.NaN : n.at(x, z);
        if (Double.isNaN(h) && f != null) h = f.at(x, z);
        return h;
    }
    /** The highest either square knows, or Integer.MIN_VALUE. */
    private static int highest = Integer.MIN_VALUE;

    /** The near walk's answers by direction, for the eye where it was when they were found. */
    private static final Int2FloatOpenHashMap NEAR_SIGHT = new Int2FloatOpenHashMap();
    private static double nearX = Double.NaN, nearY, nearZ;
    private static long nearSince;
    /** No block round the eye, within the walk's reach, stands as high as this. */
    private static int nearCeiling = Integer.MAX_VALUE;

    private static final Heights HEIGHTS = new Heights();
    private static final BlockPos.MutableBlockPos AT = new BlockPos.MutableBlockPos();

    static {
        NEAR_SIGHT.defaultReturnValue(-1);
    }

    private ClientCalderaGround() {}

    /** The heights of the preview with this seed have come. */
    public static void receive(CalderaGroundPacket packet) {
        if (packet.seed() != seed) {
            seed = packet.seed();
            near = null;
            far = null;
        }
        CalderaSight.Grid g = new CalderaSight.Grid(packet.originX(), packet.originZ(), packet.cells(), packet.cell(),
                packet.heights());
        if (packet.layer() == 0) near = g;
        else far = g;
        version++;
        highest = Math.max(near == null ? Integer.MIN_VALUE : near.highest(),
                far == null ? Integer.MIN_VALUE : far.highest());
    }

    static void clear() {
        seed = Long.MIN_VALUE;
        near = null;
        far = null;
        highest = Integer.MIN_VALUE;
        NEAR_SIGHT.clear();
        nearX = Double.NaN;
        nearCeiling = Integer.MAX_VALUE;
    }

    /**
     * Once a tick: the near walk's answers are kept while the eye stays within a block, and for a second at most; when
     * they are thrown away, the highest block round the eye is found again.
     */
    static void tick(ClientLevel level, Vec3 eye, long gameTime) {
        double dx = eye.x - nearX, dy = eye.y - nearY, dz = eye.z - nearZ;
        if (Double.isNaN(nearX) || dx * dx + dy * dy + dz * dz > 0.75 * 0.75 || gameTime - nearSince >= 20
                || gameTime < nearSince) {
            NEAR_SIGHT.clear();
            nearX = eye.x;
            nearY = eye.y;
            nearZ = eye.z;
            nearSince = gameTime;
            nearCeiling = ceiling(level, eye);
        }
    }

    /**
     * The top of the highest part of any chunk within the walk's reach of the eye (from the chunks' own record of which
     * of their sixteen-block parts hold anything): no block on the walk stands higher. Where a chunk there is not
     * loaded, the walk stops at it anyway.
     */
    private static int ceiling(ClientLevel level, Vec3 eye) {
        int r = (int) Math.ceil(NEAR) + 1;
        int x0 = Mth.floor(eye.x - r) >> 4, x1 = Mth.floor(eye.x + r) >> 4;
        int z0 = Mth.floor(eye.z - r) >> 4, z1 = Mth.floor(eye.z + r) >> 4;
        int top = level.getMinBuildHeight();
        for (int cx = x0; cx <= x1; cx++) {
            for (int cz = z0; cz <= z1; cz++) {
                LevelChunk c = level.getChunkSource().getChunk(cx, cz, false);
                if (c == null) continue;
                int part = c.getHighestFilledSectionIndex();
                if (part >= 0) top = Math.max(top, (c.getSectionYFromSectionIndex(part) << 4) + 16);
            }
        }
        return top;
    }

    /**
     * The ground's top at a column, as a heightmap has it: the loaded chunk's own where it is loaded, the coarse
     * ground's elsewhere; NaN where neither is known.
     */
    static double ground(ClientLevel level, long sceneSeed, double x, double z) {
        HEIGHTS.use(level, sceneSeed);
        return HEIGHTS.at(x, z);
    }

    /**
     * How much of a puff is in sight from the eye, 0 to 1: the blocks round the eye, then the ground on to it.
     *
     * @param radius how far the puff reaches each way from the point, blocks
     */
    static float sight(ClientLevel level, long sceneSeed, Vec3 eye, double x, double y, double z, double radius) {
        double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1) return 1;
        float walk = nearSight(level, eye, dx / length, dy / length, dz / length, length);
        if (walk <= 0) return 0;
        HEIGHTS.use(level, sceneSeed);
        boolean known = sceneSeed == seed && highest != Integer.MIN_VALUE;
        double ceiling = known ? highest + HEADROOM : level.getMaxBuildHeight();
        return walk * CalderaSight.visibility(HEIGHTS, ceiling, eye.x, eye.y, eye.z, x, y, z, NEAR, radius);
    }

    /** Whether a block stands on the line within {@link #NEAR} of the eye: 0 if one does, 1 if not. */
    private static float nearSight(ClientLevel level, Vec3 eye, double ux, double uy, double uz, double length) {
        double reach = Math.min(NEAR, length - 1);
        boolean kept = reach >= NEAR;
        int key = 0;
        if (kept) {
            int yaw = (int) ((Math.atan2(uz, ux) + Math.PI) / BIN);
            int pitch = (int) ((Math.asin(Mth.clamp(uy, -1, 1)) + Math.PI / 2) / BIN);
            key = yaw * 1024 + pitch;
            float known = NEAR_SIGHT.get(key);
            if (known >= 0) return known;
        }
        float answer = 1;
        BlockPos.MutableBlockPos at = AT;
        int lastX = Integer.MIN_VALUE, lastY = 0, lastZ = 0;
        int ceiling = nearCeiling;
        for (double s = 0.6; s < reach; s += STEP) {
            int bx = Mth.floor(eye.x + ux * s), by = Mth.floor(eye.y + uy * s), bz = Mth.floor(eye.z + uz * s);
            if (bx == lastX && by == lastY && bz == lastZ) continue;
            lastX = bx;
            lastY = by;
            lastZ = bz;
            if (by >= ceiling) {
                // Over every block near by: rising, it stays so; falling, it may come down among them yet.
                if (uy >= 0) break;
                continue;
            }
            if (by < level.getMinBuildHeight() || by >= level.getMaxBuildHeight()) continue;
            if (!level.hasChunk(bx >> 4, bz >> 4)) break;
            at.set(bx, by, bz);
            BlockState state = level.getBlockState(at);
            // Leaves hide too (round 258): under a shader pack, where the puffs are not tested against the game's
            // depth, smoke was drawn over the crown of a tree a few blocks off; a crown is mostly leaf from there.
            if (state.isSolidRender(level, at) || state.is(net.minecraft.tags.BlockTags.LEAVES)
                    || state.canOcclude() && crosses(level, state, at, eye, ux, uy, uz, s)) {
                answer = 0;
                break;
            }
        }
        if (kept) NEAR_SIGHT.put(key, answer);
        return answer;
    }

    /**
     * Whether the line passes through a block's own shape, for one that is not a full block but hides what is behind
     * it where it stands (a slab, a stair, a wall): the stretch of the line through the block's cell set against it.
     */
    private static boolean crosses(ClientLevel level, BlockState state, BlockPos at, Vec3 eye,
                                   double ux, double uy, double uz, double s) {
        VoxelShape shape = state.getOcclusionShape(level, at);
        if (shape.isEmpty()) return false;
        double a = Math.max(0, s - 1.8), b = s + 1.8;
        Vec3 from = new Vec3(eye.x + ux * a, eye.y + uy * a, eye.z + uz * a);
        Vec3 to = new Vec3(eye.x + ux * b, eye.y + uy * b, eye.z + uz * b);
        return shape.clip(from, to, at) != null;
    }

    /** The heights the line is read against: a loaded chunk's own, else the near square's, else the far one's. */
    private static final class Heights implements CalderaSight.Ground {
        ClientLevel level;
        CalderaSight.Grid near, far;

        void use(ClientLevel level, long sceneSeed) {
            this.level = level;
            boolean ours = sceneSeed == seed;
            this.near = ours ? ClientCalderaGround.near : null;
            this.far = ours ? ClientCalderaGround.far : null;
        }

        @Override
        public double at(double x, double z) {
            int bx = Mth.floor(x), bz = Mth.floor(z);
            if (level.hasChunk(bx >> 4, bz >> 4)) return level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            double g = near == null ? Double.NaN : near.at(x, z);
            if (Double.isNaN(g) && far != null) g = far.at(x, z);
            return g;
        }
    }
}
