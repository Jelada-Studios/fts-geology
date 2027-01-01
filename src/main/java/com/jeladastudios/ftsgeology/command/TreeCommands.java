// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.tree.BigTrees;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeShape;
import com.jeladastudios.ftsgeology.worldgen.tree.TreeStands.Stand;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** The big trees by hand and counted ({@link BigTrees}): {@code /geology place tree}, {@code /geology debug trees}. */
final class TreeCommands {

    private TreeCommands() {}

    static final List<String> SPECIES = Arrays.stream(TreeShape.Species.values()).map(s -> s.name().toLowerCase(Locale.ROOT)).toList();
    static final List<String> AGES = Arrays.stream(TreeShape.Age.values()).map(s -> s.name().toLowerCase(Locale.ROOT)).toList();

    /** Stands one tree where the command is given, on the ground there; a new shape and turn each time. */
    static int place(CommandContext<CommandSourceStack> ctx, String age) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        int kind = SPECIES.indexOf(StringArgumentType.getString(ctx, "species").toLowerCase(Locale.ROOT));
        int old = age == null ? level.random.nextInt(AGES.size()) : AGES.indexOf(age.toLowerCase(Locale.ROOT));
        if (kind < 0 || old < 0) {
            source.sendFailure(Component.translatable("command.fts_geology.tree_unknown", String.join(", ", SPECIES)));
            return 0;
        }
        BlockPos at = BlockPos.containing(source.getPosition());
        int y = TerrainProbe.groundY(level, at.getX(), at.getZ());
        Stand s = new Stand(at.getX(), at.getZ(), TreeShape.Species.values()[kind], TreeShape.Age.values()[old],
                level.random.nextInt(TreeShape.VARIANTS), level.random.nextInt(4), 0L, false);
        int n = y == Integer.MIN_VALUE ? 0 : BigTrees.placeAt(level, s, y);
        if (n == 0) {
            source.sendFailure(Component.translatable("command.fts_geology.tree_failed"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("command.fts_geology.tree_placed", SPECIES.get(kind), AGES.get(old), n), true);
        return n;
    }

    /** Counts them in a square, off the server's thread: the lines come when they are ready. */
    static int census(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        int half = IntegerArgumentType.getInteger(ctx, "half");
        CompletableFuture.supplyAsync(() -> BigTrees.census(level, at.getX(), at.getZ(), half), net.minecraft.Util.backgroundExecutor())
                .whenCompleteAsync((lines, e) -> {
                    if (e != null) GeysersMod.LOGGER.warn("TREES failed", e);
                    else for (String line : lines) {
                        GeysersMod.LOGGER.info("{}", line);
                        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
                    }
                }, level.getServer());
        return 1;
    }

    /**
     * Looks at the big trees of the loaded chunks round here: how many trunks stand of those that should, how many hang over
     * air, how many leaves have a log farther than they may (they would rot), and how many leaves have a log nowhere near.
     */
    static int check(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        int half = IntegerArgumentType.getInteger(ctx, "half");
        int x0 = (at.getX() >> 4) - half << 4, z0 = (at.getZ() >> 4) - half << 4, x1 = ((at.getX() >> 4) + half << 4) + 15, z1 = ((at.getZ() >> 4) + half << 4) + 15;
        CompletableFuture.supplyAsync(() -> BigTrees.reaching(level, x0, z0, x1, z1), net.minecraft.Util.backgroundExecutor())
                .whenCompleteAsync((spots, e) -> {
                    if (e != null) GeysersMod.LOGGER.warn("TREECHECK failed", e);
                    else check(source, level, spots, x0, z0, x1, z1);
                }, level.getServer());
        return 1;
    }

    private static void check(CommandSourceStack source, ServerLevel level, List<BigTrees.Spot> spots, int x0, int z0, int x1, int z1) {
        int trees = 0, standing = 0, hanging = 0, leaves = 0, missing = 0, rotting = 0, blocked = 0;
        StringBuilder odd = new StringBuilder();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (BigTrees.Spot spot : spots) {
            Stand s = spot.stand();
            int r = TreeShape.MOST_REACH;
            // Only trees wholly inside, so that every block of them is loaded.
            if (s.x() - r < x0 || s.x() + r > x1 || s.z() - r < z0 || s.z() + r > z1) continue;
            trees++;
            BlockState foot = level.getBlockState(m.set(s.x(), spot.y(), s.z()));
            if (!foot.is(BlockTags.LOGS)) {
                if (odd.length() < 300) odd.append(" none@").append(s.x()).append(',').append(spot.y()).append(',').append(s.z()).append(',').append(s.species());
                continue;
            }
            standing++;
            BlockState under = level.getBlockState(m.set(s.x(), spot.y() - 1, s.z()));
            if (under.isAir() || !under.getFluidState().isEmpty()) {
                hanging++;
                if (odd.length() < 300) odd.append(" hangs@").append(s.x()).append(',').append(spot.y()).append(',').append(s.z());
            }
            TreeShape t = s.shape();
            for (int i = 0; i < t.x.length; i++) {
                m.set(s.x() + TreeShape.turnX(t.x[i], t.z[i], s.turn()), spot.y() + t.y[i], s.z() + TreeShape.turnZ(t.x[i], t.z[i], s.turn()));
                BlockState b = level.getBlockState(m);
                if (TreeShape.isWood(t.part[i])) {
                    if (!b.is(BlockTags.LOGS)) blocked++;
                    continue;
                }
                leaves++;
                if (!(b.getBlock() instanceof LeavesBlock)) missing++;
                else if (b.getValue(LeavesBlock.DISTANCE) > 6) rotting++;
            }
        }
        String line = String.format(Locale.ROOT, "TREECHECK %d should stand, %d do, %d over air; wood not there %d; leaves %d, not there %d, rotting %d%s",
                trees, standing, hanging, blocked, leaves, missing, rotting, odd);
        GeysersMod.LOGGER.info("{}", line);
        source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
    }
}
