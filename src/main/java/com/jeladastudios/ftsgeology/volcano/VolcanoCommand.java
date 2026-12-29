package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * {@code /geology volcano}: an ordinary volcano's eruption by command (plan 332), as {@code /geology yellowstone}
 * has Yellowstone's. Each asks the volcano nearest the one who gives it, out to {@link #REACH} blocks over the ground:
 * <ul>
 *   <li>{@code erupt} (or {@code erupt now}): it erupts at its next second (VolcanoCoreBlockEntity.eruptNow).</li>
 *   <li>{@code unrest <minutes>}: its waking begins now and it erupts that many minutes on
 *   (VolcanoCoreBlockEntity.unrestFor).</li>
 *   <li>{@code status}: its kind, whether it sleeps, wakes or erupts, and how long to its next eruption.</li>
 * </ul>
 * A volcano is the block entity at its core, and there is no list of them: the search goes through the block entities
 * of the chunks already loaded round the one asking, which is cheap for a command and loads nothing. A large volcano's
 * core lies deep under its summit, so the distance is read over the ground. Operators only, as every branch of
 * {@code /geology} but report and repair (CommandAccess).
 */
public final class VolcanoCommand {

    private VolcanoCommand() {}

    /** How far round the one asking a volcano's core is looked for, blocks over the ground. */
    public static final int REACH = 256;

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("volcano").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                .then(Commands.literal("erupt").executes(ctx -> erupt(ctx.getSource()))
                        .then(Commands.literal("now").executes(ctx -> erupt(ctx.getSource()))))
                .then(Commands.literal("unrest")
                        .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 24 * 60))
                                .executes(ctx -> unrest(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "minutes")))))
                .then(Commands.literal("status").executes(ctx -> status(ctx.getSource())));
    }

    /**
     * The cores nearest a place within {@link #REACH} blocks, in loaded chunks: {@code [0]} the nearest volcano,
     * {@code [1]} the nearest large volcano's marker still to finish its summit, which is not a volcano yet. Either
     * may be null.
     */
    static VolcanoCoreBlockEntity[] nearest(ServerLevel level, BlockPos from) {
        int chunks = (REACH >> 4) + 1;
        int cx0 = from.getX() >> 4, cz0 = from.getZ() >> 4;
        long reach2 = (long) REACH * REACH;
        VolcanoCoreBlockEntity[] best = new VolcanoCoreBlockEntity[2];
        long[] bestD2 = {Long.MAX_VALUE, Long.MAX_VALUE};
        for (int cx = cx0 - chunks; cx <= cx0 + chunks; cx++) {
            for (int cz = cz0 - chunks; cz <= cz0 + chunks; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof VolcanoCoreBlockEntity v) || v.isRemoved()) continue;
                    int i = v.isFieldPending() ? 1 : 0;
                    long dx = v.getBlockPos().getX() - from.getX(), dz = v.getBlockPos().getZ() - from.getZ();
                    long d2 = dx * dx + dz * dz;
                    if (d2 <= reach2 && d2 < bestD2[i]) {
                        bestD2[i] = d2;
                        best[i] = v;
                    }
                }
            }
        }
        return best;
    }

    /** The volcano asked about, or null with the reason sent; {@code toChange} also refuses while eruptions are off. */
    private static VolcanoCoreBlockEntity target(CommandSourceStack source, boolean toChange) {
        if (toChange && !GeyserConfig.VOLCANO_ERUPTIONS.get()) {
            source.sendFailure(Component.translatable("command.fts_geology.volcano.off"));
            return null;
        }
        if (toChange && com.jeladastudios.ftsgeology.quake.NaturalHazards.held()) {
            source.sendFailure(Component.translatable("command.fts_geology.volcano.held"));
            return null;
        }
        VolcanoCoreBlockEntity[] found = nearest(source.getLevel(), BlockPos.containing(source.getPosition()));
        if (found[0] != null) return found[0];
        // Only a large volcano still to finish its summit near: said so, not that there is none.
        if (found[1] != null) source.sendFailure(about("command.fts_geology.volcano.unfinished", source.getLevel(), found[1]));
        else source.sendFailure(Component.translatable("command.fts_geology.volcano.none", REACH));
        return null;
    }

    /** The volcano's kind as the game names it. */
    private static Component kind(VolcanoCoreBlockEntity v) {
        String key = v.kindKey();
        return Component.translatable(key == null ? "command.fts_geology.volcano.kind_unknown" : "volcano.fts_geology.kind." + key);
    }

    /**
     * The height a volcano is told at: the ground over its core, its crater's floor. A large volcano's core lies deep
     * under its summit, and its own height would read as a cave's; a small one's crater vent sits just over it.
     */
    private static int surfaceY(ServerLevel level, VolcanoCoreBlockEntity v) {
        BlockPos core = v.getBlockPos();
        int g = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, core.getX(), core.getZ());
        return g != Integer.MIN_VALUE && g > core.getY() ? g + 1 : core.getY() + 1;
    }

    /** A line about a volcano: its place and kind first, as every answer here begins. */
    private static MutableComponent about(String key, ServerLevel level, VolcanoCoreBlockEntity v, Object... more) {
        BlockPos core = v.getBlockPos();
        Object[] args = new Object[4 + more.length];
        args[0] = core.getX();
        args[1] = surfaceY(level, v);
        args[2] = core.getZ();
        args[3] = kind(v);
        System.arraycopy(more, 0, args, 4, more.length);
        return Component.translatable(key, args);
    }

    /** Says why a command was refused; true if it was. */
    private static boolean refused(CommandSourceStack source, VolcanoCoreBlockEntity v, VolcanoCoreBlockEntity.Answer a) {
        String key = switch (a) {
            case DONE -> null;
            case ERUPTING -> "command.fts_geology.volcano.erupting";
            case RUMBLING -> "command.fts_geology.volcano.rumbling";
            case COLD -> "command.fts_geology.volcano.cold";
            case UNFINISHED -> "command.fts_geology.volcano.unfinished";
        };
        if (key == null) return false;
        source.sendFailure(about(key, source.getLevel(), v));
        return true;
    }

    private static int erupt(CommandSourceStack source) {
        VolcanoCoreBlockEntity v = target(source, true);
        if (v == null) return 0;
        if (refused(source, v, v.eruptNow(source.getLevel()))) return 0;
        MutableComponent line = about("command.fts_geology.volcano.erupt", source.getLevel(), v).withStyle(ChatFormatting.GOLD);
        source.sendSuccess(() -> line, true);
        return 1;
    }

    private static int unrest(CommandSourceStack source, int minutes) {
        VolcanoCoreBlockEntity v = target(source, true);
        if (v == null) return 0;
        if (refused(source, v, v.unrestFor(source.getLevel(), minutes * VolcanoClock.MINUTE))) return 0;
        // The time it now keeps, which a Plinian waking drawn as it began makes longer than the one asked for; with the
        // signs switched off (volcanoUnrest) it erupts as told, but nothing comes before it.
        MutableComponent line = about(GeyserConfig.VOLCANO_UNREST.get() ? "command.fts_geology.volcano.unrest"
                : "command.fts_geology.volcano.unrest_quiet", source.getLevel(), v, VolcanoClock.minutes(v.ticksToEruption()));
        if (v.plinianComing()) line.append(Component.translatable("command.fts_geology.volcano.state.plinian"));
        line.withStyle(ChatFormatting.GOLD);
        source.sendSuccess(() -> line, true);
        return 1;
    }

    private static int status(CommandSourceStack source) {
        VolcanoCoreBlockEntity v = target(source, false);
        if (v == null) return 0;
        ServerLevel level = source.getLevel();
        Component state;
        if (v.phase() == VolcanoCoreBlockEntity.Phase.ERUPTING) {
            state = Component.translatable("command.fts_geology.volcano.state.erupting", VolcanoClock.seconds(v.eruptionLeft()));
        } else if (v.phase() == VolcanoCoreBlockEntity.Phase.RUMBLING) {
            state = Component.translatable("command.fts_geology.volcano.state.rumbling", VolcanoClock.seconds(v.ticksToEruption()));
        } else if (!GeyserConfig.VOLCANO_ERUPTIONS.get()) {
            state = Component.translatable("command.fts_geology.volcano.state.off");
        } else if (com.jeladastudios.ftsgeology.quake.NaturalHazards.held()) {
            state = Component.translatable("command.fts_geology.volcano.state.held");
        } else if (v.cold(level)) {
            state = Component.translatable("command.fts_geology.volcano.state.cold");
        } else {
            state = Component.translatable(v.isRestless() ? "command.fts_geology.volcano.state.restless"
                    : "command.fts_geology.volcano.state.asleep", VolcanoClock.minutes(v.ticksToEruption()));
        }
        BlockPos at = v.getBlockPos();
        var from = source.getPosition();
        int off = (int) Math.round(Math.hypot(at.getX() + 0.5 - from.x, at.getZ() + 0.5 - from.z));
        MutableComponent line = about("command.fts_geology.volcano.status", level, v, off, state);
        if (v.plinianComing()) line.append(Component.translatable("command.fts_geology.volcano.state.plinian"));
        // Out of every player's ticking range its clock does not run here: what it shows is where it last stood.
        if (!level.shouldTickBlocksAt(net.minecraft.world.level.ChunkPos.asLong(at))) {
            line.append(Component.translatable("command.fts_geology.volcano.state.paused"));
        }
        source.sendSuccess(() -> line, false);
        return 1;
    }
}
