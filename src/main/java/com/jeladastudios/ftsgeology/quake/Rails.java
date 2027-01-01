// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A railway's own blocks: Create's track, its stations, signals, observers, bogeys and flap displays, the girders its
 * bridges are hung from, and the same blocks of any addon built on them (Steam 'n' Rails' tracks are Create's track
 * class). A line is the one build that runs for kilometres, so on a quake's map it crosses every degree of shaking at
 * once; brought down by the shaking as a house is, a line was cut in a dozen places a long way from the fault, and a
 * track of Create's is laid by the curve, so one block gone takes a whole bend with it. Real lines come through
 * ordinary shaking with their rails in place and are cut where the ground itself breaks under them, so here: with
 * {@code railsBreakOnlyOnRupture} on, the shaking leaves these blocks where they are (the house round a station may
 * still come down) and only the rupture's own ground, which a fault moves, takes them.
 *
 * <p>Create is no dependency. A block is known by the name of its class, or of a class or interface it comes from, as
 * Java reports it: Create's classes keep their names in a built game. Each block is asked once.</p>
 */
public final class Rails {

    private Rails() {}

    /** The packages of Create's railway blocks and of its girders, the bridge pieces a line is hung from. */
    private static final String[] TRAIN_PACKAGES = {
            "com.simibubi.create.content.trains.",
            "com.simibubi.create.content.decoration.girder."
    };

    private static final Map<Block, Boolean> KNOWN = new ConcurrentHashMap<>();

    /** Whether a class of this name is one of Create's railway blocks or girders, or one of their interfaces. */
    static boolean trainClass(String className) {
        if (className == null) return false;
        for (String p : TRAIN_PACKAGES) if (className.startsWith(p)) return true;
        return false;
    }

    /** Whether a block is a railway's: its class, a class it comes from or an interface of either is Create's. */
    public static boolean isRail(BlockState s) {
        if (s == null || s.isAir()) return false;
        return KNOWN.computeIfAbsent(s.getBlock(), Rails::railClass);
    }

    private static boolean railClass(Block b) {
        for (Class<?> c = b.getClass(); c != null && c != Block.class && c != Object.class; c = c.getSuperclass()) {
            if (trainClass(c.getName())) return true;
            for (Class<?> i : c.getInterfaces()) if (trainClass(i.getName())) return true;
        }
        return false;
    }

    /**
     * The rule itself: whether the shaking leaves a block standing for being a railway's. Only the shaking: what the
     * rupture moves it takes, rails or not, as {@code quakesBreakBuilds} lets it.
     */
    static boolean shakingSpares(boolean onlyOnRupture, boolean rail) {
        return onlyOnRupture && rail;
    }

    /** Whether the shaking, or what it leaves hanging, must leave this block where it is. */
    public static boolean sparedByShaking(BlockState s) {
        boolean on;
        try {
            on = GeyserConfig.RAILS_BREAK_ONLY_ON_RUPTURE.get();
        } catch (IllegalStateException notYet) {
            on = true;
        }
        return shakingSpares(on, on && isRail(s));
    }
}
