// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.volcano.VolcanoUnrest;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Yellowstone's own eruption, where the server config lets it come by itself (yellowstoneEruptions): once in a world,
 * a seeded number of days after the world first runs with its site, after days of unrest.
 *
 * <p>The unrest is what a volcano observatory would read before such an eruption: swarms of small earthquakes under
 * the caldera, more and larger as the day comes, filed on the seismographs, the ground's hot water stirred (through
 * {@link VolcanoUnrest}, which the springs, geysers and the probe already ask). Nothing of it is told in chat (round
 * 309): it is read on the instruments and in the geysers. On the day, the super-eruption itself ({@link CalderaPreview}) starts at the caldera's middle.</p>
 *
 * <p>Its state is kept with the world (when it erupts, whether it has), so a server restart neither loses it nor
 * starts it again. Nothing runs where the world has no Yellowstone.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class YellowstoneUnrest {

    /** How often the unrest is looked at, ticks. */
    private static final int EVERY = 20;
    /** Ticks in a game day. */
    private static final long DAY = 24_000L;

    private YellowstoneUnrest() {}

    /** The world's record: when it erupts (game time; 0 not yet set), whether the players were told, whether it has. */
    static final class State extends SavedData {
        long eruptAt, manualFrom, manualLength;
        int stages;
        boolean told, erupted;

        static State load(CompoundTag tag) {
            State s = new State();
            s.eruptAt = tag.getLong("EruptAt");
            s.manualFrom = tag.getLong("ManualFrom");
            s.manualLength = tag.getLong("ManualLength");
            s.stages = tag.getInt("Stages");
            s.told = tag.getBoolean("Told");
            s.erupted = tag.getBoolean("Erupted");
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putLong("EruptAt", eruptAt);
            tag.putLong("ManualFrom", manualFrom);
            tag.putLong("ManualLength", manualLength);
            tag.putInt("Stages", stages);
            tag.putBoolean("Told", told);
            tag.putBoolean("Erupted", erupted);
            return tag;
        }
    }

    private static State state(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(State::load, State::new, "fts_geology_yellowstone");
    }

    /** Ticks of unrest before the eruption. */
    private static long unrestTicks() {
        return Math.round(GeyserConfig.YELLOWSTONE_UNREST_DAYS.get() * DAY);
    }

    /** The unrest's window last given to the block geysers' clocks and sent to the players. */
    private static com.jeladastudios.ftsgeology.eruption.GeyserClock.Window sent;

    /**
     * The unrest's window for the block geysers' clocks (GeyserClock): from its start to the eruption, kept after the
     * eruption so the geysers keep the lead they gained; none where the world has no Yellowstone or it is not to erupt.
     * With it the caldera's middle and its basins' on the ground ({@link #points}, worked out once for the site), for
     * the plumes the clients draw over them before the eruption: the window is the same record as long as it holds,
     * so it is still sent only when it changes.
     */
    static com.jeladastudios.ftsgeology.eruption.GeyserClock.Window window(ServerLevel level) {
        ReliefYellowstone.Site site = ReliefYellowstone.site();
        if (site == null) return null;
        State s = state(level);
        if (!runs(s)) return null;
        if (s.eruptAt == 0) return null;
        long from = s.manualLength > 0 ? s.manualFrom : s.eruptAt - unrestTicks();
        return new com.jeladastudios.ftsgeology.eruption.GeyserClock.Window(from, s.eruptAt, site.x(), site.z(),
                (float) site.turn(), java.util.List.of(points(level, site)));
    }

    /**
     * Whether the world's Yellowstone is on its way to an eruption: by the setting (yellowstoneEruptions), or by an
     * unrest begun by command ({@link #hurry}, called off by {@link #calm}), which runs whatever the setting says. With the setting off the command
     * answered that the unrest had begun and nothing followed: no swarm, no signs, no eruption.
     */
    private static boolean runs(State s) {
        return GeyserConfig.YELLOWSTONE_ERUPTIONS.get() || s.manualLength > 0;
    }

    /** The window given to this side's geyser clocks, and to every player when it has changed. */
    private static void sync(ServerLevel level) {
        var w = window(level);
        com.jeladastudios.ftsgeology.eruption.GeyserClock.window(w);
        if (java.util.Objects.equals(w, sent)) return;
        sent = w;
        com.jeladastudios.ftsgeology.network.ModNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.ALL.noArg(),
                com.jeladastudios.ftsgeology.network.GeyserUnrestPacket.of(w));
    }

    /** A player joining is given the window at once (the geysers' clocks keep time with it). */
    @SubscribeEvent
    public static void onJoin(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        com.jeladastudios.ftsgeology.network.ModNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                com.jeladastudios.ftsgeology.network.GeyserUnrestPacket.of(com.jeladastudios.ftsgeology.eruption.GeyserClock.window()));
    }

    @SubscribeEvent
    public static void onStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        com.jeladastudios.ftsgeology.eruption.GeyserClock.window(null);
        sent = null;
    }

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)) return;
        if (!Level.OVERWORLD.equals(level.dimension())) return;
        // The signs under way (a hollow letting down, the vents' fountains) go on every tick.
        YellowstoneSigns.everyTick(level);
        if (level.getGameTime() % EVERY != 0) return;
        sync(level);
        ReliefYellowstone.Site site = ReliefYellowstone.site();
        if (site == null) return;
        State s = state(level);
        if (!runs(s) || s.erupted) {
            // An unrest called off or turned off in the config: its hollows and fountains stop with it.
            YellowstoneSigns.quiet();
            return;
        }
        long now = level.getGameTime();
        if (s.eruptAt == 0) {
            // The day it erupts, drawn once from the world's seed between the config's bounds.
            double lo = GeyserConfig.YELLOWSTONE_ERUPTION_DAYS_MIN.get(), hi = Math.max(lo, GeyserConfig.YELLOWSTONE_ERUPTION_DAYS_MAX.get());
            double days = lo + (hi - lo) * SeedHash.rand01(SeedHash.hash(level.getSeed(), site.x(), site.z(), 0x7E5EL));
            s.eruptAt = now + Math.max(unrestTicks() + DAY / 4, Math.round(days * DAY));
            s.setDirty();
            GeysersMod.LOGGER.info("Yellowstone will erupt in {} days (game time {})", Math.round(days * 10) / 10.0, s.eruptAt);
        }
        long from = s.manualLength > 0 ? s.manualFrom : s.eruptAt - unrestTicks();
        if (now < from) return;
        if (now >= s.eruptAt) {
            // A volcano's own Plinian eruption running: Yellowstone waits for it to end rather than cut it off.
            if (CalderaPreview.naturalLive(level)) return;
            erupt(level, site, s);
            return;
        }
        double progress = YellowstoneGeyserRules.progress(now, from, s.eruptAt);
        // The swarm under one part of the caldera at a time: its middle and its basins in turn, each held for the
        // instruments a while after.
        int part = (int) Math.floorMod(now / (EVERY * 30), 5L);
        BlockPos[] points = points(level, site);
        VolcanoUnrest.tick(level, points[part], 20, progress, true);
        // The other four held restless all the while, so the hot water of every basin stirs, not the swarm's alone.
        for (int k = 0; k < points.length; k++) {
            if (k != part) VolcanoUnrest.hold(level, points[k], 20, progress, false);
        }
        YellowstoneSigns.tick(level, site, progress);
    }

    /** Local progress for loaded geysers, negative when no unrest reaches this place. */
    public static double progressAt(ServerLevel level, BlockPos pos) {
        if (!Level.OVERWORLD.equals(level.dimension())) return -1;
        if (ReliefYellowstone.site() == null || ReliefYellowstone.swellAt(pos.getX(), pos.getZ()) <= 0) return -1;
        State s = state(level);
        if (!runs(s)) return -1;
        long from = s.manualLength > 0 ? s.manualFrom : s.eruptAt - unrestTicks();
        long now = level.getGameTime();
        if (s.erupted || s.eruptAt == 0 || now < from || now >= s.eruptAt) return -1;
        return YellowstoneGeyserRules.progress(now, from, s.eruptAt);
    }

    public static double near(ServerLevel level, BlockPos pos) {
        double progress = progressAt(level, pos);
        return progress < 0 ? 0 : (0.35 + 0.65 * progress) * ReliefYellowstone.swellAt(pos.getX(), pos.getZ());
    }

    public static boolean oldFaithful(BlockPos pos) {
        int[] at = ReliefYellowstone.spot(ReliefYellowstone.OLD_FAITHFUL);
        return at != null && pos.getX() == at[0] && pos.getZ() == at[1];
    }

    /** The caldera's middle and its four basins' middles on the ground, worked out once for a site. */
    private static BlockPos[] points(ServerLevel level, ReliefYellowstone.Site site) {
        BlockPos[] p = POINTS;
        if (p != null && pointsFor == site) return p;
        p = new BlockPos[5];
        for (int k = 0; k < 5; k++) {
            int[] at = k == 0 ? new int[]{site.x(), site.z()} : basin(site, k - 1);
            int y = level.getChunkSource().getGenerator().getBaseHeight(at[0], at[1],
                    net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
            p[k] = new BlockPos(at[0], y, at[1]);
        }
        POINTS = p;
        pointsFor = site;
        return p;
    }

    private static volatile BlockPos[] POINTS;
    private static volatile ReliefYellowstone.Site pointsFor;

    /** A basin's middle, {x, z}: Upper, Midway, Lower, Norris. */
    private static int[] basin(ReliefYellowstone.Site site, int which) {
        int[] spot = ReliefYellowstone.basinMiddle(which);
        return spot != null ? spot : new int[]{site.x(), site.z()};
    }

    private static void erupt(ServerLevel level, ReliefYellowstone.Site site, State s) {
        s.erupted = true;
        s.setDirty();
        YellowstoneSigns.reset();
        float[] ring = CalderaPreview.yellowstoneRing(site);
        BlockPos origin = CalderaPreview.begin(level, new BlockPos(site.x(), 0, site.z()), 0, ring[0], ring[1]);
        // The years of cold its haze brings (the ash veil is every caldera scene's; the winter Yellowstone's alone).
        VolcanicWinter.begin(level, origin, level.getGameTime() + EruptionProfile.CALDERA.ignition(), 1f);
        tell(level, Component.translatable("message.fts_geology.yellowstone.erupting"));
        GeysersMod.LOGGER.info("Yellowstone erupts at {}", origin);
        com.jeladastudios.ftsgeology.util.ServerReport.event("yellowstone_erupts", "at", origin);
    }

    private static void tell(ServerLevel level, Component message) {
        for (ServerPlayer p : level.players()) p.sendSystemMessage(message);
    }

    /**
     * Why this world has no Yellowstone, for every command that finds none (plan 328): a world of another type than the
     * mod's relief one, where it is never made; a relief world made before it was (0.12); or one where no place was
     * found for it. The world setting yellowstoneEruptions does not make one, so a player asking needs to know which.
     */
    public static Component none() {
        if (!com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) {
            return Component.translatable("command.fts_geology.yellowstone.none.relief",
                    Component.translatable("generator.fts_geology.geology_relief"));
        }
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.YELLOWSTONE)) {
            return Component.translatable("command.fts_geology.yellowstone.none.old");
        }
        return Component.translatable("command.fts_geology.yellowstone.none");
    }

    /** {@code /geology yellowstone status}: where things stand. */
    public static Component status(ServerLevel level) {
        if (ReliefYellowstone.site() == null) return none();
        State s = state(level);
        if (!runs(s)) return Component.translatable("command.fts_geology.yellowstone.off");
        if (s.erupted) return Component.translatable("command.fts_geology.yellowstone.done");
        if (s.eruptAt == 0) return Component.translatable("command.fts_geology.yellowstone.unset");
        long now = level.getGameTime();
        long from = s.manualLength > 0 ? s.manualFrom : s.eruptAt - unrestTicks();
        if (now < from) {
            return Component.translatable("command.fts_geology.yellowstone.next",
                    String.format(java.util.Locale.ROOT, "%.1f", (from - now) / (double) DAY),
                    String.format(java.util.Locale.ROOT, "%.1f", (s.eruptAt - now) / (double) DAY));
        }
        // The geysers' clocks as they run now in the caldera's middle, by the window they were last given (GeyserClock).
        ReliefYellowstone.Site site = ReliefYellowstone.site();
        var window = com.jeladastudios.ftsgeology.eruption.GeyserClock.window();
        long middle = new net.minecraft.core.BlockPos(site.x(), 64, site.z()).asLong();
        return Component.translatable("command.fts_geology.yellowstone.progress",
                (int) Math.round(100 * YellowstoneGeyserRules.progress(now, from, s.eruptAt)), Math.max(1, (s.eruptAt - now + 1_199) / 1_200),
                String.format(java.util.Locale.ROOT, "%.2f", com.jeladastudios.ftsgeology.eruption.GeyserClock.rate(middle, now, window)),
                String.format(java.util.Locale.ROOT, "%.1f",
                        (com.jeladastudios.ftsgeology.eruption.GeyserClock.clock(middle, now, window) - now) / 1_200.0));
    }

    /**
     * {@code /geology yellowstone unrest <minutes>}: the unrest begins now and the eruption comes in that many minutes,
     * to watch the whole thing without waiting for its day. Sets the world's eruption anew, even after one.
     */
    public static Component hurry(ServerLevel level, int minutes) {
        if (ReliefYellowstone.site() == null) return none();
        State s = state(level);
        s.erupted = false;
        s.told = false;
        s.manualFrom = level.getGameTime();
        s.manualLength = minutes * 1_200L;
        s.eruptAt = s.manualFrom + s.manualLength;
        s.stages = 0;
        YellowstoneSigns.reset();
        s.setDirty();
        return Component.translatable("command.fts_geology.yellowstone.hurried", minutes);
    }

    /**
     * {@code /geology yellowstone unrest stop}: calls off an unrest begun by command, before its eruption. The world's
     * eruption goes back to a day of its own, drawn anew from now where yellowstoneEruptions is on; where it is off
     * nothing is left running.
     */
    public static Component calm(ServerLevel level) {
        if (ReliefYellowstone.site() == null) return none();
        State s = state(level);
        if (s.manualLength <= 0 || s.erupted) return Component.translatable("command.fts_geology.yellowstone.calm_none");
        s.manualLength = 0;
        s.manualFrom = 0;
        s.eruptAt = 0;
        s.told = false;
        s.stages = 0;
        YellowstoneSigns.reset();
        s.setDirty();
        return Component.translatable("command.fts_geology.yellowstone.calmed");
    }
}
