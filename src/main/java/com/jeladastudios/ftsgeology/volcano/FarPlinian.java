// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Comparator;
import java.util.Iterator;
import java.util.Map;

/**
 * A large stratovolcano's clock kept while nobody is near it (round 297; the owner: once a volcano's ground has been
 * loaded, its count goes on, and it may wake for a Plinian eruption with players kilometres off). A volcano's core
 * counts its quiet down only while its chunk ticks, so one a player saw once and left never woke again. Here every
 * large stratovolcano that could have a Plinian eruption of its own (stratoPlinianChance over 0) is written down as its
 * core ticks: where it is, how long its quiet still runs. Once a second the clocks of those not ticking run on.
 *
 * <p>When one's quiet runs out while it is away, it may wake only for a Plinian eruption: the same draw as a core's own
 * (the world's age, the gap between two, stratoPlinianChance; {@code VolcanoCoreBlockEntity.drawPlinian}), and only with
 * a player within {@code stratoPlinianReach} blocks to see it. Drawn, its chunk is loaded for a minute; the core takes
 * the far clock up as it ticks (the waking, its warning, its scene, all its own) and holds its ground itself from then.
 * Not drawn, or nobody near: its ordinary eruption passes unseen, the world untouched, and a new quiet is counted.</p>
 *
 * <p>Nothing here with stratoPlinianChance 0 (the release's default) or stratoPlinianReach 0.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class FarPlinian {
    private FarPlinian() {}

    private static final String DATA = "fts_geology_far_plinian";
    /** Loads a far volcano's core chunk for a minute when it wakes for a Plinian eruption; its own hold follows. */
    private static final TicketType<ChunkPos> WAKE = TicketType.create("fts_far_plinian", Comparator.comparingLong(ChunkPos::toLong), 1200);
    /** Ticks after which a core not heard from is taken to be away. */
    private static final long AWAY = 60;
    /** Ticks a woken core has to answer, its chunk loaded again each second meanwhile, before it is taken to be gone. */
    private static final long ANSWER = 6000;

    /** One volcano's far clock. */
    static final class Entry {
        int timer;          // ticks of quiet left
        int magnitude;
        boolean rift, sealed;
        /** Advanced while away: the core takes timer and plinian up when it next ticks. */
        boolean advanced, plinian;
        long seen = Long.MIN_VALUE / 2;   // game time the core last ticked (not saved: away until it ticks)
        long called = Long.MIN_VALUE / 2; // game time its chunk was loaded for a waking

        CompoundTag save(long key) {
            CompoundTag t = new CompoundTag();
            t.putLong("Pos", key);
            t.putInt("Timer", timer);
            t.putInt("Magnitude", magnitude);
            if (rift) t.putBoolean("Rift", true);
            if (sealed) t.putBoolean("Sealed", true);
            if (advanced) t.putBoolean("Advanced", true);
            if (plinian) t.putBoolean("Plinian", true);
            if (plinian) t.putLong("Called", called);
            return t;
        }

        static Entry load(CompoundTag t) {
            Entry e = new Entry();
            e.timer = t.getInt("Timer");
            e.magnitude = t.getInt("Magnitude");
            e.rift = t.getBoolean("Rift");
            e.sealed = t.getBoolean("Sealed");
            e.advanced = t.getBoolean("Advanced");
            e.plinian = t.getBoolean("Plinian");
            if (t.contains("Called")) e.called = t.getLong("Called");
            return e;
        }
    }

    /** The world's far clocks, kept with the overworld. */
    static final class Clocks extends SavedData {
        final Map<Long, Entry> entries = new java.util.HashMap<>();

        static Clocks load(CompoundTag tag) {
            Clocks c = new Clocks();
            ListTag list = tag.getList("Volcanoes", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag t = list.getCompound(i);
                c.entries.put(t.getLong("Pos"), Entry.load(t));
            }
            return c;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            ListTag list = new ListTag();
            for (Map.Entry<Long, Entry> e : entries.entrySet()) list.add(e.getValue().save(e.getKey()));
            tag.put("Volcanoes", list);
            return tag;
        }
    }

    private static Clocks clocks(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(Clocks::load, Clocks::new, DATA);
    }

    /** Whether far clocks are kept at all: a Plinian eruption of a volcano's own is possible and may be far. */
    public static boolean on() {
        return GeyserConfig.STRATO_PLINIAN_CHANCE.get() > 0 && GeyserConfig.STRATO_PLINIAN_REACH.get() > 0;
    }

    /**
     * From a dormant, quiet core once a second: written down if it is a volcano that may have a Plinian eruption, and
     * given its far clock back if that ran on while it was away. Returns the timer the core should hold, or
     * {@code timer} itself; {@code wakes} gets whether it has woken for a Plinian eruption while away.
     */
    public static int seen(ServerLevel level, BlockPos core, int timer, int magnitude, boolean rift, boolean sealed,
                           boolean eligible, boolean[] wakes) {
        wakes[0] = false;
        wakes[1] = false;
        if (level.dimension() != Level.OVERWORLD) return timer;
        Clocks c = clocks(level);
        long key = core.asLong();
        if (!on() || !eligible) {
            if (c.entries.remove(key) != null) c.setDirty();
            return timer;
        }
        Entry e = c.entries.get(key);
        if (e == null) {
            e = new Entry();
            c.entries.put(key, e);
        }
        if (e.advanced) {
            timer = e.timer;
            wakes[0] = e.plinian;
            // A quiet counted away: the waking ahead is a new one, its Plinian draw not yet made.
            wakes[1] = true;
            e.advanced = false;
            e.plinian = false;
        }
        e.timer = timer;
        e.magnitude = magnitude;
        e.rift = rift;
        e.sealed = sealed;
        e.seen = level.getGameTime();
        c.setDirty();
        return timer;
    }

    /** A core that has woken, erupted or gone: its far clock is not kept while it holds its own ground. */
    public static void forget(ServerLevel level, BlockPos core) {
        if (level.dimension() != Level.OVERWORLD) return;
        Clocks c = clocks(level);
        if (c.entries.remove(core.asLong()) != null) c.setDirty();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer() == null) return;
        ServerLevel level = event.getServer().overworld();
        if (level == null || level.getGameTime() % 20L != 0L || !on()) return;
        // Eruptions off, or held back for a lesson: every clock stops, near or far.
        if (!GeyserConfig.VOLCANO_ERUPTIONS.get() || com.jeladastudios.ftsgeology.quake.NaturalHazards.held()) return;
        Clocks c = clocks(level);
        if (c.entries.isEmpty()) return;
        long now = level.getGameTime();
        int reach = GeyserConfig.STRATO_PLINIAN_REACH.get();
        boolean dirty = false;
        for (Iterator<Map.Entry<Long, Entry>> it = c.entries.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<Long, Entry> me = it.next();
            Entry e = me.getValue();
            if (now - e.seen <= AWAY) continue; // its core ticks: its own clock runs
            BlockPos core = BlockPos.of(me.getKey());
            // Its chunk ticks and its core does not answer: gone (mined out) or not a quiet volcano any more.
            if (level.isPositionEntityTicking(core) && !(e.advanced && e.plinian && now - e.called < 200)) {
                it.remove();
                dirty = true;
                continue;
            }
            if (e.advanced && e.plinian) {
                // Called to wake: its chunk kept loaded until it answers (a restart in between included).
                if (now - e.called > ANSWER) {
                    it.remove();
                    dirty = true;
                    GeysersMod.LOGGER.info("Far Plinian: the volcano at {} did not answer its waking; forgotten", core);
                } else {
                    ChunkPos cp = new ChunkPos(core);
                    level.getChunkSource().addRegionTicket(WAKE, cp, 2, cp);
                }
                continue;
            }
            e.timer -= 20;
            e.advanced = true;
            dirty = true;
            int window = VolcanoUnrest.window(e.sealed);
            if (e.timer > window) continue;
            // Its quiet has run out away from everyone: a Plinian eruption, or nothing seen and a new quiet.
            BlockPos summit = core.above();
            boolean near = nearest(level, summit) <= (double) reach * reach;
            if (near && com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity.drawPlinian(level, summit,
                    e.magnitude, e.rift, com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO)) {
                e.plinian = true;
                e.timer = com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity.plinianWaking();
                e.called = now;
                ChunkPos cp = new ChunkPos(core);
                level.getChunkSource().addRegionTicket(WAKE, cp, 2, cp);
                GeysersMod.LOGGER.info("Far Plinian: the volcano at {} wakes for a Plinian eruption while away", core);
            } else {
                e.timer = com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity.quietRoll(level, e.sealed);
                com.jeladastudios.ftsgeology.util.Diagnostics.info("Far Plinian: the volcano at {} slept on unseen ({}); next waking in {} s",
                        core, near ? "no Plinian drawn" : "nobody within reach", e.timer / 20);
            }
        }
        if (dirty) c.setDirty();
    }

    /** The squared distance over the ground from a place to the nearest player in the level. */
    private static double nearest(ServerLevel level, BlockPos at) {
        double best = Double.MAX_VALUE;
        for (ServerPlayer p : level.players()) {
            double dx = p.getX() - at.getX() - 0.5, dz = p.getZ() - at.getZ() - 0.5;
            best = Math.min(best, dx * dx + dz * dz);
        }
        return best;
    }
}
