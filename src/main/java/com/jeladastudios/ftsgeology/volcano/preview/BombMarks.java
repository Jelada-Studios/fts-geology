// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.ColumnPosArgument;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ColumnPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Bombs marked by hand for the next eruption ({@code /geology bombs}), for a film or a show: each comes down at its
 * place, at its moment after the main blast, thrown from the nearest vent open in time ({@link CalderaScene#aimed}),
 * and strikes there as the eruption's own do (its trail, its whistle, its bang, its crater, what was built round it
 * brought down). Kept with the world, per level, until cleared: every eruption begun in the level after they were
 * marked has them, the caldera preview and Yellowstone's own alike, and one taken up again after a restart. An
 * eruption already going on keeps the bombs it began with.
 */
public final class BombMarks {
    /** Seconds after the main blast a bomb marked with none comes down: this, then a few seconds on for each. */
    static final float FIRST = 15, NEXT = 4;
    /** Its size when none is given: one of the big ones, with the full smoke trail. */
    static final float SIZE = 0.7f;
    /** How far, at the most, the block looked at is looked for. */
    static final int SIGHT = 1024;
    /** The latest second after the main blast a bomb may be marked for: the eruption's scene is over soon after. */
    static final int LAST = (CalderaTimeline.DURATION - CalderaTimeline.IGNITION_TICK) / 20 - 1;

    private BombMarks() {}

    /** The bombs marked in a level, for an eruption begun there now. */
    public static List<CalderaPreviewPacket.Mark> of(ServerLevel level) {
        return List.copyOf(Store.of(level).marks);
    }

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("bombs")
                .then(Commands.literal("mark")
                        .executes(ctx -> markSeen(ctx, SIZE, Float.NaN))
                        .then(Commands.argument("size", FloatArgumentType.floatArg(0.05f, 1f))
                                .executes(ctx -> markSeen(ctx, FloatArgumentType.getFloat(ctx, "size"), Float.NaN))
                                .then(Commands.argument("seconds", IntegerArgumentType.integer(0, LAST))
                                        .executes(ctx -> markSeen(ctx, FloatArgumentType.getFloat(ctx, "size"),
                                                IntegerArgumentType.getInteger(ctx, "seconds"))))))
                .then(Commands.literal("place")
                        .then(Commands.argument("column", ColumnPosArgument.columnPos())
                                .executes(ctx -> markAt(ctx, ColumnPosArgument.getColumnPos(ctx, "column"), SIZE, Float.NaN))
                                .then(Commands.argument("size", FloatArgumentType.floatArg(0.05f, 1f))
                                        .executes(ctx -> markAt(ctx, ColumnPosArgument.getColumnPos(ctx, "column"),
                                                FloatArgumentType.getFloat(ctx, "size"), Float.NaN))
                                        .then(Commands.argument("seconds", IntegerArgumentType.integer(0, LAST))
                                                .executes(ctx -> markAt(ctx, ColumnPosArgument.getColumnPos(ctx, "column"),
                                                        FloatArgumentType.getFloat(ctx, "size"),
                                                        IntegerArgumentType.getInteger(ctx, "seconds")))))))
                .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
                .then(Commands.literal("remove")
                        .then(Commands.argument("n", IntegerArgumentType.integer(1, CalderaPreviewPacket.MAX_MARKS))
                                .executes(ctx -> remove(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "n")))))
                .then(Commands.literal("clear").executes(ctx -> clear(ctx.getSource())));
    }

    /**
     * The ground the player looks at, as far as it is loaded: the first block in the line of sight that is not air
     * (leaves and water too: the bomb comes down on the ground under them).
     */
    private static int markSeen(CommandContext<CommandSourceStack> ctx, float size, float seconds) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        int reach = Math.min(SIGHT, level.getServer().getPlayerList().getViewDistance() * 16);
        // The command's own place and facing (the player's, or as execute set them), from the eye of who gives it.
        Vec3 eye = source.getPosition();
        if (source.getEntity() != null) eye = eye.add(0, source.getEntity().getEyeHeight(), 0);
        Vec3 look = Vec3.directionFromRotation(source.getRotation());
        net.minecraft.core.BlockPos.MutableBlockPos m = new net.minecraft.core.BlockPos.MutableBlockPos();
        // A step of half a block: no block the line goes through is missed by much, and nothing unloaded is read.
        for (double d = 1; d <= reach; d += 0.5) {
            m.set(eye.x + look.x * d, eye.y + look.y * d, eye.z + look.z * d);
            if (m.getY() < level.getMinBuildHeight() || !com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) break;
            if (m.getY() >= level.getMaxBuildHeight()) continue;
            if (!level.getBlockState(m).isAir()) return mark(source, level, m.getX(), m.getZ(), size, seconds);
        }
        source.sendFailure(Component.translatable("command.fts_geology.bombs.none_seen", reach));
        return 0;
    }

    private static int markAt(CommandContext<CommandSourceStack> ctx, ColumnPos column, float size, float seconds) {
        return mark(ctx.getSource(), ctx.getSource().getLevel(), column.x(), column.z(), size, seconds);
    }

    /** A bomb marked on the ground of a column: where the eruption's own would strike it (leaves let through). */
    private static int mark(CommandSourceStack source, ServerLevel level, int x, int z, float size, float seconds) {
        Store store = Store.of(level);
        if (store.marks.size() >= CalderaPreviewPacket.MAX_MARKS) {
            source.sendFailure(Component.translatable("command.fts_geology.bombs.full", CalderaPreviewPacket.MAX_MARKS));
            return 0;
        }
        int y = com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)
                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
                : level.getChunkSource().getGenerator().getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, level,
                        level.getChunkSource().randomState());
        float at = Float.isNaN(seconds) ? FIRST + NEXT * store.marks.size() : seconds;
        store.marks.add(new CalderaPreviewPacket.Mark(x, y, z, size, at));
        store.setDirty();
        int n = store.marks.size();
        source.sendSuccess(() -> Component.translatable("command.fts_geology.bombs.marked", n, x, y, z,
                String.format(Locale.ROOT, "%.2f", size), String.format(Locale.ROOT, "%.0f", at)), false);
        return n;
    }

    private static int list(CommandSourceStack source) {
        List<CalderaPreviewPacket.Mark> marks = Store.of(source.getLevel()).marks;
        if (marks.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.bombs.empty"), false);
            return 0;
        }
        for (int i = 0; i < marks.size(); i++) {
            CalderaPreviewPacket.Mark m = marks.get(i);
            int n = i + 1;
            source.sendSuccess(() -> Component.translatable("command.fts_geology.bombs.line", n, m.x(), m.y(), m.z(),
                    String.format(Locale.ROOT, "%.2f", m.size()), String.format(Locale.ROOT, "%.0f", m.seconds())), false);
        }
        return marks.size();
    }

    private static int remove(CommandSourceStack source, int n) {
        Store store = Store.of(source.getLevel());
        if (n > store.marks.size()) {
            source.sendFailure(Component.translatable("command.fts_geology.bombs.no_such", n));
            return 0;
        }
        store.marks.remove(n - 1);
        store.setDirty();
        int left = store.marks.size();
        source.sendSuccess(() -> Component.translatable("command.fts_geology.bombs.removed", n, left), false);
        return 1;
    }

    private static int clear(CommandSourceStack source) {
        Store store = Store.of(source.getLevel());
        int was = store.marks.size();
        store.marks.clear();
        store.setDirty();
        source.sendSuccess(() -> Component.translatable("command.fts_geology.bombs.cleared", was), false);
        return was;
    }

    static final class Store extends SavedData {
        final List<CalderaPreviewPacket.Mark> marks = new ArrayList<>();

        static Store of(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(Store::load, Store::new, "fts_geology_bomb_marks");
        }

        static Store load(CompoundTag tag) {
            Store s = new Store();
            for (Tag t : tag.getList("Marks", Tag.TAG_COMPOUND)) {
                CompoundTag e = (CompoundTag) t;
                if (s.marks.size() < CalderaPreviewPacket.MAX_MARKS) {
                    s.marks.add(new CalderaPreviewPacket.Mark(e.getInt("X"), e.getInt("Y"), e.getInt("Z"),
                            e.getFloat("Size"), e.getFloat("Seconds")));
                }
            }
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (CalderaPreviewPacket.Mark m : marks) {
                CompoundTag e = new CompoundTag();
                e.putInt("X", m.x());
                e.putInt("Y", m.y());
                e.putInt("Z", m.z());
                e.putFloat("Size", m.size());
                e.putFloat("Seconds", m.seconds());
                list.add(e);
            }
            tag.put("Marks", list);
            return tag;
        }
    }
}
