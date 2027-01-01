// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

/**
 * Which of Distant Horizons' own screens is open, if any, for {@link DhAshFog}. While one is (its config screen and the
 * pages under it), the cloud option the mod holds off is let go, so the screen shows the player's own value, unlocked,
 * and the player can change it; once the last of them closes, the hold comes back with the next client tick if the
 * weather's clouds are still drawn, and that decision reads the value the player has just set.
 *
 * <p>Its screens are known by their package, not by class name, which changes between its versions. A screen opening is
 * told before or after the one it replaces closes, as the loader does it: either order gives the same answer, since a
 * close only counts for the very screen that was kept. Pure, with screens as any objects; the client thread only.</p>
 */
final class DhScreenHold {

    /** The package all of Distant Horizons' classes live in. */
    static final String PACKAGE = "com.seibel.distanthorizons.";

    /** The one of its screens open now, or null. */
    private Object open;

    /** Whether a class name is one of Distant Horizons' own. */
    static boolean dhName(String className) {
        return className != null && className.startsWith(PACKAGE);
    }

    /** A screen opens, one of Distant Horizons' own or not; returns whether the clouds are now let go. */
    boolean opening(Object screen, boolean dh) {
        open = dh && screen != null ? screen : null;
        return open != null;
    }

    /** A screen closes; returns whether the clouds are still let go. */
    boolean closing(Object screen) {
        if (screen != null && screen == open) open = null;
        return open != null;
    }

    /** Whether one of its screens is open, and the clouds are let go. */
    boolean released() {
        return open != null;
    }
}
