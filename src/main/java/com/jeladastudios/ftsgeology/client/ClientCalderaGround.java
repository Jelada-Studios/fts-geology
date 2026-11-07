package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.network.CalderaGroundPacket;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaSight;
import it.unimi.dsi.fastutil.ints.Int2FloatOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * What the caldera preview's bombs and dust are hidden behind, on the client: the coarse ground round the vent the
 * server sends (CalderaGround), the loaded chunks' own heights where there are any, and the blocks right round the
 * viewer.
 *
 * <p>The puffs are drawn after the level and tested against the depth the game leaves there; but Distant Horizons'
 * far terrain is not in that depth, and a shader pack may leave a depth of its own, so smoke kilometres off showed
 * through the hills in front of it. Here the line from the eye to a puff is tested against the ground itself
 * ({@link CalderaSight}), whatever draws the terrain: near the eye block by block for walls and roofs (only solid
 * blocks; glass and leaves let the sky through), farther on against the heights.</p>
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
    private static CalderaSight.Grid grid;

    /** The near walk's answers by direction, for the eye where it was when they were found. */
    private static final Int2FloatOpenHashMap NEAR_SIGHT = new Int2FloatOpenHashMap();
    private static double nearX = Double.NaN, nearY, nearZ;
    private static long nearSince;

    private static final Heights HEIGHTS = new Heights();
    private static final BlockPos.MutableBlockPos AT = new BlockPos.MutableBlockPos();

    static {
        NEAR_SIGHT.defaultReturnValue(-1);
    }

    private ClientCalderaGround() {}

    /** The heights of the preview with this seed have come. */
    public static void receive(CalderaGroundPacket packet) {
        seed = packet.seed();
        grid = new CalderaSight.Grid(packet.originX(), packet.originZ(), packet.cells(), packet.cell(), packet.heights());
    }

    static void clear() {
        seed = Long.MIN_VALUE;
        grid = null;
        NEAR_SIGHT.clear();
        nearX = Double.NaN;
    }

    /** The coarse ground of the preview with this seed, or null where it has not come (yet). */
    static CalderaSight.Grid grid(long sceneSeed) {
        return sceneSeed == seed ? grid : null;
    }

    /** Once a tick: the near walk's answers are kept while the eye stays within a block, and for a second at most. */
    static void tick(Vec3 eye, long gameTime) {
        double dx = eye.x - nearX, dy = eye.y - nearY, dz = eye.z - nearZ;
        if (Double.isNaN(nearX) || dx * dx + dy * dy + dz * dz > 0.75 * 0.75 || gameTime - nearSince >= 20
                || gameTime < nearSince) {
            NEAR_SIGHT.clear();
            nearX = eye.x;
            nearY = eye.y;
            nearZ = eye.z;
            nearSince = gameTime;
        }
    }

    /**
     * The ground's top at a column, as a heightmap has it: the loaded chunk's own where it is loaded, the coarse
     * ground's elsewhere; NaN where neither is known.
     */
    static double ground(ClientLevel level, long sceneSeed, double x, double z) {
        HEIGHTS.level = level;
        HEIGHTS.grid = grid(sceneSeed);
        return HEIGHTS.at(x, z);
    }

    /**
     * How much of a point is in sight from the eye, 0 to 1: the blocks round the eye, then the ground on to it.
     */
    static float sight(ClientLevel level, long sceneSeed, Vec3 eye, double x, double y, double z) {
        double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1) return 1;
        float near = nearSight(level, eye, dx / length, dy / length, dz / length, length);
        if (near <= 0) return 0;
        CalderaSight.Grid g = grid(sceneSeed);
        HEIGHTS.level = level;
        HEIGHTS.grid = g;
        double ceiling = g != null ? g.highest() + HEADROOM : level.getMaxBuildHeight();
        return near * CalderaSight.visibility(HEIGHTS, ceiling, eye.x, eye.y, eye.z, x, y, z, NEAR);
    }

    /** Whether a solid block stands on the line within {@link #NEAR} of the eye: 0 if one does, 1 if not. */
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
        for (double s = 0.6; s < reach; s += STEP) {
            int bx = Mth.floor(eye.x + ux * s), by = Mth.floor(eye.y + uy * s), bz = Mth.floor(eye.z + uz * s);
            if (bx == lastX && by == lastY && bz == lastZ) continue;
            lastX = bx;
            lastY = by;
            lastZ = bz;
            if (by < level.getMinBuildHeight() || by >= level.getMaxBuildHeight()) continue;
            if (!level.hasChunk(bx >> 4, bz >> 4)) break;
            at.set(bx, by, bz);
            if (level.getBlockState(at).isSolidRender(level, at)) {
                answer = 0;
                break;
            }
        }
        if (kept) NEAR_SIGHT.put(key, answer);
        return answer;
    }

    /** The heights the line is read against: a loaded chunk's own, else the coarse ground's. */
    private static final class Heights implements CalderaSight.Ground {
        ClientLevel level;
        CalderaSight.Grid grid;

        @Override
        public double at(double x, double z) {
            int bx = Mth.floor(x), bz = Mth.floor(z);
            if (level.hasChunk(bx >> 4, bz >> 4)) return level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            return grid == null ? Double.NaN : grid.at(x, z);
        }
    }
}
