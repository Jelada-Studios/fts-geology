// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.util;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;

/**
 * The dice a hot spring or a volcano is built with. Thrown off the level's own random, which the whole server draws on
 * as it goes, the same site came out another shape at each generation: terraces, bearings, bands, vents and lava
 * branches all hung on what else had drawn from it first (round 178: a world made twice had its springs and summits
 * differ). In worlds made since {@code WorldgenRevision.SEEDED_SITES} a build holds dice of its own, from the world's
 * seed and its place, while it runs; outside one, and in older worlds, the level's own.
 */
public final class SiteDice {

    private SiteDice() {}

    private static final ThreadLocal<RandomSource> HELD = new ThreadLocal<>();

    /** The dice for what is being built now: a held build's own, the level's otherwise. */
    public static RandomSource of(LevelAccessor level) {
        RandomSource held = HELD.get();
        if (held != null) return held;
        return level instanceof Level l ? l.random : level.getRandom();
    }

    /** A site's own dice: the world's seed, where it is, and what it is for. */
    public static RandomSource seeded(long seed, int x, int z, long salt) {
        return RandomSource.create(SeedHash.hash(seed, x, z, salt));
    }

    /** Holds these dice for the builds that follow on this thread; returns what was held before, to put back. */
    public static RandomSource hold(RandomSource dice) {
        RandomSource before = HELD.get();
        HELD.set(dice);
        return before;
    }

    /** Puts back what {@link #hold} returned. */
    public static void release(RandomSource before) {
        if (before == null) HELD.remove();
        else HELD.set(before);
    }
}
