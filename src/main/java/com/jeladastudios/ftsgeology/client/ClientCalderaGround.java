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
    /**
     * The skyline round the eye (HorizonSight), two of them: the one answered from, read whole, and the one being read a
     * few directions a tick for where the eye is now. The answered one is kept until the new one is whole, so no puff
     * falls back to the old test while a skyline is read again. With the scene and squares each was read for.
     */
    private static com.jeladastudios.ftsgeology.volcano.preview.HorizonSight shown =
            new com.jeladastudios.ftsgeology.volcano.preview.HorizonSight(),
            reading = new com.jeladastudios.ftsgeology.volcano.preview.HorizonSight();
    private static long shownSeed = Long.MIN_VALUE, readingSeed = Long.MIN_VALUE, shownSince, readingSince, unknownSince;
    private static int readingVersion = -1, shownVersion = -1;
    /**
     * How far the eye may move from where the skyline in use was read before another is read, blocks, along the ground and
     * up; how far before the one in use is not answered from at all; and how long a skyline is kept anyway, ticks.
     */
    private static final double HORIZON_MOVE = 4, HORIZON_CLIMB = 1, HORIZON_TRUSTED = 24, HORIZON_TRUSTED_CLIMB = 6;
    private static final int HORIZON_KEEP = 200;
    /** Directions read a tick: the whole skyline in twelve ticks. */
    private static final int HORIZON_BINS_A_TICK = 60;
    /** Time a tick Distant Horizons may be asked for, nanoseconds; past it the coarse heights stand in until the next. */
    private static final long DH_NANOS_A_TICK = 1_000_000;
    /** What reading the skyline cost since the last report (eruptionCloudTimings). */
    private static long horizonNanos, horizonRead, dhAsked, fromLoaded, fromDh, fromGrid, fromNone;

    /**
     * Whether the client holds a chunk with its blocks. Its own {@code hasChunk} says yes for one it does not hold, an
     * empty chunk standing in, whose heightmap reads the bottom of the world: every hill past the loaded chunks was
     * taken for a pit, and smoke behind a mountain out there showed through it.
     */
    static boolean loaded(ClientLevel level, int cx, int cz) {
        var c = level.getChunkSource().getChunk(cx, cz, false);
        return c != null && !(c instanceof net.minecraft.world.level.chunk.EmptyLevelChunk);
    }

    /** The skyline's cost since the last time this was asked, for the timings line; and starts counting again. */
    static String skylineReport() {
        String r = String.format(java.util.Locale.ROOT,
                "skyline %.1f ms (%d directions, %d asks of Distant Horizons; heights from loaded chunks %d, Distant Horizons %d, squares %d, none %d)",
                horizonNanos / 1e6, horizonRead, dhAsked, fromLoaded, fromDh, fromGrid, fromNone);
        fromLoaded = fromDh = fromGrid = fromNone = 0;
        horizonNanos = 0;
        horizonRead = 0;
        dhAsked = 0;
        return r;
    }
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
        shown.restart(Double.NaN, 0, 0);
        reading.restart(Double.NaN, 0, 0);
        shownSeed = Long.MIN_VALUE;
        readingSeed = Long.MIN_VALUE;
        HEIGHTS.dhCells.clear();
        HEIGHTS.dhUnknown.clear();
        com.jeladastudios.ftsgeology.compat.dh.DhHeights.forget();
    }

    /**
     * Once a tick: the near walk's answers are kept while the eye stays within a block, and for a second at most; when
     * they are thrown away, the highest block round the eye is found again.
     */
    static void tick(ClientLevel level, Vec3 eye, long gameTime, long sceneSeed) {
        tickHorizon(level, eye, gameTime, sceneSeed);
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
     * Reads the skyline a few directions a tick: again from the start when the eye has moved, the squares of heights
     * have come in, or it is some seconds old (the loaded ground changes, a bomb's crater, a chunk come in).
     */
    private static void tickHorizon(ClientLevel level, Vec3 eye, long gameTime, long sceneSeed) {
        // The one in use is due another when the eye has moved off it, the squares or the scene changed, or it is old.
        boolean due = Double.isNaN(shown.eyeX()) || moved(shown, eye, HORIZON_MOVE, HORIZON_CLIMB)
                || sceneSeed != shownSeed || version != shownVersion || gameTime - shownSince >= HORIZON_KEEP
                || gameTime < shownSince;
        if (!due) return;
        // The one being read is begun again only when it was read for somewhere else than near the eye, or for other
        // squares: an eye that keeps moving still gets one whole, a little behind it.
        boolean restart = Double.isNaN(reading.eyeX())
                || moved(reading, eye, HORIZON_TRUSTED / 2, HORIZON_TRUSTED_CLIMB / 2)
                || sceneSeed != readingSeed || version != readingVersion || gameTime < readingSince;
        if (restart) {
            reading.restart(eye.x, eye.y, eye.z);
            readingSeed = sceneSeed;
            readingVersion = version;
            readingSince = gameTime;
            // Distant Horizons fills its far ground in as it goes: a cell it had nothing for is asked again, now and then.
            if (gameTime - unknownSince >= HORIZON_KEEP || gameTime < unknownSince) {
                HEIGHTS.dhUnknown.clear();
                unknownSince = gameTime;
            }
        }
        HEIGHTS.use(level, sceneSeed);
        HEIGHTS.dhUntil = System.nanoTime() + DH_NANOS_A_TICK;
        HEIGHTS.dh = true;
        long t0 = System.nanoTime();
        try {
            for (int n = 0; n < HORIZON_BINS_A_TICK; n++) {
                int bin = reading.nextUnread();
                if (bin < 0) break;
                reading.readBin(bin, HEIGHTS);
                horizonRead++;
            }
        } finally {
            HEIGHTS.dh = false;
        }
        horizonNanos += System.nanoTime() - t0;
        if (reading.complete()) {
            com.jeladastudios.ftsgeology.volcano.preview.HorizonSight t = shown;
            shown = reading;
            reading = t;
            shownSeed = readingSeed;
            shownVersion = readingVersion;
            shownSince = readingSince;
            reading.restart(Double.NaN, 0, 0);
            readingSeed = Long.MIN_VALUE;
        }
    }

    /** Whether the eye is farther from where a skyline was read than this along the ground, or than that up or down. */
    private static boolean moved(com.jeladastudios.ftsgeology.volcano.preview.HorizonSight h, Vec3 eye,
                                 double along, double climb) {
        double hx = eye.x - h.eyeX(), hz = eye.z - h.eyeZ();
        return hx * hx + hz * hz > along * along || Math.abs(eye.y - h.eyeY()) > climb;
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
        // The skyline read round the eye, where it answers for this eye's scene: the eye it was read from moves less than
        // a few blocks before it is read again.
        if (sceneSeed == shownSeed && shown.complete() && !moved(shown, eye, HORIZON_TRUSTED, HORIZON_TRUSTED_CLIMB)) {
            float past = shown.visibility(x, y, z, radius, eye.x, eye.y, eye.z);
            if (!Float.isNaN(past)) return walk * past;
        }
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
            if (!loaded(level, bx >> 4, bz >> 4)) break;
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

    /**
     * The heights the line is read against: a loaded chunk's own, else (for the skyline alone) Distant Horizons' far
     * ground, else the near square's, else the far one's.
     */
    private static final class Heights implements CalderaSight.Ground {
        ClientLevel level;
        CalderaSight.Grid near, far;

        void use(ClientLevel level, long sceneSeed) {
            this.level = level;
            boolean ours = sceneSeed == seed;
            this.near = ours ? ClientCalderaGround.near : null;
            this.far = ours ? ClientCalderaGround.far : null;
        }

        /**
         * Distant Horizons' ground past the loaded chunks, by cells of {@link #FAR_CELL} blocks (its column at the
         * cell's middle), once each: NaN kept as unknown. The far mountains a player sees are its, and a ridge falls
         * between the coarse squares' heights sixty-four blocks apart.
         */
        final it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap dhCells = new it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap();
        private static final int FAR_CELL = 8, FAR_KEPT = 400_000;
        /** Cells Distant Horizons had nothing for: not asked again until the set is cleared, every few seconds. */
        final it.unimi.dsi.fastutil.longs.LongOpenHashSet dhUnknown = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        /** Whether Distant Horizons is read: only while the skyline is read; landings and the current as before. */
        boolean dh;
        /** Until when this tick it may be asked (System.nanoTime). */
        long dhUntil;

        private double dh(int bx, int bz) {
            int cx = Math.floorDiv(bx, FAR_CELL), cz = Math.floorDiv(bz, FAR_CELL);
            long key = ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
            if (dhCells.containsKey(key)) return dhCells.get(key);
            if (dhUnknown.contains(key)) return Double.NaN;
            // Over this tick's time: unknown for now, asked on a later reading.
            if ((dhAsked & 15) == 0 && System.nanoTime() > dhUntil) return Double.NaN;
            dhAsked++;
            if (dhCells.size() > FAR_KEPT) dhCells.clear();
            if (dhUnknown.size() > FAR_KEPT) dhUnknown.clear();
            double h = com.jeladastudios.ftsgeology.compat.dh.DhHeights.top(level, cx * FAR_CELL + FAR_CELL / 2,
                    cz * FAR_CELL + FAR_CELL / 2);
            if (Double.isNaN(h)) dhUnknown.add(key);
            else dhCells.put(key, (float) h);
            return h;
        }

        @Override
        public double at(double x, double z) {
            int bx = Mth.floor(x), bz = Mth.floor(z);
            if (loaded(level, bx >> 4, bz >> 4)) {
                if (dh) fromLoaded++;
                return level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            }
            double d = dh ? dh(bx, bz) : Double.NaN;
            if (!Double.isNaN(d)) {
                fromDh++;
                return d;
            }
            double g = near == null ? Double.NaN : near.at(x, z);
            if (Double.isNaN(g) && far != null) g = far.at(x, z);
            if (dh) {
                if (Double.isNaN(g)) fromNone++;
                else fromGrid++;
            }
            return g;
        }
    }
}
