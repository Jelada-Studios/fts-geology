package com.jeladastudios.ftsgeology.command;

import net.minecraft.commands.CommandSourceStack;

/**
 * Who may use the mod's commands: operators (permission 2).
 */
public final class CommandAccess {

    private CommandAccess() {}

    public static boolean op(CommandSourceStack source) {
        return source.hasPermission(2);
    }

    /**
     * Whether a command comes from the server's own console (or its remote console, or a function the console ran):
     * no entity behind it and the highest permission. A player, an operator among them, is never it, nor a command
     * block (permission 2) or the world's tick functions (permission 2). What may stop a volcano's own Plinian eruption.
     */
    public static boolean console(CommandSourceStack source) {
        return source.getEntity() == null && source.hasPermission(4);
    }
}
