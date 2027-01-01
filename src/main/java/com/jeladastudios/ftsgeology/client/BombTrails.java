// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.client.PuffLayer.Puff;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The smoke trails of an eruption's bombs, each laid anew every tick from its bomb's own arc ({@link BombTrail}) rather
 * than kept as a list of puffs dropped along the way.
 *
 * <p>A list has a most, and in the opening blast it was full within three seconds: every bomb after that flew on with no
 * trail behind it, and a trail's older half was gone before its bomb was down. Laid from the arc, the puffs there are
 * room for are shared out again each tick among all the trails in the air: with many of them the puffs stand farther
 * apart and are larger, and every trail still runs from the crater to where its bomb strikes.</p>
 *
 * <p>What hides a trail is found at some places along the arc ({@link #PLACES}), not for every puff: the arc stands
 * still in the world, so a place keeps its answer from tick to tick and only a few of them are asked anew in each. How
 * far a place lies behind the eruption's ash goes to the puffs' shader, which hides them by the ash as it is drawn; the
 * land's share fades in and out ({@link ClientCalderaBombs#fade}).</p>
 */
final class BombTrails {

    /** What hides a point: the land, and the eruption's ash. */
    interface Sight {
        /** How much of a puff {@code radius} blocks across each way is in sight past the land, 0 to 1. */
        float land(double x, double y, double z, double radius);

        /** How far it lies behind the ash or in it, 0 to 1. */
        float ash(double x, double y, double z);
    }

    /** Places along an arc its sight is found at. */
    private static final int PLACES = 24;
    /**
     * About this many places are asked anew in a tick, of all the trails together: every fourth of each trail, and with
     * many trails in the air every eighth or sixteenth and so on. Those the bombs come to for the first time are over
     * and above it, some three a second for each.
     */
    private static final int LOOKS = 240, TURNS = 4;
    /** One place in this many of each trail is asked anew this tick, a power of two. */
    private int turns = TURNS;

    /** One bomb's trail. */
    static final class Trail {
        final BombTrail.Arc arc;
        /** How much of each place is in sight past the land, as drawn and as last found; how far behind the ash. */
        private final float[] vis = new float[PLACES + 1], seen = new float[PLACES + 1], ash = new float[PLACES + 1];
        /** Places the bomb has come to so far, their sight found at least once. */
        private int known;

        Trail(BombTrail.Arc arc) {
            this.arc = arc;
        }
    }

    /** Every trail of the scene, in the order they are thrown; those before {@link #first} are over. */
    private final List<Trail> trails = new ArrayList<>();
    private BombTrail.Arc[] flying = new BombTrail.Arc[64];
    private Trail[] flyingTrails = new Trail[64];
    private float[] levels = new float[64];
    /** The puffs laid now by their keys, those laid this tick in order, and those free to be laid again. */
    private final Long2ObjectOpenHashMap<Puff> byKey = new Long2ObjectOpenHashMap<>();
    private final ArrayList<Puff> laid = new ArrayList<>();
    private final ArrayDeque<Puff> free = new ArrayDeque<>();
    private int pass;
    /** The trail in hand, for the puffs' sink. */
    private Trail now;

    void clear() {
        trails.clear();
        byKey.clear();
        laid.clear();
        free.clear();
        now = null;
        java.util.Arrays.fill(flying, null);
        java.util.Arrays.fill(flyingTrails, null);
    }

    void add(Trail trail) {
        trails.add(trail);
    }

    /** The puffs laid last, for the layer that draws them. */
    List<Puff> puffs() {
        return laid;
    }

    /**
     * Lays every trail in the air, or not yet blown away, as it stands {@code seconds} into the scene.
     *
     * @param pixels pixels on the screen to a radian of the view
     * @param most   the puffs there is room for
     * @param far    bombs farther off than this have no trail, blocks
     */
    void lay(double seconds, double ex, double ey, double ez, double pixels, int most, double far, long tick, Sight sight) {
        int n = 0;
        for (int i = 0; i < trails.size(); i++) {
            Trail t = trails.get(i);
            BombTrail.Arc a = t.arc;
            if (seconds <= a.start() || seconds > a.end() + BombTrail.LINGER) continue;
            // Neither its vent nor the bomb itself near enough: one thrown towards the player comes in with its smoke.
            double t0 = Math.min(seconds, a.end()) - a.start();
            if (Math.hypot(a.x() - ex, a.z() - ez) > far
                    && Math.hypot(a.x() + a.vx() * t0 - ex, a.z() + a.vz() * t0 - ez) > far) continue;
            if (n == flying.length) {
                flying = java.util.Arrays.copyOf(flying, 2 * n);
                flyingTrails = java.util.Arrays.copyOf(flyingTrails, 2 * n);
                levels = new float[2 * n];
            }
            flyingTrails[n] = t;
            flying[n++] = a;
        }
        pass++;
        laid.clear();
        for (turns = TURNS; turns < 64 && n * (PLACES + 1) > LOOKS * turns; turns *= 2) ;
        if (n > 0) {
            BombTrail.levels(flying, n, seconds, ex, ey, ez, pixels, most, levels);
            for (int i = 0; i < n; i++) {
                now = flyingTrails[i];
                look(now, seconds, tick, sight);
                BombTrail.lay(now.arc, seconds, levels[i], this::puff);
            }
        }
        // Those not laid again are done with.
        for (var it = byKey.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
            Puff p = it.next().getValue();
            if (p.laidAt == pass) continue;
            it.remove();
            if (free.size() < 8_192) free.push(p);
        }
    }

    /** Asks for the sight of a trail's places: those come to for the first time at once, of the rest some each tick. */
    private void look(Trail t, double seconds, long tick, Sight sight) {
        BombTrail.Arc a = t.arc;
        double fly = a.end() - a.start(), step = fly / PLACES;
        int upTo = Math.min(PLACES, (int) Math.ceil((seconds - a.start()) / step));
        for (int k = 0; k <= upTo; k++) {
            boolean fresh = k >= t.known;
            if (fresh || ((k + a.id() + tick) & (turns - 1)) == 0) {
                double s = k * step;
                double x = a.x() + a.vx() * s, y = a.y() + a.vy() * s - a.g() * s * s / 2, z = a.z() + a.vz() * s;
                t.seen[k] = sight.land(x, y, z, a.size());
                float behind = sight.ash(x, y, z);
                t.ash[k] = fresh ? behind : t.ash[k] + (behind - t.ash[k]) * 0.6f;
            }
            t.vis[k] = fresh ? t.seen[k] : ClientCalderaBombs.fade(t.vis[k], t.seen[k]);
        }
        t.known = Math.max(t.known, upTo + 1);
    }

    /** A puff of the trail in hand, {@code along} its flight (0 at the crater, 1 where it strikes). */
    private void puff(double x, double y, double z, float size, float alpha, float hot, int shape, int frame, float along, long key) {
        Puff p = byKey.get(key);
        if (p == null) {
            p = free.isEmpty() ? new Puff() : free.pop();
            p.laid = true;
            p.trail = true;
            p.life = 1;
            byKey.put(key, p);
        }
        p.laidAt = pass;
        p.x = x;
        p.y = y;
        p.z = z;
        p.from = p.to = size;
        p.strength = alpha;
        // Never a whole glow: that is a bomb's own head.
        p.hot = Math.min(0.99f, hot);
        p.variant = shape * 4 + frame;
        float at = Math.max(0, Math.min(1, along)) * PLACES;
        int k = Math.min(PLACES - 1, (int) at);
        float f = at - k;
        int next = k + 1 < now.known ? k + 1 : k;
        p.vis = now.vis[k] + (now.vis[next] - now.vis[k]) * f;
        p.behind = now.ash[k] + (now.ash[next] - now.ash[k]) * f;
        laid.add(p);
    }
}
