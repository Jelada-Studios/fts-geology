// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
 * What the caldera preview's bombs and dust are hidden behind, on the client, and the small eruptions' bombs too
 * (ClientVolcanoBombs): the coarse ground the server sends (CalderaGround round a caldera's vent, a near square and a
 * wider far one, each sent again as more of it is worked out; SummitGround round an erupting summit, out past where
 * its bombs come down), the loaded chunks' own heights where there are any, and the blocks right round the viewer.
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
 *
 * <p>The squares are kept each by its own key (the caldera's seed and layer, a summit's place) and read finest first
 * where no chunk is loaded: one ground, whichever eruption's bombs are tested against it, so the skyline and the walk
 * are worked out once a tick for all of them. A caldera's squares go when its scene does or another's come; a summit's
 * are kept, the last {@link #SUMMIT_SQUARES} of them, until the player leaves the world they were sent in.</p>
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

    /** One square of heights the server sent, by its key: its seed (a summit's, its place) and its layer. */
    private record Square(long seed, int layer, int cell, CalderaSight.Grid grid) {}

    /** The squares held, finest first (the near caldera square before its far one, a summit's before either). */
    private static final java.util.List<Square> SQUARES = new java.util.ArrayList<>();
    /** At most this many summits' squares are kept, the latest. */
    private static final int SUMMIT_SQUARES = 8;
    /** The caldera scene the caldera squares held are for. */
    private static long calderaSeed = Long.MIN_VALUE;
    /** The level the squares held were sent in: another (a world left, another dimension) has none of them. */
    private static ClientLevel squaresLevel;
    /** Counts the squares come in or gone, so what is drawn or read from them is made again when one does. */
    private static int version;
    /** The game tick and level the ground was last ticked for: once a tick, whoever asks. */
    private static long tickedAt = Long.MIN_VALUE;
    private static ClientLevel tickedLevel;

    static int version() {
        return version;
    }

    /**
     * The ground's height a caldera's squares give here, the near one first; NaN where neither knows it. For the
     * eruptions' clouds' coarse mask (ClientCalderaPreview.refreshCoarse), which lays its ground as it always has: a
     * summit's square is for the bombs' sight lines.
     */
    static double heightAt(double x, double z) {
        return heightAt(x, z, false);
    }

    /** The ground's height the squares give here, the finest first, a summit's with them or not; NaN where none knows. */
    private static double heightAt(double x, double z, boolean summits) {
        for (int i = 0; i < SQUARES.size(); i++) {
            Square s = SQUARES.get(i);
            if (!summits && s.layer() == CalderaGroundPacket.SUMMIT) continue;
            double h = s.grid().at(x, z);
            if (!Double.isNaN(h)) return h;
        }
        return Double.NaN;
    }
    /**
     * The highest any square knows while a caldera's are held (they reach some kilometres every way), or
     * Integer.MIN_VALUE: a summit's square alone says nothing of the hills past it, and the line is then read up to the
     * top of the world.
     */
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
     * falls back to the old test while a skyline is read again. With the squares each was read for.
     */
    private static com.jeladastudios.ftsgeology.volcano.preview.HorizonSight shown =
            new com.jeladastudios.ftsgeology.volcano.preview.HorizonSight(),
            reading = new com.jeladastudios.ftsgeology.volcano.preview.HorizonSight();
    private static long shownSince, readingSince;
    private static int readingVersion = -1, shownVersion = -1;
    /**
     * How far the eye may move from where the skyline in use was read before another is read, blocks, along the ground and
     * up; how far before the one in use is not answered from at all; and how long a skyline is kept anyway, ticks.
     */
    private static final double HORIZON_MOVE = 4, HORIZON_CLIMB = 1, HORIZON_TRUSTED = 24, HORIZON_TRUSTED_CLIMB = 6;
    private static final int HORIZON_KEEP = 200;
    /** Directions read a tick: the whole skyline in twelve ticks. */
    private static final int HORIZON_BINS_A_TICK = 60;
    /** What reading the skyline cost since the last report (eruptionCloudTimings). */
    private static long horizonNanos, horizonRead, fromLoaded, fromGrid, fromNone;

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
                "skyline %.1f ms (%d directions; heights from loaded chunks %d, the squares %d, none %d)",
                horizonNanos / 1e6, horizonRead, fromLoaded, fromGrid, fromNone);
        fromLoaded = fromGrid = fromNone = 0;
        horizonNanos = 0;
        horizonRead = 0;
        return r;
    }
    private static final BlockPos.MutableBlockPos AT = new BlockPos.MutableBlockPos();

    static {
        NEAR_SIGHT.defaultReturnValue(-1);
    }

    private ClientCalderaGround() {}

    /**
     * A square of heights has come: a caldera's (another scene's, and the last scene's go), or a summit's (the oldest
     * of them going past {@link #SUMMIT_SQUARES}). One with the same key as one held takes its place.
     */
    public static void receive(CalderaGroundPacket packet) {
        ClientLevel level = net.minecraft.client.Minecraft.getInstance().level;
        if (level != squaresLevel) {
            SQUARES.clear();
            calderaSeed = Long.MIN_VALUE;
            squaresLevel = level;
        }
        boolean summit = packet.layer() == CalderaGroundPacket.SUMMIT;
        if (!summit && packet.seed() != calderaSeed) {
            SQUARES.removeIf(s -> s.layer() != CalderaGroundPacket.SUMMIT);
            calderaSeed = packet.seed();
        }
        // A summit may have two: the fine one of its waking round its vent, and the coarse one of its eruption out to its
        // bombs' reach. Each takes the place only of its own kind (they are read finest first).
        SQUARES.removeIf(s -> s.seed() == packet.seed() && s.layer() == packet.layer()
                && (!summit || s.cell() == packet.cell()));
        CalderaSight.Grid g = new CalderaSight.Grid(packet.originX(), packet.originZ(), packet.cells(), packet.cell(),
                packet.heights());
        SQUARES.add(new Square(packet.seed(), packet.layer(), packet.cell(), g));
        if (summit) {
            int summits = 0;
            for (Square s : SQUARES) if (s.layer() == CalderaGroundPacket.SUMMIT) summits++;
            for (int i = 0; i < SQUARES.size() && summits > SUMMIT_SQUARES; i++) {
                if (SQUARES.get(i).layer() != CalderaGroundPacket.SUMMIT) continue;
                SQUARES.remove(i--);
                summits--;
            }
        }
        // Finest first; as they came among the same.
        SQUARES.sort(java.util.Comparator.comparingInt(Square::cell));
        squaresChanged();
    }

    /** The squares changed: counted, and the highest a caldera's say worked out again. */
    private static void squaresChanged() {
        version++;
        boolean caldera = false;
        int top = Integer.MIN_VALUE;
        for (Square s : SQUARES) {
            top = Math.max(top, s.grid().highest());
            if (s.layer() != CalderaGroundPacket.SUMMIT) caldera = true;
        }
        highest = caldera ? top : Integer.MIN_VALUE;
    }

    /** The caldera scene is over or the player left it: its squares go, and the walk and the skyline start again. */
    static void clear() {
        SQUARES.removeIf(s -> s.layer() != CalderaGroundPacket.SUMMIT);
        calderaSeed = Long.MIN_VALUE;
        squaresChanged();
        NEAR_SIGHT.clear();
        nearX = Double.NaN;
        nearCeiling = Integer.MAX_VALUE;
        shown.restart(Double.NaN, 0, 0);
        reading.restart(Double.NaN, 0, 0);
        tickedAt = Long.MIN_VALUE;
    }

    /** The player left the world: every square goes, the summits' too. */
    static void forgetAll() {
        clear();
        SQUARES.clear();
        squaresLevel = null;
        tickedLevel = null;
        squaresChanged();
    }

    /**
     * Once a tick: the near walk's answers are kept while the eye stays within a block, and for a second at most; when
     * they are thrown away, the highest block round the eye is found again. Asked again in the same tick (the caldera's
     * bombs and the small eruptions' both test against this ground), it does nothing more.
     */
    static void tick(ClientLevel level, Vec3 eye, long gameTime) {
        if (gameTime == tickedAt && level == tickedLevel) return;
        tickedAt = gameTime;
        tickedLevel = level;
        boolean pack = ShaderWater.packInUse();
        if (pack != blockwise) {
            // The ground is read another way from now on: what was found the old way is not kept.
            blockwise = pack;
            nearX = Double.NaN;
            version++;
        }
        if (level != squaresLevel && squaresLevel != null) {
            // Another world: the squares were the last one's.
            SQUARES.clear();
            calderaSeed = Long.MIN_VALUE;
            squaresLevel = null;
            squaresChanged();
        }
        tickHorizon(level, eye, gameTime);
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
    private static void tickHorizon(ClientLevel level, Vec3 eye, long gameTime) {
        // The one in use is due another when the eye has moved off it, the squares changed, or it is old.
        boolean due = Double.isNaN(shown.eyeX()) || moved(shown, eye, HORIZON_MOVE, HORIZON_CLIMB)
                || version != shownVersion || gameTime - shownSince >= HORIZON_KEEP
                || gameTime < shownSince;
        if (!due) return;
        // The one being read is begun again only when it was read for somewhere else than near the eye, or for other
        // squares: an eye that keeps moving still gets one whole, a little behind it.
        boolean restart = Double.isNaN(reading.eyeX())
                || moved(reading, eye, HORIZON_TRUSTED / 2, HORIZON_TRUSTED_CLIMB / 2)
                || version != readingVersion || gameTime < readingSince;
        if (restart) {
            reading.restart(eye.x, eye.y, eye.z);
            readingVersion = version;
            readingSince = gameTime;
        }
        HEIGHTS.use(level);
        HEIGHTS.counting = true;
        HEIGHTS.farOnly = !blockwise;
        long t0 = System.nanoTime();
        try {
            for (int n = 0; n < HORIZON_BINS_A_TICK; n++) {
                int bin = reading.nextUnread();
                if (bin < 0) break;
                reading.readBin(bin, HEIGHTS);
                horizonRead++;
            }
        } finally {
            HEIGHTS.counting = false;
            HEIGHTS.farOnly = false;
        }
        horizonNanos += System.nanoTime() - t0;
        if (reading.complete()) {
            com.jeladastudios.ftsgeology.volcano.preview.HorizonSight t = shown;
            shown = reading;
            reading = t;
            shownVersion = readingVersion;
            shownSince = readingSince;
            reading.restart(Double.NaN, 0, 0);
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
    static double ground(ClientLevel level, double x, double z) {
        HEIGHTS.use(level);
        return HEIGHTS.at(x, z);
    }

    /**
     * Whether the land the game itself draws, the loaded chunks and the blocks round the eye, is read for what it hides.
     * Only under a shader pack: without one the puffs are drawn against the game's own depth, which hides them pixel by
     * pixel, and reading it here as well hid more than it should. A heightmap counts leaves and the walk stopped at any
     * leaf, so in a wood a whole trail went out that was to be seen between the leaves, and the treetops round a
     * clearing cut every trail off some degrees over the mountain it rose from.
     */
    private static boolean blockwise = true;

    /**
     * Whether everything that can stand before a puff is drawn with a depth the puffs' shader reads: the game's own
     * land, and Distant Horizons' past it. Then no line of sight is asked for a puff at all; the land cuts it along its
     * own edge. Not under a shader pack, whose depth cannot be relied on alone, nor without Distant Horizons, where the
     * hills past the loaded chunks are not drawn but still hide what is behind them.
     */
    static boolean drawnLandHides() {
        return !blockwise && CalderaCloudShader.puff() != null
                && com.jeladastudios.ftsgeology.compat.dh.DhDepth.now() != null;
    }

    /** How much of a puff is in sight past the land, 0 to 1: all of it where the land drawn hides it by itself. */
    static float puffSight(ClientLevel level, Vec3 eye, double x, double y, double z, double radius) {
        return drawnLandHides() ? 1 : sight(level, eye, x, y, z, radius);
    }

    /**
     * How much of a puff is in sight from the eye, 0 to 1: the blocks round the eye, then the ground on to it.
     *
     * @param radius how far the puff reaches each way from the point, blocks
     */
    static float sight(ClientLevel level, Vec3 eye, double x, double y, double z, double radius) {
        double dx = x - eye.x, dy = y - eye.y, dz = z - eye.z;
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1) return 1;
        float walk = blockwise ? nearSight(level, eye, dx / length, dy / length, dz / length, length) : 1;
        if (walk <= 0) return 0;
        // The skyline read round the eye, where it answers: the eye it was read from moves less than a few blocks before
        // it is read again.
        if (shown.complete() && !moved(shown, eye, HORIZON_TRUSTED, HORIZON_TRUSTED_CLIMB)) {
            float past = shown.visibility(x, y, z, radius, eye.x, eye.y, eye.z);
            if (!Float.isNaN(past)) return walk * past;
        }
        HEIGHTS.use(level);
        HEIGHTS.farOnly = !blockwise;
        boolean known = highest != Integer.MIN_VALUE;
        double ceiling = known ? highest + HEADROOM : level.getMaxBuildHeight();
        float past = CalderaSight.visibility(HEIGHTS, ceiling, eye.x, eye.y, eye.z, x, y, z, NEAR, radius);
        HEIGHTS.farOnly = false;
        return walk * past;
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
     * The heights the line is read against: a loaded chunk's own, else the finest square's that covers the point.
     * (Distant Horizons' far ground was tried in round 259: asked on the render thread, its column reads froze the
     * client.)
     */
    private static final class Heights implements CalderaSight.Ground {
        ClientLevel level;

        void use(ClientLevel level) {
            this.level = level;
        }

        /** Whether what is read is counted for the timings line: while the skyline is read. */
        boolean counting;
        /** Whether a loaded chunk is taken for no ground at all: its land is hidden behind by the game's own depth. */
        boolean farOnly;

        @Override
        public double at(double x, double z) {
            int bx = Mth.floor(x), bz = Mth.floor(z);
            if (loaded(level, bx >> 4, bz >> 4)) {
                if (farOnly) return Double.NaN;
                if (counting) fromLoaded++;
                return level.getHeight(Heightmap.Types.MOTION_BLOCKING, bx, bz);
            }
            // The squares sent in another world are not this one's.
            double g = level == squaresLevel ? heightAt(x, z, true) : Double.NaN;
            if (counting) {
                if (Double.isNaN(g)) fromNone++;
                else fromGrid++;
            }
            return g;
        }
    }
}
