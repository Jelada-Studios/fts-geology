// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.GeysersMod;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * A lava flow the client makes up for itself, to see the smooth look before the server sends any (client-smooth design
 * section 11, step 1): a cone spreading from a point a few blocks before the player over the real ground at a set speed,
 * out to a set radius, where it stops. It is written into the client's store as the server's snapshots will be, one
 * every {@link #SNAP} ticks, so the rest of the client cannot tell it from a real one.
 *
 * <p>The ground is the client level's own, read once when the flow starts: the top of what blocks motion, with leaves
 * and trunks stepped through so that the lava does not lie on the trees. Each column's arrival is its distance from
 * the source over the speed. Its thickness rises behind the edge as a plastic toe, to {@link #THICK} blocks at
 * {@link #TOE} blocks behind it. Where the ground slopes the lava runs down it; on the flat it runs out from the source
 * near the edge and lies still further in. Its crust rises straight with the time since the lava came, so that the
 * crust ramp is seen from molten at the edge to set near the source; columns running down a slope are marked as a
 * channel and the outermost as the margin, to see those too. Nothing here is the server's, and nothing is kept.</p>
 */
public final class FakeLavaFlow {

    private FakeLavaFlow() {}

    /** The made-up flow's number in the store, clear of any the server will give. */
    public static final int ID = -306;
    /** Ticks between its snapshots, as the server's near ones will come. */
    static final int SNAP = 5;
    /** Its full thickness and the distance behind the edge it takes to reach it, in blocks. */
    static final double THICK = 0.6, TOE = 3.0;
    /** How far the lobes of its edge reach ahead and behind, in blocks. */
    static final double LOBE = 0.75;
    /** How far before the player its source lies, in blocks. */
    static final int AHEAD = 6;
    /** Ticks after the lava came to a column that its crust takes to set (state 0 to 255, straight). */
    static final int CRUST_TICKS = 600;

    private static boolean on;
    private static double speed;
    private static int radius, sx, sz;
    private static long lastSnap;
    private static boolean stopped;
    /** The columns: place, ground, distance from the source, the way down the ground and the way out from the source. */
    private static int count;
    private static int[] xs, zs;
    private static float[] ground, dist;
    private static byte[] down, out;

    public static boolean running() {
        return on;
    }

    public static int sourceX() { return sx; }

    public static int sourceZ() { return sz; }

    public static double speed() { return speed; }

    public static int radius() { return radius; }

    /** How many columns it covers, its ring ahead counted in. */
    public static int columns() { return count; }

    /** Leaves the flow, for a level that has gone; the store is cleared on its own. */
    static void forget() {
        on = false;
        count = 0;
    }

    public static void stop() {
        on = false;
        count = 0;
        ClientLavaFlows.remove(ID);
    }

    /**
     * Starts a flow at {@code speed} blocks a second out to {@code radius} blocks, from a point {@link #AHEAD} blocks
     * before {@code (px, pz)} along {@code (lookX, lookZ)}. The source's ground height.
     */
    public static int start(ClientLevel level, double px, double pz, double lookX, double lookZ, double speed, int radius) {
        stop();
        double len = Math.hypot(lookX, lookZ);
        if (len < 1e-3) { lookX = 1; lookZ = 0; len = 1; }
        sx = (int) Math.floor(px + lookX / len * AHEAD);
        sz = (int) Math.floor(pz + lookZ / len * AHEAD);
        FakeLavaFlow.speed = speed;
        FakeLavaFlow.radius = radius;
        int reach = radius + 3;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        Long2FloatOpenHashMap read = new Long2FloatOpenHashMap();
        read.defaultReturnValue(Float.NaN);
        for (int x = sx - reach; x <= sx + reach; x++) {
            for (int z = sz - reach; z <= sz + reach; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                read.put(FlowView.key(x, z), groundAt(level, x, z, m));
            }
        }
        float g0 = read.get(FlowView.key(sx, sz));
        if (Float.isNaN(g0)) g0 = (float) level.getSeaLevel();
        int n = 0, cap = (2 * reach + 1) * (2 * reach + 1);
        xs = new int[cap];
        zs = new int[cap];
        ground = new float[cap];
        dist = new float[cap];
        down = new byte[cap];
        out = new byte[cap];
        for (int x = sx - reach; x <= sx + reach; x++) {
            for (int z = sz - reach; z <= sz + reach; z++) {
                double d = Math.hypot(x - sx, z - sz);
                float g = read.get(FlowView.key(x, z));
                if (d > radius + 2.5 || Float.isNaN(g)) continue;
                xs[n] = x;
                zs[n] = z;
                ground[n] = g;
                dist[n] = (float) d;
                float gx = slope(read, x + 1, z, x - 1, z), gz = slope(read, x, z + 1, x, z - 1);
                down[n] = (byte) (Math.hypot(gx, gz) >= 0.25 ? LavaContour.dir16(-gx, -gz) : -1);
                out[n] = (byte) (d > 0 ? LavaContour.dir16(x - sx, z - sz) : 0);
                n++;
            }
        }
        count = n;
        long now = level.getGameTime();
        FlowView view = new FlowView(ID, now, (int) Math.floor(g0), true);
        view.noiseAmp = LOBE / speed * 20;
        for (int k = 0; k < n; k++) view.tile(xs[k], zs[k], true);
        ClientLavaFlows.put(view);
        on = true;
        stopped = false;
        // Twice, so that the snapshot before the first is the first.
        snapshot(view, now);
        snapshot(view, now);
        lastSnap = now;
        ClientLavaFlows.resetCounts();
        LavaMesh.resetCounts();
        GeysersMod.LOGGER.info("Fake lava flow at {} {}: {} columns, {} blocks a second, radius {}", sx, sz, n, speed, radius);
        return (int) Math.floor(g0);
    }

    static void tick(ClientLevel level) {
        if (!on) return;
        FlowView view = ClientLavaFlows.get(ID);
        if (view == null) {
            on = false;
            return;
        }
        long now = level.getGameTime();
        if (now - lastSnap < SNAP && now >= lastSnap) return;
        lastSnap = now;
        snapshot(view, now);
    }

    /**
     * Writes the flow as it is at {@code tick} into the store as one snapshot. Once the front has come to its radius the
     * ring ahead of it is no longer expected, as the server will say of a front that has stopped, and the edge holds
     * where it got to.
     */
    private static void snapshot(FlowView view, long tick) {
        view.beginSnapshot(tick, SNAP);
        double front = (tick - view.epoch) * speed / 20.0;
        boolean stop = front >= radius;
        if (stop) front = radius;
        for (int k = 0; k < count; k++) {
            FlowView.Tile t = view.tile(xs[k], zs[k], false);
            int i = (zs[k] & 15) << 4 | (xs[k] & 15);
            FlowView.Snapshot s = t.next;
            if (stop && !stopped && dist[k] > radius) s.arrive[i] = FlowView.NOT_EXPECTED;
            else if (!stopped) s.arrive[i] = (int) Math.round(dist[k] / speed * 20.0);
            double behind = front - dist[k];
            double thick = s.arrive[i] == FlowView.NOT_EXPECTED ? 0 : LavaContour.toe(behind, THICK, TOE);
            s.top[i] = (short) Math.round((ground[k] + thick - view.baseY) * 16);
            s.thick[i] = (byte) Math.min(127, Math.round(thick * 16));
            int dir, cls;
            if (down[k] >= 0 && thick > 0) {
                dir = down[k];
                cls = 8;
            } else if (thick > 0 && behind < 2 * TOE && !stop) {
                dir = out[k];
                cls = 6;
            } else {
                dir = 0;
                cls = 0;
            }
            s.vel[i] = (byte) (dir << 4 | cls);
            long age = s.arrive[i] == FlowView.NOT_EXPECTED ? -1 : tick - view.epoch - s.arrive[i];
            s.crust[i] = (byte) (thick > 0 && age > 0 ? Math.min(255, age * 255 / CRUST_TICKS) : 0);
            int bits = 0;
            if (thick > 0 && down[k] >= 0) bits |= LavaMesh.CHANNEL;
            if (thick > 0 && dist[k] > radius - 1.5) bits |= LavaMesh.MARGIN;
            s.bits[i] = (byte) bits;
        }
        if (stop) stopped = true;
        view.endSnapshot();
    }

    /** Half the difference of the ground at two places, 0 where either is not read. */
    private static float slope(Long2FloatOpenHashMap read, int x1, int z1, int x0, int z0) {
        float a = read.get(FlowView.key(x1, z1)), b = read.get(FlowView.key(x0, z0));
        return Float.isNaN(a) || Float.isNaN(b) ? 0f : 0.5f * (a - b);
    }

    /** The ground's top in a column: what blocks motion, through leaves and trunks. */
    private static float groundAt(ClientLevel level, int x, int z, BlockPos.MutableBlockPos m) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        for (int k = 0; k < 40 && y > level.getMinBuildHeight(); k++) {
            BlockState s = level.getBlockState(m.set(x, y - 1, z));
            if (!s.is(BlockTags.LEAVES) && !s.is(BlockTags.LOGS)) break;
            y--;
        }
        return y;
    }
}
