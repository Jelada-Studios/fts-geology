// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

/**
 * Moves a player to a place /geology find or field turned up, once the ground there has loaded.
 *
 * <p>The place is usually thousands of blocks away and not generated yet. Loading it from the server
 * thread stops the game until it is built, and loading it from inside the chunk system's own callback
 * hung the server for good. Here a ticket keeps the area loading on the world generation threads, the
 * server looks each tick whether it is ready, and moves the player only then.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class SiteTeleport {

    private SiteTeleport() {}

    /** How long a destination is waited for; the ticket drops itself after this if nothing removes it. */
    private static final int WAIT_TICKS = 1200;
    /** Keyed by request, so two waits for the same place do not share, and drop, one ticket. */
    private static final TicketType<Long> TICKET = TicketType.create("fts_geology_teleport", Long::compareTo, WAIT_TICKS);
    /** Chunks fully loaded round the destination: five by five. */
    private static final int RADIUS = 2;

    private record Request(long id, CommandSourceStack source, UUID player, ServerLevel level, int x, int z,
                           ChunkPos centre, int startTick, long startNanos, Probe probe, int index) {}

    /**
     * Spots that must pass a look at the loaded blocks before anyone is set down (as by a dike, DikeLanding): each is
     * loaded in turn, the first that passes is taken, and when none does the source is told so.
     */
    interface Probe {
        int size();

        int x(int i);

        int z(int i);

        /** Where to stand at spot {@code i}, or null where it does not pass. On the server thread, its area loaded. */
        Landing check(ServerLevel level, int i);

        /** Told once a spot has passed, after the player has been moved. */
        void landed(CommandSourceStack source, int i, Landing at);

        /** Told when no spot passed. */
        void none(CommandSourceStack source);
    }

    /** Where a player is set down and the way they face. */
    record Landing(int x, int y, int z, float yaw, float pitch) {}

    /** Touched on the server thread only. */
    private static final List<Request> PENDING = new ArrayList<>();
    private static long nextId;

    /**
     * Starts loading round x, z and moves the source's player there when it is ready. Without a player,
     * as from the console, it reports the ground height instead. Call on the server thread.
     */
    static void request(CommandSourceStack source, ServerLevel level, int x, int z) {
        request(source, level, x, z, null);
    }

    /** As {@link #request(CommandSourceStack, ServerLevel, int, int)}, the spots of a probe tried in turn. */
    static void request(CommandSourceStack source, ServerLevel level, Probe probe) {
        if (probe.size() == 0) {
            probe.none(source);
            return;
        }
        request(source, level, probe.x(0), probe.z(0), probe);
    }

    private static void request(CommandSourceStack source, ServerLevel level, int x, int z, Probe probe) {
        UUID player = source.getEntity() instanceof ServerPlayer p ? p.getUUID() : null;
        // One wait per player: a second command replaces the first.
        if (player != null) {
            PENDING.removeIf(r -> {
                if (!player.equals(r.player())) return false;
                release(r);
                return true;
            });
        }
        Request r = start(source, player, level, x, z, probe, 0, System.nanoTime());
        PENDING.add(r);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.teleport.waiting")
                .withStyle(ChatFormatting.GRAY), false);
    }

    /** A new wait with its ticket, for a spot or a probe's spot {@code index}. */
    private static Request start(CommandSourceStack source, UUID player, ServerLevel level, int x, int z, Probe probe,
                                 int index, long startNanos) {
        ChunkPos centre = new ChunkPos(x >> 4, z >> 4);
        Request r = new Request(nextId++, source, player, level, x, z, centre, level.getServer().getTickCount(),
                startNanos, probe, index);
        level.getChunkSource().addRegionTicket(TICKET, centre, RADIUS, r.id());
        return r;
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || PENDING.isEmpty()) return;
        MinecraftServer server = event.getServer();
        List<Request> next = null;
        Iterator<Request> it = PENDING.iterator();
        while (it.hasNext()) {
            Request r = it.next();
            ServerPlayer p = r.player() == null ? null : server.getPlayerList().getPlayer(r.player());
            if (r.player() != null && p == null) {
                // Left the game while waiting.
                release(r);
                it.remove();
            } else if (ready(r)) {
                long ms = (System.nanoTime() - r.startNanos()) / 1_000_000;
                if (r.probe() != null) {
                    // A probe's spot: looked at, and the next one loaded when it does not pass.
                    Landing at = look(r);
                    release(r);
                    it.remove();
                    if (at == null) {
                        int i = r.index() + 1;
                        if (i < r.probe().size()) {
                            if (next == null) next = new ArrayList<>();
                            next.add(start(r.source(), r.player(), r.level(), r.probe().x(i), r.probe().z(i), r.probe(),
                                    i, r.startNanos()));
                        } else {
                            r.probe().none(r.source());
                        }
                        continue;
                    }
                    if (p != null) {
                        p.teleportTo(r.level(), at.x() + 0.5, at.y(), at.z() + 0.5, at.yaw(), at.pitch());
                    } else {
                        r.source().sendSuccess(() -> Component.translatable("command.fts_geology.teleport.ready",
                                at.x(), at.y(), at.z(), ms), false);
                    }
                    GeysersMod.LOGGER.info("Teleport destination {} {} {} passed (spot {} of {}) after {} ms", at.x(),
                            at.y(), at.z(), r.index() + 1, r.probe().size(), ms);
                    r.probe().landed(r.source(), r.index(), at);
                    continue;
                }
                int y = r.level().getHeight(Heightmap.Types.MOTION_BLOCKING, r.x(), r.z());
                if (y <= r.level().getMinBuildHeight()) {
                    // An empty column: nothing to stand on, and the void under it.
                    r.source().sendFailure(Component.translatable("command.fts_geology.teleport.empty"));
                    release(r);
                    it.remove();
                    continue;
                }
                if (p != null) {
                    p.teleportTo(r.level(), r.x() + 0.5, y + 1, r.z() + 0.5, p.getYRot(), p.getXRot());
                } else {
                    r.source().sendSuccess(() -> Component.translatable("command.fts_geology.teleport.ready",
                            r.x(), y, r.z(), ms), false);
                }
                GeysersMod.LOGGER.info("Teleport destination {} {} {} loaded after {} ms", r.x(), y, r.z(), ms);
                release(r);
                it.remove();
            } else if (server.getTickCount() - r.startTick() >= WAIT_TICKS - 20) {
                r.source().sendFailure(Component.translatable("command.fts_geology.teleport.timeout"));
                GeysersMod.LOGGER.info("Teleport destination {} {} not loaded after {} ticks", r.x(), r.z(),
                        WAIT_TICKS - 20);
                release(r);
                it.remove();
            }
        }
        if (next != null) PENDING.addAll(next);
    }

    /** A probe's look at its spot; a look that fails is a spot that does not pass, never a stopped server. */
    private static Landing look(Request r) {
        try {
            return r.probe().check(r.level(), r.index());
        } catch (RuntimeException e) {
            GeysersMod.LOGGER.warn("Teleport spot {} {} could not be looked at", r.x(), r.z(), e);
            return null;
        }
    }

    /** The destination chunk and the eight round it are loaded, so standing there reads nothing that is not. */
    private static boolean ready(Request r) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (r.level().getChunkSource().getChunkNow(r.centre().x + dx, r.centre().z + dz) == null) return false;
            }
        }
        return true;
    }

    private static void release(Request r) {
        r.level().getChunkSource().removeRegionTicket(TICKET, r.centre(), RADIUS, r.id());
    }

    /** Drops every wait; called when a server stops. */
    public static void clear() {
        PENDING.clear();
    }
}
