// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.Arrays;
import java.util.Collection;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The glow of the molten blocks (round 385): open lava blocks take the same heat tint the mesh lays on its sheet
 * ({@link LavaGlow}), so that past the mesh's reach, and at its edges, the flow is not the bright yellow of a vent
 * everywhere but yellow at the vent, orange down the channel and deep red at the margins, as near by.
 *
 * <p>The open lava models carry a tint index; the game asks {@link #color} while it lays a chunk section's blocks,
 * which it does on its own worker threads, so the colours are kept here per tile of sixteen by sixteen columns in a
 * map those threads may read, each tile's levels a fresh array put whole. Each tile is looked at once every
 * {@link #PERIOD} ticks, its columns' glow levels worked out as the mesh works them out; where one has stepped, the
 * tile's array is put again and its chunk sections laid again, at most once every {@link #HOLD} ticks, since laying a
 * section costs far more than drawing the mesh. A block of no flow the client knows (a flow from before a restart)
 * takes level {@link #FALLBACK}, an orange.</p>
 */
public final class LavaTint {

    private LavaTint() {}

    /** Ticks between two looks at a tile, and the least between two layings of its sections. */
    static final int PERIOD = 20, HOLD = 200;
    /** The glow level of a molten block no known flow answers for. */
    static final int FALLBACK = 8;

    /** Each tile's columns' glow levels, -1 where the flow has no lava; read by the chunk workers. */
    private static final ConcurrentHashMap<Long, byte[]> TILES = new ConcurrentHashMap<>();
    /** When each tile's sections were last laid again, ticks. */
    private static final Long2LongOpenHashMap LAID = new Long2LongOpenHashMap();
    private static long ticks;

    /** The tint of an open lava block at {@code pos}, packed RGB. */
    public static int color(BlockPos pos) {
        int lv = -1;
        if (pos != null) {
            byte[] a = TILES.get(FlowView.key(pos.getX() >> 4, pos.getZ() >> 4));
            if (a != null) lv = a[(pos.getZ() & 15) << 4 | (pos.getX() & 15)];
        }
        return LavaGlow.argb(lv < 0 ? FALLBACK : lv) & 0xFFFFFF;
    }

    /** Whether tile key {@code k} is looked at on the tick of phase {@code phase}. */
    static boolean due(long k, int phase) {
        return Math.floorMod(HashCommon.mix(k), PERIOD) == phase;
    }

    /** The tick's look at the tiles due, on the client's thread; {@code now} in ticks as the mesh has it. */
    static void tick(Collection<FlowView> flows, double now) {
        ticks++;
        int phase = (int) (ticks % PERIOD);
        Long2ObjectOpenHashMap<byte[]> fresh = new Long2ObjectOpenHashMap<>();
        Long2LongOpenHashMap span = new Long2LongOpenHashMap();
        for (FlowView v : flows) {
            double td = now - (v.nextIn + LavaMesh.LAG);
            for (Long2ObjectMap.Entry<FlowView.Tile> e : v.tiles.long2ObjectEntrySet()) {
                long k = e.getLongKey();
                if (!due(k, phase)) continue;
                FlowView.Tile t = e.getValue();
                byte[] a = fresh.get(k);
                if (a == null) {
                    a = new byte[256];
                    Arrays.fill(a, (byte) -1);
                    fresh.put(k, a);
                }
                int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
                for (int i = 0; i < 256; i++) {
                    short top = t.next.top[i];
                    if (top == FlowView.ABSENT) continue;
                    a[i] = (byte) LavaMesh.glowLevel(v, t, i, td);
                    int y = v.baseY + Math.floorDiv(top, 16);
                    lo = Math.min(lo, y - 2);
                    hi = Math.max(hi, y + 1);
                }
                if (lo <= hi) {
                    long was = span.containsKey(k) ? span.get(k) : 0;
                    if (span.containsKey(k)) {
                        lo = Math.min(lo, (int) (was >> 32));
                        hi = Math.max(hi, (int) was);
                    }
                    span.put(k, (long) lo << 32 | (hi & 0xFFFFFFFFL));
                }
            }
        }
        Minecraft mc = Minecraft.getInstance();
        for (Long2ObjectMap.Entry<byte[]> e : fresh.long2ObjectEntrySet()) {
            long k = e.getLongKey();
            byte[] a = e.getValue(), old = TILES.get(k);
            if (Arrays.equals(old, a)) continue;
            if (old != null && LAID.containsKey(k) && ticks - LAID.get(k) < HOLD) continue;
            TILES.put(k, a);
            LAID.put(k, ticks);
            if (mc.levelRenderer == null || !span.containsKey(k)) continue;
            long s = span.get(k);
            int cx = (int) (k >> 32), cz = (int) k;
            for (int sy = ((int) (s >> 32)) >> 4, top = ((int) s) >> 4; sy <= top; sy++) {
                mc.levelRenderer.setSectionDirty(cx, sy, cz);
            }
        }
        if (phase == 0) sweep(flows);
    }

    /** Lets go of the tiles no known flow holds any more. */
    private static void sweep(Collection<FlowView> flows) {
        TILES.keySet().removeIf(k -> {
            for (FlowView v : flows) {
                if (v.tiles.containsKey(k.longValue())) return false;
            }
            LAID.remove(k.longValue());
            return true;
        });
    }
}
