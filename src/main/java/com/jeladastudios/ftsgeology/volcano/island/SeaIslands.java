// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.network.SeaIslandPacket;
import com.jeladastudios.ftsgeology.util.TickBudget;
import com.jeladastudios.ftsgeology.volcano.island.IslandClock.Stage;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The islands being born, and once born, of each level (round 409): kept with the world, moved on each tick.
 *
 * <p>An island grows only while someone is within {@link #WATCHED} blocks to see it. Its chunks are held loaded for that
 * long and no longer; with nobody near the clock stands, and it goes on from there when someone comes back. Growing on
 * out of sight would mean either holding three hundred chunks for nobody or raising a finished island at a stroke under
 * the first one to sail by.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class SeaIslands extends SavedData {

    /** How near a player must be for an island to grow, blocks, and how near to be told of it. */
    static final int WATCHED = 1000, TOLD = 2000;
    /** Ticks between two tellings. */
    private static final int BEAT = 40;
    private static final int HOLD_TICKS = 100;
    /** A ring counts as shut only once no more than this is left to lay, blocks. */
    private static final int LEFT_OVER = 600;
    private static final TicketType<ChunkPos> HOLD = TicketType.create("fts_geology_sea_island",
            java.util.Comparator.comparingLong(ChunkPos::toLong), HOLD_TICKS);

    private final List<SeaIsland> islands = new ArrayList<>();
    private int nextId = 1;
    /** When the next island comes by itself. */
    private final BirthClock clock = new BirthClock();
    /** Who asked for an island, by its id: told if the world turns it down. Not kept. */
    private final java.util.Map<Integer, UUID> asked = new java.util.HashMap<>();

    private SeaIslands() {}

    private static SeaIslands load(CompoundTag tag) {
        SeaIslands s = new SeaIslands();
        for (Tag t : tag.getList("islands", Tag.TAG_COMPOUND)) s.islands.add(SeaIsland.load((CompoundTag) t));
        s.nextId = Math.max(1, tag.getInt("next"));
        s.clock.load(tag);
        return s;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (SeaIsland i : islands) list.add(i.save());
        tag.put("islands", list);
        tag.putInt("next", nextId);
        clock.save(tag);
        return tag;
    }

    static SeaIslands of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(SeaIslands::load, SeaIslands::new, "fts_geology_sea_islands");
    }

    /** Every island of the level. */
    List<SeaIsland> all() {
        return islands;
    }

    /** The island nearest a place, or null. */
    SeaIsland nearest(double x, double z) {
        SeaIsland best = null;
        double near = 1e18;
        for (SeaIsland i : islands) {
            double d = Math.hypot(i.plan.x() - x, i.plan.z() - z);
            if (d < near) {
                near = d;
                best = i;
            }
        }
        return best;
    }

    /** The rock the crust of an island's lava goes cold into at a place. */
    public static com.jeladastudios.ftsgeology.block.CoolingCrustBlock.Rock crustRock(int x, int z) {
        return IslandRocks.crustRock(x, z);
    }

    /** Whether an island stands or grows over a chunk: nothing else is to be put on its ground there. */
    public static boolean covers(ServerLevel level, ChunkPos c) {
        SeaIslands all = level.getDataStorage().get(SeaIslands::load, "fts_geology_sea_islands");
        if (all == null) return false;
        for (SeaIsland i : all.islands) {
            if (Math.hypot(c.getMiddleBlockX() - i.plan.x(), c.getMiddleBlockZ() - i.plan.z()) < i.foot() + 24) return true;
        }
        return false;
    }

    /** Begins an island at a place the first pass of {@link IslandSite} has let through. */
    SeaIsland begin(ServerLevel level, int x, int z, int depth, double wide, double speed, UUID asker) {
        double r = IslandSite.fitting(wide, depth);
        long seed = com.jeladastudios.ftsgeology.util.SeedHash.hash(level.getSeed() ^ level.getGameTime(), x, z, 0x15A2DL);
        SeaIsland i = new SeaIsland(nextId++, IslandShape.plan(seed, x, z, depth, r));
        i.speed = speed;
        islands.add(i);
        if (asker != null) asked.put(i.id, asker);
        setDirty();
        GeysersMod.LOGGER.info("SEA_ISLAND {} begins at {}, {}: {} blocks of water, radius {}, {} vents, speed {}", i.id, x, z, depth,
                r, i.plan.vents().length, speed);
        return i;
    }

    void remove(SeaIsland i) {
        islands.remove(i);
        setDirty();
    }

    /** The hours a whole birth takes at speed 1. */
    static double hours() {
        return GeyserConfig.SEA_ISLAND_HOURS.get();
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        if (now % BirthClock.BEAT == 0 && GeyserConfig.SEA_ISLANDS.get()) byItself(level);
        SeaIslands all = level.getDataStorage().get(SeaIslands::load, "fts_geology_sea_islands");
        if (all == null || all.islands.isEmpty()) return;
        for (int k = all.islands.size() - 1; k >= 0; k--) {
            SeaIsland i = all.islands.get(k);
            boolean seen = watched(level, i, WATCHED);
            boolean wakes = i.again.active() && i.ahead == null, old = i.state.stage == Stage.OLD && i.ahead == null && !wakes;
            // It ages whether anyone is by or not; the waves' work is made up when somebody is.
            if (i.state.stage.ordinal() >= Stage.QUIET.ordinal() && !i.stopped) i.days += 1 / 24000.0;
            if (old && !seen) {
                i.again.alone();
                continue;
            }
            if (seen && now % 20 == 0 && (!old || i.days / IslandWaves.YEAR - i.age.years > 1 / IslandWaves.YEAR)) all.hold(level, i);
            if (old && (i.stopped || i.bed == null)) continue;
            if (now % BEAT == 0 && !old) tell(level, i, !seen);
            if (i.stopped) continue;
            if (!seen) {
                i.paused++;
                if (++i.unseen % 1200 == 0) all.setDirty();
                if (i.waits() && i.unseen > UNSEEN) {
                    GeysersMod.LOGGER.info("SEA_ISLAND {} at {}, {} dies down: nobody came to see it", i.id, i.plan.x(), i.plan.z());
                    all.remove(i);
                }
                continue;
            }
            i.unseen = 0;
            long t0 = System.nanoTime();
            all.step(level, i);
            double ms = (System.nanoTime() - t0) / 1e6;
            i.meanMs += (ms - i.meanMs) * 0.005;
            i.worstMs = Math.max(i.worstMs, ms);
        }
    }

    /**
     * Whether a column lies on an island born at sea. Its lava leaves the biome alone: the waves take much of that ground
     * back, and the sea left over it had the colour of another biome.
     */
    public static boolean on(ServerLevel level, int x, int z) {
        SeaIslands all = level.getDataStorage().get(SeaIslands::load, "fts_geology_sea_islands");
        if (all == null) return false;
        for (SeaIsland i : all.islands) if (Math.hypot(i.plan.x() - x, i.plan.z() - z) < i.foot() + 16) return true;
        return false;
    }

    /** Ticks in a row with nobody near after which a birth nobody came to dies down, and one half grown no longer keeps others back. */
    private static final int UNSEEN = 240000;
    /** How near a player must be to hear that the sea boils somewhere, blocks: whoever is where the search began is. */
    private static final int HEARD = IslandSite.OFF_MOST + 200;
    private static volatile boolean looking;

    /**
     * With seaIslands on: now and then an island begins by itself out at sea, some way off someone who is on. A birth that
     * is due waits for a sea that will do ({@link BirthClock}); none falls due while another is on its way.
     */
    private static void byItself(ServerLevel level) {
        if (level.dimension() != net.minecraft.world.level.Level.OVERWORLD || level.players().isEmpty()) return;
        SeaIslands s = of(level);
        if (s.busy()) return;
        boolean was = s.clock.due();
        if (!s.clock.beat(IslandSetting.odds(BirthClock.BEAT, GeyserConfig.SEA_ISLAND_DAYS.get()), level.random.nextDouble())) return;
        s.setDirty();
        if (!was) GeysersMod.LOGGER.info("SEA_ISLAND a birth is due, and waits for its sea");
        ServerPlayer p = level.players().get(level.random.nextInt(level.players().size()));
        if (!looking && s.clock.tries(p.getBlockX(), p.getBlockZ())) s.seek(level, p);
    }

    /** Whether an island is being born or erupts again, and not one everybody left long ago. */
    private boolean busy() {
        for (SeaIsland i : islands) if (i.erupts() && i.unseen <= UNSEEN) return true;
        return false;
    }

    /**
     * One birth as chance makes them: some way off a player, where the plates bear such islands ({@link IslandSetting}), of
     * a size and a fate of its own: looked for now, by the command that tries it out. Returns whether a place is being
     * looked for.
     */
    static boolean chance(ServerLevel level) {
        if (looking || level.players().isEmpty() || level.dimension() != net.minecraft.world.level.Level.OVERWORLD) return false;
        SeaIslands s = of(level);
        if (s.busy()) return false;
        s.seek(level, level.players().get(level.random.nextInt(level.players().size())));
        return true;
    }

    /**
     * Looks for a birth's place round a player, off the server thread, and begins the island there. Nothing comes of it where
     * no such sea lies within reach. It goes by the plates of any overworld; in one with no sea to speak of, or none of a
     * fit depth, it finds no place.
     */
    private void seek(ServerLevel level, ServerPlayer p) {
        SeaIslands s = this;
        boolean first = clock.first(), ordinary = clock.ordinary(GeyserConfig.SEA_ISLAND_ORDINARY_DAYS.get());
        int px = p.getBlockX(), pz = p.getBlockZ(), keep = GeyserConfig.SEA_ISLAND_KEEP_AWAY.get();
        double r = GeyserConfig.SEA_ISLAND_RADIUS.get() * (0.7 + 0.4 * level.random.nextDouble());
        IslandClock.Fate fate = IslandClock.Fate.drawn(level.random.nextDouble());
        List<IslandSite.Shun> shun = new ArrayList<>();
        shun.add(new IslandSite.Shun(level.getSharedSpawnPos().getX(), level.getSharedSpawnPos().getZ(), keep));
        for (ServerPlayer q : level.players()) {
            shun.add(new IslandSite.Shun(q.getBlockX(), q.getBlockZ(), IslandSite.OFF - 2));
            net.minecraft.core.BlockPos bed = q.getRespawnDimension() == level.dimension() ? q.getRespawnPosition() : null;
            if (bed != null) shun.add(new IslandSite.Shun(bed.getX(), bed.getZ(), keep));
        }
        for (SeaIsland i : s.islands) shun.add(new IslandSite.Shun(i.plan.x(), i.plan.z(), i.foot() + 5 * r));
        java.util.Random random = new java.util.Random(level.random.nextLong());
        long until = System.nanoTime() + 20_000_000_000L;
        looking = true;
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                long t0 = System.nanoTime();
                IslandSite.Drawn at = IslandSite.draw(new IslandSite.World() {
                    @Override
                    public IslandSetting.Reading setting(int x, int z) {
                        if (!IslandSite.maySea(x, z)) return IslandSetting.Reading.NONE;
                        return IslandSetting.orOrdinary(IslandSetting.at(level, x, z), ordinary);
                    }

                    @Override
                    public IslandSite.Answer sea(int x, int z) {
                        return IslandSite.ask(level, x, z, r);
                    }
                }, px, pz, shun, random::nextDouble, () -> System.nanoTime() > until || !level.getServer().isRunning());
                // The first look tells how it went; those after it, minutes apart, only once they find a place.
                if (at != null || first) GeysersMod.LOGGER.info("SEA_ISLAND a place for a birth round {}, {}: {}, {} ms", px, pz,
                        at == null ? "none" : at, (System.nanoTime() - t0) / 1000000);
                return at;
            } finally {
                // Here, not on the server thread: a server that stops meanwhile would leave it set for the next world.
                looking = false;
            }
        }, com.jeladastudios.ftsgeology.command.FindCommands.fieldThread()).whenCompleteAsync((at, e) -> {
            if (e != null) GeysersMod.LOGGER.warn("The search for a birth's place failed", e);
            boolean free = at != null && !s.busy() && IslandSite.people(level, at.x(), at.z(), keep) == IslandSite.Why.FINE;
            for (SeaIsland i : s.islands) if (free && Math.hypot(i.plan.x() - at.x(), i.plan.z() - at.z()) < i.foot() + 5 * r) free = false;
            if (!free) {
                s.clock.missed();
                return;
            }
            SeaIsland i = s.begin(level, at.x(), at.z(), at.depth(), r, 1, null);
            i.fate = fate;
            i.own = true;
            GeysersMod.LOGGER.info("SEA_ISLAND {} begins by itself, {}, over {}, {} days due", i.id, fate, at.kind(),
                    String.format(java.util.Locale.ROOT, "%.2f", s.clock.days()));
            s.clock.born();
            hear(level, i);
        }, level.getServer());
    }

    /**
     * One line, once for a birth, to everyone within {@link #HEARD} blocks: which way the sea boils and about how far. It
     * waits for someone to come within {@link #WATCHED} blocks, and nothing of it is seen from farther off. The sixteen
     * points of the compass, so that whoever sails that far that way comes near enough. The setting hazardMessages hides it.
     */
    private static void hear(ServerLevel level, SeaIsland i) {
        for (ServerPlayer q : level.players()) {
            int dx = i.plan.x() - q.getBlockX(), dz = i.plan.z() - q.getBlockZ(), far = (int) Math.hypot(dx, dz);
            if (far > HEARD) continue;
            q.sendSystemMessage(Component.translatable("message.fts_geology.sea_island.begins",
                    com.jeladastudios.ftsgeology.command.RoughBearing.rounded(far),
                    Component.translatable("command.fts_geology.compass." + com.jeladastudios.ftsgeology.command.RoughBearing.fineName(dx, dz)))
                    .withStyle(net.minecraft.ChatFormatting.GOLD));
            GeysersMod.LOGGER.info("SEA_ISLAND {} told to a player {} blocks off, {}", i.id, far,
                    com.jeladastudios.ftsgeology.command.RoughBearing.fineName(dx, dz));
        }
    }

    /** Whether anyone is near enough to see it, or an operator keeps the vent's chunk loaded ({@code /forceload}). */
    private static boolean watched(ServerLevel level, SeaIsland i, double within) {
        if (level.getForcedChunks().contains(ChunkPos.asLong(i.plan.x() >> 4, i.plan.z() >> 4))) return true;
        for (ServerPlayer p : level.players()) {
            if (Math.hypot(p.getX() - i.plan.x(), p.getZ() - i.plan.z()) < within) return true;
        }
        return false;
    }

    /** Holds the island's chunks, and the ring round them a block set at the edge may ask, for a few seconds. */
    private void hold(ServerLevel level, SeaIsland i) {
        ChunkPos c = new ChunkPos(i.plan.x() >> 4, i.plan.z() >> 4);
        int d = (int) Math.ceil((i.foot() + 16) / 16) + 1;
        level.getChunkSource().addRegionTicket(HOLD, c, Math.min(d, 20), c);
    }

    private void step(ServerLevel level, SeaIsland i) {
        TickBudget.open(level.getServer().getTickCount());
        if (i.bed == null) {
            if (level.getGameTime() % 10 == 0) look(level, i);
            unrest(level, i);
            // The tremor runs on while the sea there is made and looked at.
            if (i.state.ticks < IslandClock.TREMOR) i.state.ticks += i.speed / (hours() / IslandClock.HOURS);
            return;
        }
        if (!i.ready(level)) return;
        Stage was = i.state.stage;
        if (i.again.active() && i.ahead == null) {
            // It has woken (round 423): the waves wait until it sleeps again.
            i.again(level);
            if (level.getGameTime() % 100 == 0 || !i.again.active()) setDirty();
            return;
        }
        if (was == Stage.OLD && i.ahead == null) {
            if (level.getGameTime() % 100 == 0 && !erupts()) i.again.maybe(level);
            // The new land settles before the waves come to it, at once where a command let its first days pass.
            if (i.settle(level, i.days > IslandClock.QUIET / 24000.0) && i.fate != IslandClock.Fate.SHOAL) i.age.tick(level, i.days / IslandWaves.YEAR);
            if (level.getGameTime() % 200 == 0) setDirty();
            return;
        }
        if (was == Stage.QUIET && i.ahead == null && i.plugged) i.settle(level, false);
        double rate = IslandClock.rate(i.budget, hours());
        double rim = was == Stage.CLOSING ? i.rim(level) : -99;
        // The lava waits for the last of the fall: what is not laid by then never would be.
        if (i.lacking() > LEFT_OVER) rim = Math.min(rim, 1);
        boolean spent = false;
        if (i.ahead == null && (was == Stage.LAVA || was == Stage.QUIET && !i.plugged || rim >= 2 && i.state.open <= 0)) {
            int pours = i.pours;
            spent = i.crater(level);
            if (pours == 0 && i.pours > 0) {
                answer(level, i, Component.translatable("command.fts_geology.island.lava_up", i.plan.x(), i.plan.z()));
            }
            // The ring counts as shut once its pool is filled as well.
            if (!i.plugged) rim = Math.min(rim, 1);
        }
        if (i.ahead != null) ahead(level, i);
        else {
            IslandClock.tick(i.state, i.plan, i.budget, hours(), i.speed, new IslandClock.Facts(true, i.behind(rate), rim, spent, i.fate,
                    GeyserConfig.SEA_ISLAND_BURSTS.get()));
            i.blowOut(level, i.speed / (hours() / IslandClock.HOURS));
        }
        if (i.state.stage.building() || i.ahead != null) {
            double ms = GeyserConfig.SEA_ISLAND_MS.get() * Math.max(1, Math.min(5, i.speed));
            long nanos = Math.min(TickBudget.slice(0.4), (long) (ms * 1e6));
            i.lay(level, rate * i.strength(), (int) (GeyserConfig.SEA_ISLAND_WRITES.get() * Math.max(1, Math.min(5, i.speed))), nanos);
        }
        if (i.state.stage != was) {
            // Worn out with its breach still open: no lava ever covered it, and the sea takes such an island back.
            if (was == Stage.CLOSING && i.state.stage == Stage.QUIET && i.ahead == null) i.fate = IslandClock.Fate.ISLET;
            GeysersMod.LOGGER.info("SEA_ISLAND {} {} -> {}: crest {}, {} blocks laid, {} lacking, mean {} ms, worst {} ms", i.id, was,
                    i.state.stage, String.format(java.util.Locale.ROOT, "%.1f", i.state.crest), i.laid, i.lacking(),
                    String.format(java.util.Locale.ROOT, "%.3f", i.meanMs), String.format(java.util.Locale.ROOT, "%.2f", i.worstMs));
            tell(level, i, false);
            setDirty();
        }
        if (level.getGameTime() % 100 == 0) setDirty();
        unrest(level, i);
        if (i.ahead == null) i.blast(level);
    }

    /** What the instruments read of it: a swarm before it breaks out, an eruption while it lasts, nothing once it is quiet. */
    private static void unrest(ServerLevel level, SeaIsland i) {
        if (level.getGameTime() % 20 != 0) return;
        Stage s = i.state.stage;
        net.minecraft.core.BlockPos vent = new net.minecraft.core.BlockPos(i.plan.x(), level.getSeaLevel(), i.plan.z());
        if (s == Stage.QUIET || s == Stage.OLD) {
            com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.settle(vent);
            return;
        }
        double progress = s == Stage.TREMOR ? 0.9 * Math.min(1, i.state.ticks / IslandClock.TREMOR) : 1;
        com.jeladastudios.ftsgeology.volcano.VolcanoUnrest.tick(level, vent, 4, progress, s == Stage.TREMOR || s == Stage.MOUND);
    }

    /** Runs an island ahead to the stage a command asked for: the crest goes to that stage's beginning, laid at once. */
    private void ahead(ServerLevel level, SeaIsland i) {
        Stage to = i.ahead;
        double crest = i.crestAt(to);
        if (i.aheadAll <= 0) i.aheadBegins(crest);
        i.state.due = Math.max(i.state.due, i.budget.blocks(crest));
        i.state.crest = i.budget.crest(i.state.due);
        i.state.open = to.ordinal() > Stage.CLOSING.ordinal() ? 0 : 1;
        if (i.settled) {
            if (to.ordinal() > i.state.stage.ordinal()) i.state.go(to);
            i.ahead = null;
            i.settled = false;
            i.aheadAll = 0;
            // The crater is still wet where it runs ahead to its lava: what is told then is told when the lava is up.
            if (to != Stage.LAVA) answer(level, i, Component.translatable("command.fts_geology.island.there", stageName(i.state.stage)));
        }
    }

    /** Remembers who asked for something of an island, to be told when it comes about. */
    void askedBy(SeaIsland i, UUID who) {
        if (who != null) asked.put(i.id, who);
    }

    /** Tells the one who asked, while they are on. */
    void answer(ServerLevel level, SeaIsland i, Component line) {
        UUID who = asked.get(i.id);
        ServerPlayer p = who == null ? null : level.getServer().getPlayerList().getPlayer(who);
        if (p != null) p.sendSystemMessage(line.copy().withStyle(net.minecraft.ChatFormatting.GOLD));
    }

    static Component stageName(Stage s) {
        return Component.translatable("command.fts_geology.island.stage." + s.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** Whether someone is near enough for it to grow now. */
    static boolean growing(ServerLevel level, SeaIsland i) {
        return watched(level, i, WATCHED);
    }

    /**
     * The second look, at the world itself, once every chunk is in: the island is turned down, or its sea floor read and
     * kept and the birth goes on.
     */
    private void look(ServerLevel level, SeaIsland i) {
        int foot = i.plan.reach(), x = i.plan.x(), z = i.plan.z();
        int cx0 = (x - foot) >> 4, cx1 = (x + foot) >> 4, cz0 = (z - foot) >> 4, cz1 = (z + foot) >> 4;
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) if (level.getChunkSource().getChunkNow(cx, cz) == null) return;
        }
        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                IslandSite.Why why = IslandSite.look(level, level.getChunkSource().getChunkNow(cx, cz), x, z, foot, i.plan.depth());
                if (why == IslandSite.Why.FINE) continue;
                GeysersMod.LOGGER.info("SEA_ISLAND {} turned down: {} in chunk {}, {}", i.id, why, cx, cz);
                ServerPlayer p = asked.containsKey(i.id) ? level.getServer().getPlayerList().getPlayer(asked.get(i.id)) : null;
                if (p != null) p.sendSystemMessage(IslandCommand.why(why, 0).withStyle(net.minecraft.ChatFormatting.RED));
                tell(level, i, true);
                remove(i);
                return;
            }
        }
        IslandBudget.Bed bed = IslandBudget.Bed.empty(i.plan);
        net.minecraft.core.BlockPos.MutableBlockPos m = new net.minecraft.core.BlockPos.MutableBlockPos();
        int sea = level.getSeaLevel();
        for (int a = 0; a < bed.size(); a++) {
            for (int b = 0; b < bed.size(); b++) {
                int bx = bed.x(a), bz = bed.z(b);
                LevelChunk chunk = level.getChunkSource().getChunkNow(bx >> 4, bz >> 4);
                int h = chunk == null ? SeaColumn.NONE : SeaColumn.height(level, chunk, m, bx, bz, sea);
                bed.set(a, b, h == SeaColumn.NONE ? -i.plan.depth() : Math.floorDiv(h, SeaColumn.WHOLE));
            }
        }
        i.bed = bed;
        setDirty();
    }

    /** Whether one of the level's islands is being born or erupts again: one at a time. */
    private boolean erupts() {
        for (SeaIsland i : islands) if (i.erupts()) return true;
        return false;
    }

    /** Tells everyone near enough to see it how an island stands; {@code over}: that it is not to be drawn. */
    private static void tell(ServerLevel level, SeaIsland i, boolean over) {
        if (i.again.active() && i.ahead == null) {
            i.again.tell(level, over);
            return;
        }
        SeaIslandPacket p = null;
        for (ServerPlayer q : level.players()) {
            if (Math.hypot(q.getX() - i.plan.x(), q.getZ() - i.plan.z()) > TOLD) continue;
            if (p == null) {
                p = new SeaIslandPacket(i.id, i.plan.seed(), i.plan.x(), i.plan.z(), i.plan.depth(), (float) i.plan.r(), level.getSeaLevel(),
                        over || i.stopped ? SeaIslandPacket.OVER : (byte) i.state.stage.ordinal(), (float) i.state.crest, (float) i.state.open,
                        i.ahead != null, i.state.stage == Stage.LAVA ? i.blast : 0, i.ventTop, (float) i.strength());
            }
            ModNetwork.sendTo(q, p);
        }
    }

    /** A line about an island for the command. The blocks told are those standing: a skin or a sheet set anew is work, not growth. */
    Component status(ServerLevel level, SeaIsland i) {
        double all = i.budget == null ? 0 : i.budget.all();
        return Component.translatable("command.fts_geology.island.status", i.plan.x(), i.plan.z(),
                stageName(i.state.stage),
                (int) Math.round(i.state.crest), Math.max(0, (long) i.state.due - i.lacking()), (long) all, String.format(java.util.Locale.ROOT, "%.1f", i.speed),
                String.format(java.util.Locale.ROOT, "%.2f", i.meanMs), String.format(java.util.Locale.ROOT, "%.1f", i.worstMs));
    }
}
