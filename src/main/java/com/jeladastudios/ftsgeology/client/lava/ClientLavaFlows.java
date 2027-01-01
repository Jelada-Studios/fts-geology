// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.volcano.lava.LavaField;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Collection;

/**
 * The lava flows the client knows of, by flow, and the tick's look at their edges (client-smooth design sections 3.1
 * and 3.2): for every block the edge is crossing, the pixels it has reached by now. Cleared when the level changes, as
 * the eruptions are; a flow heard nothing of for {@code max(90, 3 * nextIn)} ticks is let go, as an eruption's state is.
 *
 * <p>The clock is the level's game time and the tick's part, slewed ({@link LavaClock}). The edge is laid out once a
 * tick from it, which is enough: a front seldom moves more than a pixel a tick.</p>
 *
 * <p>The server's flows come as {@code LavaFieldPacket}s ({@link #receive}): a delta starts a snapshot and sets the
 * columns it carries; a keyframe part sets whole tiles in all three snapshots held, so a tile just heard of is drawn as
 * it is without easing from nothing. A flow marked done is let go at once.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientLavaFlows {

    private ClientLavaFlows() {}

    /** How long a flow is kept without a snapshot, at the least, in ticks: the eruptions' grace. */
    private static final int GRACE_TICKS = 90;

    private static final Int2ObjectOpenHashMap<FlowView> FLOWS = new Int2ObjectOpenHashMap<>();
    private static ClientLevel heardIn;
    private static final LavaClock CLOCK = new LavaClock();

    /** What the packets brought: messages and bytes since the level was joined, and the last message's apply time. */
    static long packetsIn, bytesIn, keyPartsIn;
    static double applyMs, applyMax;
    private static boolean warned;
    /** Debug: field messages held back and the ticks left to hold them ({@code /ftsdebug lava hold}). */
    private static final java.util.ArrayList<byte[]> HELD = new java.util.ArrayList<>();
    private static int holdTicks;
    /** Pixels the edge took in last tick, and the most in a tick since the counts were reset. */
    static int pixelsAdded, pixelsMost;

    /** What the last tick's look at the edges took, and how many blocks the edges were crossing. */
    static double contourMs;
    static int crossing;
    /** Since the fake flow started: the sum and the most of the contour's milliseconds, and the ticks counted. */
    static double contourSum, contourMax;
    static long ticksCounted;

    public static Collection<FlowView> all() {
        return FLOWS.values();
    }

    public static FlowView get(int id) {
        return FLOWS.get(id);
    }

    public static void put(FlowView view) {
        FlowView old = FLOWS.put(view.flowId, view);
        if (old != null) old.close();
    }

    public static void remove(int id) {
        FlowView old = FLOWS.remove(id);
        if (old != null) old.close();
    }

    public static void clear() {
        for (FlowView v : FLOWS.values()) v.close();
        FLOWS.clear();
    }

    /** Starts the counts of what the edge costs afresh. */
    static void resetCounts() {
        pixelsMost = 0;
        contourSum = contourMax = 0;
        ticksCounted = 0;
    }

    /** The flows' clock: the level's game time and the part of a tick gone. */
    public static double now(ClientLevel level, float partialTick) {
        return CLOCK.now(level.getGameTime(), partialTick);
    }

    /**
     * Debug: holds every field message for the next {@code ticks} ticks, then puts them all in at once, in order, as a
     * connection that stalled would: the edge must hold at the ring ahead meanwhile and not jump when they come.
     */
    public static void hold(int ticks) {
        holdTicks = Math.max(0, ticks);
        if (holdTicks == 0) release();
    }

    private static void release() {
        java.util.List<byte[]> held = new java.util.ArrayList<>(HELD);
        HELD.clear();
        for (byte[] d : held) receive(d);
    }

    /** One field message from the server, on the client's main thread. */
    public static void receive(byte[] data) {
        if (holdTicks > 0) {
            HELD.add(data);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null) return;
        if (level != heardIn) {
            clear();
            FakeLavaFlow.forget();
            CLOCK.reset();
            heardIn = level;
        }
        long t0 = System.nanoTime();
        LavaField f;
        try {
            f = LavaField.decode(data);
        } catch (RuntimeException e) {
            if (!warned) GeysersMod.LOGGER.warn("A lava field message could not be read: {}", e.toString());
            warned = true;
            return;
        }
        packetsIn++;
        bytesIn += data.length;
        if ((f.flags & LavaField.DONE) != 0) {
            remove(f.flowId);
            return;
        }
        FlowView v = FLOWS.get(f.flowId);
        if (v == null) {
            v = new FlowView(f.flowId, f.tick, f.baseY, false);
            FLOWS.put(f.flowId, v);
        }
        apply(v, f);
        v.heardAt = level.getGameTime();
        applyMs = (System.nanoTime() - t0) / 1e6;
        applyMax = Math.max(applyMax, applyMs);
    }

    /**
     * Puts a message into a flow's store: a delta as a new snapshot, a keyframe part into every snapshot held. A tile
     * the message leaves with nothing in it (marked removed, or every column gone) is let go at once, so the store
     * holds what the server still sends and not every tile the flow has ever crossed. Only the tiles the message
     * touched and those round them have their edge figures worked out again.
     */
    static void apply(FlowView v, LavaField f) {
        v.noiseAmp = f.lobe;
        v.material = f.material;
        v.ventX = f.ventX;
        v.ventZ = f.ventZ;
        v.ventY = f.ventY;
        v.fountain = f.fountain;
        v.windX = f.windX;
        v.windZ = f.windZ;
        int otx = f.originX >> 4, otz = f.originZ >> 4;
        LongOpenHashSet touched = new LongOpenHashSet(f.tiles.size() * 2 + 1);
        if (f.keyframe()) {
            keyPartsIn++;
            for (LavaField.TileRec r : f.tiles) {
                long key = FlowView.key(otx + r.tx, otz + r.tz);
                touched.add(key);
                if ((r.flags & LavaField.TILE_REMOVED) != 0) {
                    v.drop(key);
                    continue;
                }
                FlowView.Tile t = v.tile((otx + r.tx) << 4, (otz + r.tz) << 4, true);
                t.older.clear();
                t.prev.clear();
                t.next.clear();
                for (int k = 0; k < r.n; k++) {
                    int i = r.index[k] & 0xFF;
                    if (r.top[k] == LavaField.ABSENT) continue;
                    int a = arrive(v, r.arrive[k]);
                    t.older.set(i, r.top[k], r.thick[k] & 0xFF, r.crust[k] & 0xFF, r.vel[k] & 0xFF, a, r.bits[k] & 0xFF);
                    t.prev.set(i, r.top[k], r.thick[k] & 0xFF, r.crust[k] & 0xFF, r.vel[k] & 0xFF, a, r.bits[k] & 0xFF);
                    t.next.set(i, r.top[k], r.thick[k] & 0xFF, r.crust[k] & 0xFF, r.vel[k] & 0xFF, a, r.bits[k] & 0xFF);
                }
                t.meshDirty = true;
                if (t.empty()) v.drop(key);
            }
        } else {
            if (v.seq >= 0 && LavaField.missed(v.seq, f.seq) != 0) v.gaps++;
            v.seq = f.seq;
            v.beginSnapshot(f.tick, f.nextIn);
            for (LavaField.TileRec r : f.tiles) {
                long key = FlowView.key(otx + r.tx, otz + r.tz);
                touched.add(key);
                FlowView.Tile t = v.tile((otx + r.tx) << 4, (otz + r.tz) << 4, true);
                for (int k = 0; k < r.n; k++) {
                    int i = r.index[k] & 0xFF;
                    if (r.top[k] == LavaField.ABSENT) {
                        t.next.set(i, FlowView.ABSENT, 0, 0, 0, FlowView.NOT_EXPECTED, 0);
                    } else {
                        t.next.set(i, r.top[k], r.thick[k] & 0xFF, r.crust[k] & 0xFF, r.vel[k] & 0xFF, arrive(v, r.arrive[k]),
                                r.bits[k] & 0xFF);
                    }
                }
                t.meshDirty = true;
                if (t.empty()) v.drop(key);
            }
        }
        v.endSnapshot(touched);
    }

    /** An absolute arrival as the store keeps it, ticks after the flow's epoch. */
    private static int arrive(FlowView v, long abs) {
        if (abs == LavaField.NOT_EXPECTED) return FlowView.NOT_EXPECTED;
        long d = abs - v.epoch;
        return (int) Math.max(Integer.MIN_VALUE + 1, Math.min(FlowView.NOT_EXPECTED - 1L, d));
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != heardIn) {
            clear();
            FakeLavaFlow.forget();
            CLOCK.reset();
            heardIn = level;
        }
        if (level == null || mc.player == null) return;
        CLOCK.tick(level.getGameTime(), mc.isPaused());
        if (holdTicks > 0 && !mc.isPaused() && --holdTicks == 0) release();
        FakeLavaFlow.tick(level);
        if (FLOWS.isEmpty()) return;
        long time = level.getGameTime();
        FLOWS.values().removeIf(v -> {
            boolean gone = !v.fake && time - v.heardAt > Math.max(GRACE_TICKS, 3 * v.nextIn);
            if (gone) v.close();
            return gone;
        });
        double now = now(level, mc.getPartialTick());
        long t0 = System.nanoTime();
        int edge = 0;
        for (FlowView v : FLOWS.values()) edge += contour(v, now - v.epoch);
        crossing = edge;
        pixelsAdded = added;
        pixelsMost = Math.max(pixelsMost, added);
        added = 0;
        contourMs = (System.nanoTime() - t0) / 1e6;
        contourSum += contourMs;
        contourMax = Math.max(contourMax, contourMs);
        ticksCounted++;
        // LavaTint.tick no longer runs (round 391): open lava is drawn as a fluid, not by the tinted models.
        LavaMesh.tick(level, mc.player.getX(), mc.player.getZ(), now);
        if (!mc.isPaused()) {
            for (FlowView v : FLOWS.values()) LavaSpray.tick(level, v, mc.player.getX(), mc.player.getY(), mc.player.getZ(), now);
        }
    }

    private static final double[] NINE = new double[9];
    private static int added;

    /**
     * Brings the edge of a flow up to {@code now} (ticks after its epoch): blocks wholly reached are set inside, the
     * blocks it crosses are cut pixel by pixel against the latch. How many blocks it crosses.
     */
    static int contour(FlowView v, double now) {
        int edge = 0;
        double amp = v.noiseAmp;
        // The cut edge is the smooth surface's alone (round 406): with that off, as it comes, each block's state is told
        // from its times, for the spray, and nothing is cut pixel by pixel.
        boolean cut = LavaMesh.on();
        for (FlowView.Tile t : v.tiles.values()) {
            for (int i = 0; i < 256; i++) {
                if (t.state[i] == LavaContour.INSIDE || t.next.top[i] == FlowView.ABSENT) continue;
                if (t.latch[i] == null && t.lo[i] > now) continue;
                if (t.hi[i] + amp <= now) {
                    t.state[i] = LavaContour.INSIDE;
                    t.latch[i] = null;
                    t.noise[i] = null;
                    t.meshDirty = true;
                    continue;
                }
                // A block the front stopped short of: nothing more of it can come in.
                if (t.latch[i] != null && t.last[i] + amp < now) continue;
                if (!cut) {
                    if (t.lo[i] <= now) t.state[i] = LavaContour.CROSSING;
                    edge++;
                    continue;
                }
                int x = (t.tx << 4) + (i & 15), z = (t.tz << 4) + (i >> 4);
                if (t.latch[i] == null) {
                    t.latch[i] = new long[4];
                    t.noise[i] = new float[256];
                    LavaContour.fillNoise(x, z, t.noise[i]);
                    t.state[i] = LavaContour.CROSSING;
                }
                edge++;
                v.nine(x, z, NINE);
                int got = LavaContour.cut(NINE, now, amp, t.noise[i], t.latch[i]);
                if (got > 0) t.meshDirty = true;
                added += got;
                if (LavaContour.full(t.latch[i])) {
                    t.state[i] = LavaContour.INSIDE;
                    t.latch[i] = null;
                    t.noise[i] = null;
                }
            }
        }
        return edge;
    }
}
