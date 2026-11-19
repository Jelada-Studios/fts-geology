package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.commands.CommandSourceStack;

/**
 * Who may use the mod's commands: operators, and every player where the server allows it (geologyCommandsForAll).
 * Asked as the command tree is sent to a player, so a change of the setting reaches them when they join again.
 */
public final class CommandAccess {

    private CommandAccess() {}

    public static boolean op(CommandSourceStack source) {
        return source.hasPermission(2) || GeyserConfig.COMMANDS_FOR_ALL.get();
    }
}
