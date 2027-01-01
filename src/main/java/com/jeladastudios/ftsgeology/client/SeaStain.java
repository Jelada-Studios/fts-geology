// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.util.ValueNoise;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.Map;

/**
 * The stained sea over and round an island being born (round 409): brown and olive with grit over the vent, a milky
 * green further out where the water is full of what the hot rock gives it, thinning away to the sea's own blue. A stain
 * is the first thing seen of an island, before anything breaks the face; at Kavachi and at the ones south of Japan it is
 * how a pilot finds them. It has no edge and no round outline: it is drawn out down the wind and torn by noise.
 *
 * <p>Asked where the water's colour is ({@link ClientPoolTint#tint}), on the chunk builders' threads: the stains are
 * replaced whole. The game keeps the colour in the water's mesh, so the sections are drawn again as a stain grows, in
 * steps of some blocks and a few sections a tick.</p>
 */
public final class SeaStain {

    private SeaStain() {}

    /** The water over the vent, further out, and at the thin edge. */
    static final int GRIT = 0x75703F, MILKY = 0x5E9C7C, THIN = 0x4C97A8;
    /** A stain is drawn again when its half width has changed by so many blocks, and so many sections a tick. */
    private static final double STEP = 7;
    private static final int SECTIONS_A_TICK = 6;

    /** One stain: its middle, its half width, how strong it is, 0 to 1, and the way it is drawn out. */
    record Stain(int x, int z, double r, double strong, double wx, double wz, int salt, int y) {}

    private static volatile Stain[] all = {};
    private static final Map<Integer, Stain> BY_ID = new HashMap<>();
    private static final LongArrayFIFOQueue DUE = new LongArrayFIFOQueue();
    private static final LongOpenHashSet WAITS = new LongOpenHashSet();

    /** The colour of a column of water that was {@code now} without a stain. */
    static int over(int x, int z, int now) {
        for (Stain s : all) {
            double q = far(s, x, z);
            if (q < 1) now = blend(s, q, now);
        }
        return now;
    }

    /** How far out in a stain a column is: 0 at its middle, 1 and over outside it. */
    static double far(Stain s, int x, int z) {
        double dx = x - s.x, dz = z - s.z, d = Math.sqrt(dx * dx + dz * dz);
        if (d > 2.2 * s.r) return 9;
        double along = d < 1 ? 0 : (dx * s.wx + dz * s.wz) / d;
        double r = s.r * (1 + 0.55 * Math.max(0, along) * Math.abs(along) - 0.12 * Math.max(0, -along))
                * (1 + 0.26 * ValueNoise.noise(x + s.salt, z - s.salt, 46) + 0.12 * ValueNoise.noise(x - s.salt, z, 15));
        return d / Math.max(4, r);
    }

    private static int blend(Stain s, double q, int now) {
        double in = q < 0.45 ? 1 : 1 - (q - 0.45) / 0.55;
        in = in * in * (3 - 2 * in) * s.strong;
        int c = q < 0.30 ? ClientPoolTint.mix(GRIT, MILKY, q / 0.30) : ClientPoolTint.mix(MILKY, THIN, (q - 0.30) / 0.70);
        return ClientPoolTint.mix(now, c, in);
    }

    /** Says how an island's stain stands; {@code r} 0 takes it away. */
    public static void tell(int id, int x, int z, double r, double strong, double wx, double wz, long salt, int y) {
        Stain was = BY_ID.get(id);
        if (r < STEP || strong < 0.05) {
            if (was == null) return;
            BY_ID.remove(id);
            publish(was, null);
            return;
        }
        if (was != null && Math.abs(was.r - r) < STEP && Math.abs(was.strong - strong) < 0.12) return;
        double n = Math.hypot(wx, wz);
        // It keeps the way it was first drawn out: a stain does not swing round with every breeze.
        Stain s = new Stain(x, z, r, strong, was != null ? was.wx : n < 1e-6 ? 1 : wx / n, was != null ? was.wz : n < 1e-6 ? 0 : wz / n,
                (int) (salt & 0xFFFF), y);
        BY_ID.put(id, s);
        publish(was, s);
    }

    private static void publish(Stain was, Stain now) {
        all = BY_ID.values().toArray(new Stain[0]);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        mc.level.clearTintCaches();
        Stain s = now == null || was != null && was.r > now.r ? was : now;
        int reach = (int) (1.9 * s.r) + 16, y = s.y >> 4, cx = s.x >> 4, cz = s.z >> 4, n = reach / 16 + 1;
        // From the middle outwards.
        for (int ring = 0; ring <= n; ring++) {
            for (int a = -ring; a <= ring; a++) {
                for (int b = -ring; b <= ring; b++) {
                    if (Math.max(Math.abs(a), Math.abs(b)) != ring) continue;
                    if (far(s, ((cx + a) << 4) + 8, ((cz + b) << 4) + 8) > 1.35) continue;
                    long k = net.minecraft.core.SectionPos.asLong(cx + a, y, cz + b);
                    if (WAITS.add(k)) DUE.enqueue(k);
                }
            }
        }
    }

    /** Draws a few of the waiting sections again. */
    static void tick() {
        Minecraft mc = Minecraft.getInstance();
        for (int i = 0; i < SECTIONS_A_TICK && !DUE.isEmpty(); i++) {
            long k = DUE.dequeueLong();
            WAITS.remove(k);
            mc.levelRenderer.setSectionDirty(net.minecraft.core.SectionPos.x(k), net.minecraft.core.SectionPos.y(k), net.minecraft.core.SectionPos.z(k));
        }
    }

    /** A new world: none. */
    static void clear() {
        BY_ID.clear();
        DUE.clear();
        WAITS.clear();
        all = new Stain[0];
    }
}
