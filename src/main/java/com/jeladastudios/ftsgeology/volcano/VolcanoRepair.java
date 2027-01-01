// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * A large volcano left unfinished, put right (round 297). World generation leaves a large volcano a flat top and a
 * marker in its chamber; the marker, once its chunk ticks, cuts the crater and lays the core (VolcanoBuilder
 * finishFieldVolcano). On a friend's server one large stratovolcano stood with its flat top and no core at all, whatever
 * the players did: the marker had gone or never come, and nothing was left to finish it. That could not be made to
 * happen anywhere else (the same jar, seed and revision, with and without the pack, finished it every time).
 *
 * <p>So whenever a player stands on a planned large volcano, its middle is looked at, once a session: every finished
 * large volcano keeps a core down its middle column (its summit blown off too), so none there, and nothing blown off,
 * means it was never finished, and a marker is put back in its chamber, where world generation puts it; the usual
 * finishing does the rest.
 * Written to the log as a warning, so the server's report shows it. {@code /geology repair} asks the same of the large
 * volcano nearest the player, any player (the command is open to all), and tells them what it found.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class VolcanoRepair {
    private VolcanoRepair() {}

    public enum Result { NONE, NOT_READY, NOT_LOADED, WHOLE, WAITING, PLACED }

    /** Volcanoes found whole or put right this session, by centre: not looked at again. */
    private static final Map<Long, Result> DONE = new HashMap<>();
    /** When each player last used the command: once in ten seconds. */
    private static final Map<UUID, Long> ASKED = new HashMap<>();
    public static void clear() {
        DONE.clear();
        ASKED.clear();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        ServerLevel level = event.getServer().overworld();
        if (level == null || level.getGameTime() % 100L != 0L) return;
        for (ServerPlayer p : level.players()) {
            int x = p.getBlockX(), z = p.getBlockZ();
            if (!VolcanoField.readyAround(level, x, z, 0)) continue;
            VolcanoField.Site s = VolcanoField.nearestLarge(level, x, z);
            if (s == null || Math.hypot(x - s.x(), z - s.z()) > s.edificeReach()) continue;
            if (DONE.containsKey(key(s))) continue;
            // The plan read off the generator, as the marker reads it (it must come out as it did at generation).
            com.jeladastudios.ftsgeology.hydrology.RiverNetwork.mayWait(() -> check(level, s));
        }
    }

    private static long key(VolcanoField.Site s) {
        return ((long) s.x() << 32) ^ (s.z() & 0xFFFFFFFFL);
    }

    /**
     * Looks at one planned large volcano and puts its marker back if it was never finished. Only where generation
     * leaves a marker (a live volcano on land or an island, not an extinct one), only a cone whose core sits on its own
     * middle (a stratovolcano or a shield; a caldera's and a fissure's sit off it), only where the mountain was built
     * (its middle stands well over the plan's foot: not land made before large volcanoes were on, or with a different
     * share of them), never while its finishing runs, and never where the chamber's lava disc was laid (finished).
     */
    static Result check(ServerLevel level, VolcanoField.Site s) {
        Result known = DONE.get(key(s));
        // One put right is looked at again (its marker waiting, or the live core it became); the rest are settled.
        if (known == Result.PLACED) DONE.remove(key(s));
        else if (known != null) return known;
        if (!s.setting().active() || s.activity() == VolcanoActivity.EXTINCT
                || (s.type() != VolcanoType.STRATOVOLCANO && s.type() != VolcanoType.SHIELD)) {
            DONE.put(key(s), Result.WHOLE);
            return Result.WHOLE;
        }
        // Asked before the plan is worked out: a player settled within the mountain's reach but out of sight of its middle
        // had it worked out anew every few seconds, for nothing.
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, s.x(), s.z())) return Result.NOT_LOADED;
        VolcanoPlan.Ctx c = VolcanoBuilder.fieldCtx(level, s);
        if (c == null || c.summitY <= c.baseY) {
            DONE.put(key(s), Result.NONE);
            return Result.NONE;
        }
        BlockPos centre = new BlockPos(c.x, c.reservoirY, c.z);
        if (!com.jeladastudios.ftsgeology.util.Loaded.block(level, centre)) return Result.NOT_LOADED;
        if (VolcanoBuilder.FINISHING.containsKey(centre.asLong())) return Result.WAITING;
        // A core anywhere down the middle: a marker still to finish it, or the live volcano it became.
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, c.x, c.z);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int y = Math.max(top, c.summitY) + 8; y >= Math.max(level.getMinBuildHeight(), c.reservoirY - 4); y--) {
            BlockEntity be = level.getBlockEntity(at.set(c.x, y, c.z));
            if (be instanceof VolcanoCoreBlockEntity v) {
                if (v.isFieldPending()) return Result.WAITING;
                DONE.put(key(s), Result.WHOLE);
                return Result.WHOLE;
            }
        }
        // Finished: the chamber's lava disc lies where the marker stood. Blown off: its core went down the column too.
        if (level.getBlockState(centre).getFluidState().is(net.minecraft.tags.FluidTags.LAVA)
                || com.jeladastudios.ftsgeology.volcano.preview.SummitBlast.blown(level, c.x, c.z)) {
            DONE.put(key(s), Result.WHOLE);
            return Result.WHOLE;
        }
        // The mountain itself: its middle well up its cone (generation stops it short of the summit the finishing
        // builds). Flat country there is land made without it, and nothing is built into it. Read through water (round
        // 299): open sea where an island was planned but never made (a world older than its islands) stood as high as
        // the sea's face, and an island's summit was built up out of the waves.
        int ground = level.getHeight(Heightmap.Types.OCEAN_FLOOR, c.x, c.z);
        if (ground - 1 < c.baseY + (c.summitY - c.baseY) * 0.4
                || (s.setting().ocean() && ground - 1 < level.getSeaLevel())) {
            DONE.put(key(s), Result.NONE);
            return Result.NONE;
        }
        // Into the chamber's rock, as generation puts it; a player's block there is left alone.
        net.minecraft.world.level.block.state.BlockState there = level.getBlockState(centre);
        if (there.hasBlockEntity() || com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(there)) {
            DONE.put(key(s), Result.NONE);
            return Result.NONE;
        }
        level.setBlock(centre, ModBlocks.VOLCANO_CORE.get().defaultBlockState(), 3);
        if (level.getBlockEntity(centre) instanceof VolcanoCoreBlockEntity v) v.markFieldPending();
        DONE.put(key(s), Result.PLACED);
        GeysersMod.LOGGER.warn("Large volcano at {}, {} stood unfinished with no core (top y {}, plan summit y {}); "
                + "its marker is put back at y {}", c.x, c.z, top - 1, c.summitY, c.reservoirY);
        com.jeladastudios.ftsgeology.util.ServerReport.event("volcano_repaired", "at", c.x + " " + c.z, "top", top - 1,
                "summit", c.summitY);
        return Result.PLACED;
    }

    /** {@code /geology repair}: the large volcano nearest the player looked at, and put right if it needs it. */
    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("repair").executes(ctx -> {
            CommandSourceStack src = ctx.getSource();
            ServerLevel level = src.getLevel();
            if (level.dimension() != Level.OVERWORLD) {
                src.sendFailure(Component.translatable("command.fts_geology.repair.none"));
                return 0;
            }
            if (src.getEntity() instanceof ServerPlayer p) {
                Long last = ASKED.get(p.getUUID());
                if (last != null && level.getGameTime() - last < 200) {
                    src.sendFailure(Component.translatable("command.fts_geology.repair.wait"));
                    return 0;
                }
                ASKED.put(p.getUUID(), level.getGameTime());
            }
            int x = (int) Math.floor(src.getPosition().x), z = (int) Math.floor(src.getPosition().z);
            if (!VolcanoField.readyAround(level, x, z, 0)) {
                src.sendFailure(Component.translatable("command.fts_geology.repair.not_ready"));
                return 0;
            }
            VolcanoField.Site s = VolcanoField.nearestLarge(level, x, z);
            if (s == null || Math.hypot(x - s.x(), z - s.z()) > Math.max(600, s.edificeReach())) {
                src.sendFailure(Component.translatable("command.fts_geology.repair.none"));
                return 0;
            }
            Result[] got = {Result.NONE};
            com.jeladastudios.ftsgeology.hydrology.RiverNetwork.mayWait(() -> got[0] = check(level, s));
            Result r = got[0];
            String k = switch (r) {
                case NONE -> "none";
                case NOT_READY -> "not_ready";
                case NOT_LOADED -> "not_loaded";
                case WHOLE -> "whole";
                case WAITING -> "waiting";
                case PLACED -> "placed";
            };
            Component msg = Component.translatable("command.fts_geology.repair." + k)
                    .withStyle(r == Result.PLACED ? ChatFormatting.GOLD : ChatFormatting.GRAY);
            src.sendSuccess(() -> msg, false);
            return r == Result.NONE || r == Result.NOT_LOADED ? 0 : 1;
        });
    }
}
