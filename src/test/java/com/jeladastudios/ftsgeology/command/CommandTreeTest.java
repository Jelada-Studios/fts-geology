// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.client.AshDebug;
import com.jeladastudios.ftsgeology.client.lava.LavaDebug;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.gas.event.CommonEvents;
import com.jeladastudios.ftsgeology.testworld.TestBoot;
import com.jeladastudios.ftsgeology.volcano.Lahars;
import com.jeladastudios.ftsgeology.volcano.LavaFlows;
import com.jeladastudios.ftsgeology.worldgen.SurfaceCatchUp;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.mojang.brigadier.tree.CommandNode;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.client.event.RegisterClientCommandsEvent;
import net.minecraftforge.event.RegisterCommandsEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every command the mod registers, with its arguments and who may use it, against the list kept in
 * {@code src/test/resources/commands.txt}. A command lost, renamed or opened to somebody else in a change that was only
 * to move code shows here. A change meant to alter the commands takes the new list from {@code build/commands.txt},
 * which a failing run writes.
 */
@ExtendWith(TestBoot.class)
class CommandTreeTest {

    @AfterEach
    void settings() {
        GeyserConfig.PLAYER_FINDING.set(true);
    }

    @Test
    void everyCommandIsWhereItWasAndForWhomItWas() throws IOException {
        List<String> now = new ArrayList<>();
        list(server(), now);
        list(client(), now);
        List<String> was = kept();
        if (!was.equals(now)) {
            Path out = Path.of("build", "commands.txt");
            Files.createDirectories(out.getParent());
            Files.writeString(out, String.join("\n", now) + "\n");
        }
        // The ones that differ first: the whole list is long.
        List<String> gone = new ArrayList<>(was), come = new ArrayList<>(now);
        gone.removeAll(now);
        come.removeAll(was);
        assertEquals(String.join("\n", gone), String.join("\n", come));
        assertEquals(was, now, "their order");
    }

    /** The mod's trees hang together whichever is registered first: the roots of one name are merged. */
    @Test
    void theOrderTheyAreRegisteredInChangesNothing() {
        List<String> one = new ArrayList<>(), other = new ArrayList<>();
        list(server(), one);
        CommandDispatcher<CommandSourceStack> d = new CommandDispatcher<>();
        RegisterCommandsEvent e = event(d);
        List<Consumer<RegisterCommandsEvent>> all = trees();
        for (int i = all.size() - 1; i >= 0; i--) all.get(i).accept(e);
        list(d, other);
        assertEquals(one, other);
    }

    @Test
    void nothingIsOpenToAPlayerButWhatIsMeantTo() {
        List<String> open = new ArrayList<>();
        for (CommandNode<CommandSourceStack> root : server().getRoot().getChildren())
            for (CommandNode<CommandSourceStack> c : root.getChildren())
                if (root.canUse(source(0)) && c.canUse(source(0))) open.add(root.getName() + " " + c.getName());
        open.sort(null);
        assertTrue(open.size() < 8, open::toString);
        for (String s : open) {
            String branch = s.substring(s.indexOf(' ') + 1);
            assertTrue(CommandAccess.OPEN.contains(branch) || CommandAccess.PLAYER_FIND.contains(branch), s);
        }
    }

    // ---- the trees

    private static List<Consumer<RegisterCommandsEvent>> trees() {
        return List.of(GeyserCommands::onRegisterCommands, TectonicCommands::onRegisterCommands,
                CommonEvents::onRegisterCommands, LavaFlows::onCommands, SurfaceCatchUp::commands,
                Lahars::onCommands);
    }

    private static CommandDispatcher<CommandSourceStack> server() {
        CommandDispatcher<CommandSourceStack> d = new CommandDispatcher<>();
        RegisterCommandsEvent e = event(d);
        for (Consumer<RegisterCommandsEvent> t : trees()) t.accept(e);
        return d;
    }

    private static CommandDispatcher<CommandSourceStack> client() {
        CommandDispatcher<CommandSourceStack> d = new CommandDispatcher<>();
        RegisterClientCommandsEvent e = new RegisterClientCommandsEvent(d, context());
        AshDebug.commands(e);
        LavaDebug.commands(e);
        return d;
    }

    private static RegisterCommandsEvent event(CommandDispatcher<CommandSourceStack> d) {
        return new RegisterCommandsEvent(d, Commands.CommandSelection.ALL, context());
    }

    private static CommandBuildContext context() {
        return CommandBuildContext.simple(RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY),
                FeatureFlags.DEFAULT_FLAGS);
    }

    /** Somebody with this permission level, no entity behind them. */
    private static CommandSourceStack source(int level) {
        return new CommandSourceStack(CommandSource.NULL, Vec3.ZERO, Vec2.ZERO, null, level, "test", Component.literal("test"),
                null, null);
    }

    // ---- the list

    private static void list(CommandDispatcher<CommandSourceStack> d, List<String> out) {
        List<String> lines = new ArrayList<>();
        for (CommandNode<CommandSourceStack> root : d.getRoot().getChildren()) walk(new ArrayList<>(List.of(root)), lines);
        lines.sort(null);
        out.addAll(lines);
    }

    /** One line for a node, reached through all of {@code path}, and one for each under it. */
    private static void walk(List<CommandNode<CommandSourceStack>> path, List<String> out) {
        CommandNode<CommandSourceStack> n = path.get(path.size() - 1);
        StringBuilder s = new StringBuilder("/");
        for (CommandNode<CommandSourceStack> p : path) s.append(p == path.get(0) ? "" : " ").append(name(p));
        s.append(" | ").append(n.getCommand() != null ? "runs" : "-").append(" | ").append(who(path));
        if (n.getRedirect() != null) s.append(" | to ").append(n.getRedirect().getName());
        out.add(s.toString());
        for (CommandNode<CommandSourceStack> c : n.getChildren()) {
            path.add(c);
            walk(path, out);
            path.remove(path.size() - 1);
        }
    }

    private static String name(CommandNode<CommandSourceStack> n) {
        if (!(n instanceof ArgumentCommandNode<?, ?> a)) return n.getName();
        ArgumentType<?> t = a.getType();
        // The game's own types say nothing of themselves but their class.
        String type = t.getClass().getName().startsWith("com.mojang.brigadier") ? t.toString() : t.getClass().getSimpleName();
        return "<" + n.getName() + ": " + type + (a.getCustomSuggestions() != null ? " suggests" : "") + ">";
    }

    /** The lowest permission level that may use it: as set by default, and with players' finding off. */
    private static String who(List<CommandNode<CommandSourceStack>> path) {
        GeyserConfig.PLAYER_FINDING.set(true);
        String s = lowest(path);
        GeyserConfig.PLAYER_FINDING.set(false);
        return s + " " + lowest(path);
    }

    private static String lowest(List<CommandNode<CommandSourceStack>> path) {
        String levels = "";
        for (int l = 0; l <= 4; l++) {
            CommandSourceStack s = source(l);
            if (path.stream().allMatch(n -> n.canUse(s))) levels += l;
        }
        // Whoever may use it, everybody above them may.
        assertTrue("01234".endsWith(levels), () -> path + ": " + path.size());
        return levels.isEmpty() ? "nobody" : levels.substring(0, 1);
    }

    private static List<String> kept() throws IOException {
        try (InputStream in = CommandTreeTest.class.getResourceAsStream("/commands.txt")) {
            if (in == null) return List.of();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> l.startsWith("/")).toList();
        }
    }
}
