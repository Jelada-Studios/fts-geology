package com.jeladastudios.ftsgeology;

import net.minecraft.commands.CommandSourceStack;

/**
 * The fun edition: a build of the same mod for a group of friends rather than for everyone (built with
 * {@code gradlew build -Pfun}, its jar named fts-geology-fun). It is told by a marker file the fun build puts in the jar,
 * so one source makes both, and the plain build behaves exactly as it always has.
 *
 * <p>In it every player may use the mod's commands, the server's settings are not read from or written to a file (each
 * stays at its default, so nobody turns the quakes or the eruptions down), volcanic islands erupt at players out at sea
 * and aim their bombs at the way they are going (SeaBarrage), and ore lies only in volcanic ground (VolcanicOre).</p>
 */
public final class FunEdition {

    private FunEdition() {}

    /** Whether this jar is the fun edition: the marker file is in it. */
    public static final boolean ON = FunEdition.class.getResource("/fts_geology_fun.marker") != null;

    /**
     * Whether a command source may use the mod's operator commands: an operator, or anyone in the fun edition.
     */
    public static boolean op(CommandSourceStack source) {
        return ON || source.hasPermission(2);
    }

    /**
     * The server's settings held in memory at their defaults, with no file: the fun edition's settings are its own, the
     * same on every server it runs on, and none of them can be changed by editing a file.
     */
    public static void settingsInMemory(net.minecraftforge.common.ForgeConfigSpec spec) {
        com.electronwill.nightconfig.core.CommentedConfig config = com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        spec.correct(config);
        spec.setConfig(config);
    }
}
