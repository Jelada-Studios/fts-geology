package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.LiteralCommandNode;
import net.minecraft.commands.CommandSourceStack;

import java.util.Set;

/**
 * Who may use the mod's commands: operators, and every player where the server allows it (geologyCommandsForAll); report, repair and risk are open to all.
 * Find and field are open to players as well while playerFinding is on, with a rough answer only (PlayerFinding).
 * Asked as the command tree is sent to a player, so a change of the setting reaches them when they join again.
 */
public final class CommandAccess {

    private CommandAccess() {}

    /**
     * The commands under {@code /geology} every player may use whatever the server allows the rest (round 297): the
     * server's report and the repair of a large volcano left unfinished; and the risk score of a place or a named house
     * (round 361), which only reads and makes a player wait a little between two readings ({@code RiskCommands}).
     */
    public static final Set<String> OPEN = Set.of("report", "repair", "risk");

    /**
     * The commands under {@code /geology} a player who may not use the rest may still ask while the server allows it
     * ({@code playerFinding}, round 352): where the nearest setting or large volcano is, told roughly
     * ({@link PlayerFinding}). Their {@code tp} and {@code seams} keep to {@link #op} on their own.
     */
    public static final Set<String> PLAYER_FIND = Set.of("find", "field");

    /**
     * Registers a command tree with its root open to everyone and each branch under it kept to who may use the mod's
     * commands ({@link #op}), but for the {@link #OPEN} ones. Brigadier merges roots of one name keeping the first
     * one's requirement, so every tree under {@code /geology} comes through here: an operator's root registered first
     * would close the open branches, an open root first would open the operators' ones.
     */
    public static LiteralCommandNode<CommandSourceStack> register(CommandDispatcher<CommandSourceStack> dispatcher,
                                                                  LiteralArgumentBuilder<CommandSourceStack> tree) {
        LiteralCommandNode<CommandSourceStack> built = tree.build();
        LiteralCommandNode<CommandSourceStack> root = new LiteralCommandNode<>(built.getLiteral(), built.getCommand(),
                s -> true, built.getRedirect(), built.getRedirectModifier(), built.isFork());
        for (CommandNode<CommandSourceStack> branch : built.getChildren())
            root.addChild(OPEN.contains(branch.getName()) ? branch
                    : guarded(branch, PLAYER_FIND.contains(branch.getName()) ? PlayerFinding::mayAsk : CommandAccess::op));
        dispatcher.getRoot().addChild(root);
        return root;
    }

    /** The same branch with {@code who} besides its own requirement. */
    private static CommandNode<CommandSourceStack> guarded(CommandNode<CommandSourceStack> branch,
                                                           java.util.function.Predicate<CommandSourceStack> who) {
        if (!(branch instanceof LiteralCommandNode<CommandSourceStack> lit)) return branch;
        LiteralCommandNode<CommandSourceStack> copy = new LiteralCommandNode<>(lit.getLiteral(), lit.getCommand(),
                lit.getRequirement().and(who), lit.getRedirect(), lit.getRedirectModifier(), lit.isFork());
        for (CommandNode<CommandSourceStack> child : lit.getChildren()) copy.addChild(child);
        return copy;
    }

    public static boolean op(CommandSourceStack source) {
        return source.hasPermission(2) || GeyserConfig.COMMANDS_FOR_ALL.get();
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
