// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.weather.Atmosphere;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

/** One temporary, operator-started visual preview per dimension, with no world edits or tick task. */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class CalderaPreview {
    private static final Map<ServerLevel, CalderaPreviewPacket> ACTIVE = new HashMap<>();

    private CalderaPreview() {}

    public static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("caldera_preview").executes(ctx -> start(ctx.getSource(), 0))
                .then(Commands.literal("stop").executes(ctx -> stop(ctx.getSource())))
                // From a later moment of the eruption, seconds in: to look at one stage without waiting for it.
                .then(Commands.literal("at").then(Commands.argument("seconds",
                                com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, CalderaTimeline.DURATION / 20))
                        .executes(ctx -> start(ctx.getSource(),
                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "seconds")))));
    }

    /**
     * {@code /geology yellowstone}: where this world's Yellowstone is, and its eruption ({@code erupt}, the preview's,
     * at the caldera's middle).
     */
    public static LiteralArgumentBuilder<CommandSourceStack> yellowstone() {
        return Commands.literal("yellowstone")
                .executes(ctx -> where(ctx.getSource()))
                .then(Commands.literal("erupt").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op).executes(ctx -> {
                    var site = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.site();
                    if (site == null) {
                        ctx.getSource().sendFailure(YellowstoneUnrest.none());
                        return 0;
                    }
                    // Yellowstone is the overworld's, wherever the command is given.
                    ServerLevel overworld = ctx.getSource().getServer().overworld();
                    if (locked(ctx.getSource(), overworld, true)) return 0;
                    BlockPos origin = begin(overworld, new BlockPos(site.x(), 0, site.z()), 0,
                            yellowstoneRing(site)[0], yellowstoneRing(site)[1]);
                    VolcanicWinter.begin(overworld, origin, overworld.getGameTime() + EruptionProfile.CALDERA.ignition(), 1f);
                    ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.caldera_preview.start",
                            origin.getX(), origin.getY(), origin.getZ()), false);
                    return 1;
                }))
                // Where the player stands in the eruption's current: burnt, razed, or out of its way, and how far done.
                .then(Commands.literal("here").executes(ctx -> {
                    ServerLevel level = ctx.getSource().getServer().overworld();
                    var at = ctx.getSource().getPosition();
                    ctx.getSource().sendSuccess(() -> CalderaFallout.here(level, ACTIVE.get(level), at.x, at.z), false);
                    return 1;
                }))
                .then(Commands.literal("status").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> YellowstoneUnrest.status(ctx.getSource().getServer().overworld()), false);
                    return 1;
                }))
                // Pillars an older jar left standing on the sunken floor let down (CalderaAftermath.fixPillars).
                .then(CalderaAftermath.fixPillarsCommand())
                // The unrest from now, and the eruption that many minutes on: to watch it all without waiting days.
                .then(Commands.literal("unrest").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                        // Calls a commanded unrest off before its eruption.
                        .then(Commands.literal("stop").executes(ctx -> {
                            Component said = YellowstoneUnrest.calm(ctx.getSource().getServer().overworld());
                            ctx.getSource().sendSuccess(() -> said, false);
                            return 1;
                        }))
                        .then(Commands.argument("minutes", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 24 * 60))
                                .executes(ctx -> {
                                    Component said = YellowstoneUnrest.hurry(ctx.getSource().getServer().overworld(),
                                            com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "minutes"));
                                    ctx.getSource().sendSuccess(() -> said, false);
                                    return 1;
                                })));
    }

    /**
     * {@code /geology plinian [seconds]}: the great eruption of the nearest large stratovolcano on land (its summit
     * blown open, a column, an umbrella, its bombs, a current down its flanks: EruptionProfile.PLINIAN), searched for
     * off the server thread as {@code /geology find volcano} does, its summit blown off for good (SummitBlast);
     * {@code here [seconds]} at the ground where the command is given, for a shot anywhere, the land there left whole.
     * Refused while an eruption runs in the level. {@code aftermath}: the eruption of the nearest blown summit kept
     * with the world again, for one that ran with a jar that did not keep it (CalderaAftermath.repairPlinian).
     */
    public static LiteralArgumentBuilder<CommandSourceStack> plinian() {
        return Commands.literal("plinian").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                .executes(ctx -> plinianNearest(ctx.getSource(), 0))
                // A Plinian eruption run with a jar that did not keep it: kept again, its land finished after all.
                .then(Commands.literal("aftermath").executes(ctx -> CalderaAftermath.repairPlinian(ctx.getSource())))
                .then(Commands.argument("seconds", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0,
                                EruptionProfile.PLINIAN.duration() / 20 - 1))
                        .executes(ctx -> plinianNearest(ctx.getSource(),
                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "seconds"))))
                .then(Commands.literal("here")
                        .executes(ctx -> plinianAt(ctx.getSource(), BlockPos.containing(ctx.getSource().getPosition()),
                                Integer.MIN_VALUE, 0, false, null) != null ? 1 : 0)
                        .then(Commands.argument("seconds", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0,
                                        EruptionProfile.PLINIAN.duration() / 20 - 1))
                                .executes(ctx -> plinianAt(ctx.getSource(), BlockPos.containing(ctx.getSource().getPosition()),
                                        Integer.MIN_VALUE,
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "seconds"), false, null) != null
                                        ? 1 : 0)));
    }

    private static int plinianNearest(CommandSourceStack source, int seconds) {
        ServerLevel level = source.getLevel();
        if (busy(source, level) || locked(source, level, true)) return 0;
        BlockPos from = BlockPos.containing(source.getPosition());
        source.sendSuccess(() -> Component.translatable("command.fts_geology.plinian.searching")
                .withStyle(net.minecraft.ChatFormatting.GRAY), false);
        java.util.concurrent.CompletableFuture
                .supplyAsync(() -> com.jeladastudios.ftsgeology.volcano.VolcanoField.nearest(level, from.getX(), from.getZ(), 8,
                        com.jeladastudios.ftsgeology.volcano.VolcanoType.STRATOVOLCANO,
                        com.jeladastudios.ftsgeology.volcano.VolcanoSetting.LAND),
                        com.jeladastudios.ftsgeology.command.FindCommands.fieldThread())
                .thenAcceptAsync(found -> {
                    var site = found == null ? null : found.site();
                    if (site == null) {
                        source.sendFailure(Component.translatable("command.fts_geology.plinian.none"));
                        return;
                    }
                    BlockPos at = new BlockPos(site.x(), 0, site.z());
                    // The summit as it stands where it is loaded; as it will stand where it is not built yet.
                    int ventY = com.jeladastudios.ftsgeology.util.Loaded.at(level, at)
                            ? level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                                    site.x(), site.z())
                            : com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.ventHeight(level, site);
                    // The summit blown off in the main blast, for good; not on a cone that has lost a flank (SECTOR_COLLAPSE).
                    plinianAt(source, at, ventY, seconds,
                            !com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.breached(level, site), site);
                }, level.getServer());
        return 1;
    }

    /** Begins it at a place; the vent's place, or null if an eruption already runs. */
    private static BlockPos plinianAt(CommandSourceStack source, BlockPos at, int ventY, int seconds, boolean blast,
                                      com.jeladastudios.ftsgeology.volcano.VolcanoField.Site site) {
        ServerLevel level = source.getLevel();
        if (busy(source, level) || locked(source, level, true)) return null;
        BlockPos origin = beginPlinian(level, at, ventY, seconds, blast, site);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.plinian.start",
                origin.getX(), origin.getY(), origin.getZ()), false);
        GeysersMod.LOGGER.info("Plinian eruption at {}, {} s in", origin, seconds);
        return origin;
    }

    /**
     * A large stratovolcano's own Plinian eruption (VolcanoCoreBlockEntity, stratoPlinianChance), at its summit: the
     * scene and the summit blown off. None if an eruption already runs in the level: the volcano then has its usual one.
     *
     * @return whether it began
     */
    public static boolean plinianNatural(ServerLevel level, BlockPos summit) {
        return plinianNatural(level, summit, true);
    }

    /**
     * {@link #plinianNatural}, its summit blown off only with {@code blast}: a cone that has lost a flank
     * (SECTOR_COLLAPSE) erupts out of its open amphitheatre and is cut no second time.
     */
    public static boolean plinianNatural(ServerLevel level, BlockPos summit, boolean blast) {
        if (sceneLive(level)) return false;
        BlockPos origin = beginPlinian(level, summit, summit.getY(), 0, blast, null, false);
        // A volcano's own: only the server console stops it, and nothing cuts it off (naturalLive).
        LiveEruption.markNatural(level, ACTIVE.get(level));
        com.jeladastudios.ftsgeology.util.ServerReport.event("plinian_natural_begun", "at", origin, "blast", blast);
        // Its own lesser winter (its scene called off calls the winter off with it, as Yellowstone's).
        VolcanicWinter.beginPlinian(level, origin, level.getGameTime() + EruptionProfile.PLINIAN.ignition());
        GeysersMod.LOGGER.info("Plinian eruption of the volcano at {}", origin);
        return true;
    }

    /**
     * A Plinian eruption begun at {@code at} ({@code ventY} its vent, or Integer.MIN_VALUE for the ground there),
     * {@code seconds} in; with {@code blast}, its summit blown off in the main blast (SummitBlast), the vent going down
     * to the new crater's floor with it, worked out before the scene begins so the clients know where its column's foot
     * will stand. The same seed as the scene's and the blast's.
     */
    static BlockPos beginPlinian(ServerLevel level, BlockPos at, int ventY, int seconds, boolean blast,
                                 com.jeladastudios.ftsgeology.volcano.VolcanoField.Site known) {
        return beginPlinian(level, at, ventY, seconds, blast, known, true);
    }

    /** The same, {@code commanded} false for a volcano's own (its blown summit counted in the gap, SummitBlast). */
    static BlockPos beginPlinian(ServerLevel level, BlockPos at, int ventY, int seconds, boolean blast,
                                 com.jeladastudios.ftsgeology.volcano.VolcanoField.Site known, boolean commanded) {
        int vent = ventHeight(level, at, ventY);
        long seed = SeedHash.hash(level.getSeed(), at.getX(), at.getZ(), 0xCA1DE7AL);
        int top = 0, drop = 0;
        boolean blows = blast && !SummitBlast.blown(level, at.getX(), at.getZ());
        if (blows) {
            top = SummitBlast.topAround(level, at.getX(), at.getZ(), vent);
            // The vent on the new floor, the floor's own block under it.
            drop = Math.max(0, vent - (SummitBlast.bowlFloor(top, seed, at.getX(), at.getZ()) + 1));
        }
        plinianGround(level, seed, at.getX(), at.getZ(), vent, blows ? top : Integer.MIN_VALUE, known);
        BlockPos origin = begin(level, at, seconds, 1f, Float.NaN, EruptionProfile.Kind.PLINIAN, ventY, drop);
        if (blows) {
            SummitBlast.plan(level, at.getX(), at.getZ(), top, seed,
                    level.getGameTime() - seconds * 20L + EruptionProfile.PLINIAN.ignition(), commanded);
        }
        return origin;
    }

    /**
     * The ground a Plinian eruption's current is drawn on (CalderaGround), set before its ground is worked out: the land
     * round the vent as it is, where it is loaded (cone, crater and valleys; 1.5 km square at 16 blocks), cut down to
     * the summit's blast already if it is to blow ({@code blastTop} its old top, else Integer.MIN_VALUE); past that the
     * cone it stands on over the land's coarse heights, which know no cone.
     */
    static void plinianGround(ServerLevel level, long seed, int x, int z, int vent, int blastTop,
                              com.jeladastudios.ftsgeology.volcano.VolcanoField.Site known) {
        CalderaGround.Patch patch = CalderaGround.Patch.read(level, x, z, 16, 96);
        int depth = SummitBlast.depthOf(seed);
        if (blastTop != Integer.MIN_VALUE) {
            patch.lowerTo((px, pz) -> {
                int g = BlastCrater.cut(blastTop, depth, seed, px, pz, px - x, pz - z);
                return g == Integer.MAX_VALUE ? Integer.MAX_VALUE : g + 1;
            });
        }
        CalderaGround.patch(seed, patch);
        var site = known != null ? known : com.jeladastudios.ftsgeology.volcano.VolcanoField.siteAt(level, x, z);
        if (site != null && Math.hypot(site.x() - x, site.z() - z) < 64) {
            int coneTop = blastTop != Integer.MIN_VALUE ? blastTop - depth : Math.max(site.summitY(), vent);
            CalderaGround.cone(seed, new CalderaGround.Cone(site.x(), site.z(), coneTop, site.baseY(),
                    (int) SummitBlast.CRATER, Math.max(64, site.edificeReach())));
        }
    }

    /** Whether an eruption's scene is running in a level now. */
    static boolean running(ServerLevel level) {
        CalderaPreviewPacket running = ACTIVE.get(level);
        return running != null && level.getGameTime() - running.startTick() < running.profile().duration();
    }

    /**
     * Whether an eruption's scene is running in a level, or is kept to be taken up again there (a server just started,
     * its scene not resumed yet): no second one begins beside it.
     */
    public static boolean sceneLive(ServerLevel level) {
        // One held still, its time run out but not yet handed over (the level's tick does that at its end), counts.
        return ACTIVE.containsKey(level) || LiveEruption.live(level) != null
                || (ACTIVE.get(level) == null && !CHECKED.contains(level) && CalderaAftermath.pending(level));
    }

    /** When a volcano's own Plinian eruption last waited, rumbling, for another scene to end (game tick), by level. */
    private static final Map<ServerLevel, Long> WAITING = new HashMap<>();

    /**
     * A volcano's own Plinian eruption is due and waiting for the scene running in {@code level} to end (told each
     * second it waits): until it has begun, no player starts another scene there, so none keeps it from going off.
     */
    public static void naturalWaiting(ServerLevel level) {
        WAITING.put(level, level.getGameTime());
    }

    /** Whether a volcano's own Plinian eruption runs in the level, or waits to begin there (told in the last 3 s). */
    static boolean naturalClaims(ServerLevel level) {
        if (naturalLive(level)) return true;
        Long at = WAITING.get(level);
        return at != null && level.getGameTime() - at <= 60;
    }

    /**
     * Whether a volcano's own Plinian eruption runs in the level (VolcanoCoreBlockEntity, stratoPlinianChance): no
     * player stops it or cuts it off with another eruption; only the server console may.
     */
    public static boolean naturalLive(ServerLevel level) {
        return LiveEruption.natural(level);
    }

    /**
     * Whether a command would stop or cut off a volcano's own Plinian eruption running in {@code level} and may not:
     * told so, unless it comes from the server console.
     */
    private static boolean locked(CommandSourceStack source, ServerLevel level) {
        return locked(source, level, false);
    }

    /**
     * The same; {@code starting} for a command that would begin a scene, refused too while a volcano's own Plinian
     * eruption waits to begin (a scene being stopped is let go: that is the way it waits for).
     */
    private static boolean locked(CommandSourceStack source, ServerLevel level, boolean starting) {
        if (!(starting ? naturalClaims(level) : naturalLive(level))
                || com.jeladastudios.ftsgeology.command.CommandAccess.console(source)) return false;
        com.jeladastudios.ftsgeology.util.ServerReport.event("plinian_stop_refused", "by", source.getTextName());
        source.sendFailure(Component.translatable("command.fts_geology.plinian.locked"));
        return true;
    }

    /** Whether an eruption is running in the level now: the command waits for it rather than cut it off. */
    private static boolean busy(CommandSourceStack source, ServerLevel level) {
        if (sceneLive(level)) {
            source.sendFailure(Component.translatable("command.fts_geology.plinian.busy"));
            return true;
        }
        return false;
    }

    /**
     * Yellowstone's own ring for its eruption, {scale, turn}: the new caldera founders inside the old one, a little
     * smaller than its wall (the preview's ring times this scale), turned as the caldera lies.
     */
    public static float[] yellowstoneRing(com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.Site site) {
        return new float[]{(float) (0.9 * com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.HALF_LONG / CalderaScene.RING),
                (float) site.turn()};
    }

    private static int where(CommandSourceStack source) {
        var site = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.site();
        if (site == null) {
            source.sendFailure(YellowstoneUnrest.none());
            return 0;
        }
        int d = (int) Math.round(Math.hypot(site.x() - source.getPosition().x, site.z() - source.getPosition().z));
        source.sendSuccess(() -> Component.translatable("command.fts_geology.yellowstone.where", site.x(), site.z(), d), false);
        return 1;
    }

    private static int start(CommandSourceStack source, int seconds) {
        return start(source, BlockPos.containing(source.getPosition()), seconds);
    }

    private static int start(CommandSourceStack source, BlockPos at, int seconds) {
        if (locked(source, source.getLevel(), true)) return 0;
        BlockPos origin = begin(source.getLevel(), at, seconds);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.caldera_preview.start",
                origin.getX(), origin.getY(), origin.getZ()), false);
        return 1;
    }

    /**
     * Starts the eruption at a place, {@code seconds} into it, for every player in the level; its origin on the ground
     * there. For the commands and for Yellowstone's own eruption ({@link YellowstoneUnrest}).
     */
    public static BlockPos begin(ServerLevel level, BlockPos at, int seconds) {
        return begin(level, at, seconds, 1f, Float.NaN);
    }

    /** The same with its ring scaled and turned (Yellowstone's own caldera: {@link #yellowstoneRing}). */
    public static BlockPos begin(ServerLevel level, BlockPos at, int seconds, float ringScale, float ringTurn) {
        return begin(level, at, seconds, ringScale, ringTurn, EruptionProfile.Kind.CALDERA, Integer.MIN_VALUE);
    }

    /**
     * Any eruption: its kind (EruptionProfile), and the height its vent stands at ({@code ventY}: a stratovolcano's
     * summit, which may not be built yet where it is not loaded), or Integer.MIN_VALUE for the ground there.
     */
    public static BlockPos begin(ServerLevel level, BlockPos at, int seconds, float ringScale, float ringTurn,
                                 EruptionProfile.Kind kind, int ventY) {
        return begin(level, at, seconds, ringScale, ringTurn, kind, ventY, 0);
    }

    /** The vent's height for an eruption at {@code at}: {@code ventY} if given, else the ground there; never under the sea. */
    static int ventHeight(ServerLevel level, BlockPos at, int ventY) {
        // On the ground under where it was asked for, loaded or not: a vent in the air leaves the cloud hanging there.
        int ground = ventY != Integer.MIN_VALUE ? ventY : com.jeladastudios.ftsgeology.util.Loaded.at(level, at)
                ? level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ())
                : level.getChunkSource().getGenerator().getBaseHeight(at.getX(), at.getZ(),
                        net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level, level.getChunkSource().randomState());
        return Math.max(level.getSeaLevel(), ground);
    }

    /** The same, its vent going {@code ventDrop} blocks down in the main blast (its summit blown from round it). */
    public static BlockPos begin(ServerLevel level, BlockPos at, int seconds, float ringScale, float ringTurn,
                                 EruptionProfile.Kind kind, int ventY, int ventDrop) {
        BlockPos origin = new BlockPos(at.getX(), ventHeight(level, at, ventY), at.getZ());
        long now = level.getGameTime() - seconds * 20L;
        double[] wind = Atmosphere.wind(level, origin.getX(), origin.getZ());
        long seed = SeedHash.hash(level.getSeed(), origin.getX(), origin.getZ(), 0xCA1DE7AL);
        CalderaPreviewPacket packet = new CalderaPreviewPacket(level.dimension().location(), origin, now, seed,
                (float) wind[0], (float) wind[1], true, ringScale, ringTurn,
                (kind == EruptionProfile.Kind.PLINIAN ? com.jeladastudios.ftsgeology.config.GeyserConfig.PLINIAN_BOMB_AMOUNT
                        : com.jeladastudios.ftsgeology.config.GeyserConfig.CALDERA_BOMB_AMOUNT).get().floatValue(),
                BombMarks.of(level), kind, Math.max(0, ventDrop));
        EruptionProfile profile = packet.profile();
        CalderaPreviewPacket old = ACTIVE.put(level, packet);
        com.jeladastudios.ftsgeology.util.ServerReport.event("scene_begun", "kind", kind, "at", origin, "secondsIn", seconds,
                "dimension", level.dimension().location(), "cutOff", old != null && level.getGameTime() - old.startTick() < old.profile().duration());
        if (old != null) {
            // One cut off by this one is let go as a stopped one is: no aftermath, nothing to take up again.
            if (level.getGameTime() - old.startTick() < old.profile().duration()) {
                VolcanicWinter.cancel(level, old.startTick() + old.profile().ignition());
                CalderaAftermath.forget(level, old);
                // A Plinian one cut off before its main blast keeps its summit.
                if (old.kind() == EruptionProfile.Kind.PLINIAN) SummitBlast.cancel(level, old.origin().getX(), old.origin().getZ());
                tell(level, Component.translatable("message.fts_geology.caldera.cut"));
            }
            CalderaVillages.forget(level, old);
            let(old);
        }
        // What changes where, so a village seen from far off under the cloud is not taken for one it missed.
        if (com.jeladastudios.ftsgeology.config.GeyserConfig.CALDERA_PREVIEW_IMPACTS.get()) {
            int blocks = Math.min(32, level.getServer().getPlayerList().getViewDistance()) * 16;
            tell(level, Component.translatable("message.fts_geology.caldera.reach", blocks));
        }
        broadcast(level, packet);
        // The lie of the land round it, for the clients to hide its bombs behind hills (sent once worked out).
        CalderaGround.begin(level, seed, origin);
        CurrentNews.forget(level);
        // The fine ash it puts high into the air, which stays in the sky for weeks after the scene (AshVeil).
        AshVeil.begin(level, origin, now + profile.ignition(), profile.veil(), profile.duration() - profile.ignition());
        // Kept with the world, so the land nobody had loaded while it went on is given its share when it is loaded
        // (a caldera's, and a Plinian one's with plinianAftermath).
        boolean kept = profile.aftermath() && CalderaAftermath.begin(level, packet);
        // A caldera's kept so is taken up again after a restart from that record. Any other (a Plinian one's, kept or
        // not, and a caldera's with its impacts off) is kept while it runs by LiveEruption, which knows its kind, its
        // vent drop and its bombs, to be taken up again as what it is.
        if (kept && profile.resumesFromAftermath()) LiveEruption.end(level, null);
        else LiveEruption.begin(level, packet);
        return origin;
    }

    private static void tell(ServerLevel level, Component message) {
        for (net.minecraft.server.level.ServerPlayer p : level.players()) p.sendSystemMessage(message);
    }

    private static int stop(CommandSourceStack source) {
        ServerLevel level = source.getLevel();
        // Yellowstone's runs in the overworld: stopped from wherever the command is given, if none runs here.
        if (!ACTIVE.containsKey(level) && ACTIVE.containsKey(source.getServer().overworld())) level = source.getServer().overworld();
        // A volcano's own Plinian eruption: the server console's to stop, nobody's in the game.
        if (locked(source, level)) return 0;
        CalderaPreviewPacket was = ACTIVE.remove(level);
        LiveEruption.end(level, null);
        com.jeladastudios.ftsgeology.util.ServerReport.event("scene_stopped", "by", source.getTextName(), "kind", was == null ? "none" : was.kind());
        if (was != null) {
            // Only one still going: an eruption that has run its course keeps its aftermath.
            if (level.getGameTime() - was.startTick() < was.profile().duration()) {
                CalderaAftermath.forget(level, was);
                // And the winter it would have brought, if it was Yellowstone's.
                VolcanicWinter.cancel(level, was.startTick() + was.profile().ignition());
                // And a Plinian one's summit, if its main blast has not come yet.
                if (was.kind() == EruptionProfile.Kind.PLINIAN) SummitBlast.cancel(level, was.origin().getX(), was.origin().getZ());
            }
            CalderaVillages.forget(level, was);
            let(was);
        }
        CalderaGround.forget(level);
        CurrentNews.forget(level);
        broadcast(level, new CalderaPreviewPacket(level.dimension().location(), BlockPos.ZERO, 0, 0, 0, 0, false));
        AshVeil.clear(level);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.caldera_preview.stop"), false);
        return 1;
    }

    /** What was held in memory for a scene, let go. */
    /** A world closed (single player: the next one opened in the same game): nothing of its eruptions is kept. */
    @SubscribeEvent
    public static void onServerStopped(net.minecraftforge.event.server.ServerStoppedEvent event) {
        ACTIVE.clear();
        CHECKED.clear();
        WAITING.clear();
        STRUCK.clear();
        TAKEN_UP.clear();
        BOMBS.clear();
        PressureWave.forgetAll();
        CalderaFallout.forgetAll();
        CalderaCollapse.forgetAll();
        CalderaBoil.forgetAll();
        CalderaVillages.forgetAll();
        CalderaGround.forgetGiven();
        CurrentNews.forgetAll();
        com.jeladastudios.ftsgeology.volcano.SummitGround.forgetAll();
        com.jeladastudios.ftsgeology.volcano.VolcanoEruption.forgetBombs();
    }

    private static void let(CalderaPreviewPacket scene) {
        STRUCK.remove(scene);
        TAKEN_UP.remove(scene);
        BOMBS.remove(scene);
        PressureWave.forget(scene);
        CalderaFallout.forget(scene);
        CalderaCollapse.forget(scene);
        CalderaBoil.forget(scene);
    }

    /** Levels looked at for an eruption to take up again since they were loaded. */
    private static final java.util.Set<ServerLevel> CHECKED = new java.util.HashSet<>();

    private static void broadcast(ServerLevel level, CalderaPreviewPacket packet) {
        // Send even outside sight: a player can approach the preview without crossing a loaded event chunk.
        for (ServerPlayer player : level.players()) send(player, packet);
    }

    private static void send(ServerPlayer player, CalderaPreviewPacket packet) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }

    private static void sync(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        CalderaPreviewPacket packet = ACTIVE.get(level);
        if (packet == null || level.getGameTime() - packet.startTick() >= packet.profile().duration()) {
            ACTIVE.remove(level);
            packet = new CalderaPreviewPacket(level.dimension().location(), BlockPos.ZERO, 0, 0, 0, 0, false);
            CalderaGround.forget(level);
            CurrentNews.forget(level);
        }
        send(player, packet);
        if (packet.active()) {
            CalderaGround.sync(player);
            CurrentNews.sync(player);
        }
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) sync(player);
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            forgetTold(player);
            sync(player);
        }
    }

    /** Respawned: the client may have a new level, and lets go what the server counted as told to it. */
    @SubscribeEvent
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) forgetTold(player);
    }

    /** The small eruptions' summit squares and bombs no longer counted as told to this player (they keep their id). */
    private static void forgetTold(ServerPlayer player) {
        com.jeladastudios.ftsgeology.volcano.SummitGround.forgetPlayer(player);
        com.jeladastudios.ftsgeology.volcano.VolcanoEruption.forgetPlayer(player);
    }

    /** Bombs that have struck, per scene. */
    private static final Map<CalderaPreviewPacket, java.util.BitSet> STRUCK = new HashMap<>();
    /**
     * Eruptions taken up again after a restart, with how far in they were then, seconds. Which bombs had come down is
     * kept in memory only: the ones that came down in the two seconds before the stop, and the ones in the air that had
     * met high ground early, struck a second time, each with its bang and its scar, at once or when the land under
     * them was next loaded.
     */
    private static final Map<CalderaPreviewPacket, Double> TAKEN_UP = new HashMap<>();

    /**
     * The bombs striking the ground (calderaPreviewImpacts): where a bomb's arc meets the ground in a loaded chunk, the
     * blow (what was built round it comes down), a bang that hurts and throws what stands near but breaks no block, and
     * the bomb's scar (BombScar, calderaBombScars): a crater three to ten blocks across its radius, the ground round it
     * scorched, the bomb itself half sunk in the middle. The same arcs the clients draw (CalderaScene), so the crater
     * opens where the trail ends. Unloaded ground is left alone.
     */
    @SubscribeEvent
    public static void onLevelTick(net.minecraftforge.event.TickEvent.LevelTickEvent event) {
        if (event.phase != net.minecraftforge.event.TickEvent.Phase.END || !(event.level instanceof ServerLevel)) return;
        long t0 = System.nanoTime();
        try {
            tick(event);
        } finally {
            com.jeladastudios.ftsgeology.util.ServerReport.add(com.jeladastudios.ftsgeology.util.ServerReport.Part.SCENES, t0);
        }
    }

    private static void tick(net.minecraftforge.event.TickEvent.LevelTickEvent event) {
        if (!(event.level instanceof ServerLevel level)) return;
        CalderaPreviewPacket scene = ACTIVE.get(level);
        if (scene == null && CHECKED.add(level)) {
            // An eruption the server stopped in the middle of (kept with the world): taken up again where it is.
            scene = CalderaAftermath.resume(level);
            if (scene == null) {
                scene = LiveEruption.resume(level);
                // A Plinian one's ground again (it lives in memory only); its summit already blown or being cut.
                if (scene != null && scene.kind() == EruptionProfile.Kind.PLINIAN) {
                    plinianGround(level, scene.seed(), scene.origin().getX(), scene.origin().getZ(), scene.origin().getY(),
                            Integer.MIN_VALUE, null);
                }
            }
            if (scene != null) {
                ACTIVE.put(level, scene);
                TAKEN_UP.put(scene, (level.getGameTime() - scene.startTick()) / 20.0);
                CalderaGround.begin(level, scene.seed(), scene.origin());
                broadcast(level, scene);
                GeysersMod.LOGGER.info("Caldera eruption at {} taken up again, {} s in", scene.origin(),
                        (level.getGameTime() - scene.startTick()) / 20);
            }
        }
        // Craters still being dug, after the scene too; and blown summits still being cut (SummitBlast).
        BombScar.tick(level);
        SummitBlast.tick(level);
        if (scene == null) return;
        double seconds = (level.getGameTime() - scene.startTick()) / 20.0;
        // Over: what was kept for it is let go, impacts or none; the ground still loaded is given what it did not get.
        EruptionProfile profile = scene.profile();
        if (seconds >= profile.duration() / 20.0) {
            CalderaGround.forget(level);
            CurrentNews.forget(level);
            CalderaAftermath.handOver(level, scene, CalderaFallout.partly(scene));
            String fallout = CalderaFallout.summary(scene);
            GeysersMod.LOGGER.info("Caldera eruption at {} over: {}; {}", scene.origin(), fallout,
                    CalderaVillages.summary(scene));
            com.jeladastudios.ftsgeology.util.ServerReport.event("scene_over", "kind", scene.kind(), "at", scene.origin(), "fallout", fallout);
            CalderaVillages.forget(level, scene);
            let(scene);
            ACTIVE.remove(level);
            LiveEruption.end(level, scene);
            CalderaAftermath.considerLoaded(level);
            return;
        }
        // Where its current will run over the land, for the clients to draw it there.
        CurrentNews.tick(level, scene);
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.CALDERA_PREVIEW_IMPACTS.get()) return;
        PressureWave.tick(level, scene);
        CalderaFallout.tick(level, scene);
        if (profile.collapse()) CalderaCollapse.tick(level, scene);
        if (profile.boil()) CalderaBoil.tick(level, scene);
        if (profile.villages()) CalderaVillages.tick(level, scene);
        java.util.List<CalderaScene.Bomb> bombs = BOMBS.computeIfAbsent(scene,
                CalderaScene::bombs);
        java.util.BitSet struck = STRUCK.computeIfAbsent(scene, s -> new java.util.BitSet());
        double ox = scene.origin().getX() + 0.5, oy = scene.origin().getY(), oz = scene.origin().getZ() + 0.5;
        // A summit's bombs fall on past their vent's height to the land below.
        double more = profile.fallMore();
        // Taken up again after a restart: what was down by the last tick before the stop came down then.
        Double takenUp = TAKEN_UP.get(scene);
        for (int n = 0; n < bombs.size(); n++) {
            CalderaScene.Bomb bomb = bombs.get(n);
            double t = seconds - bomb.start();
            if (t < bomb.flight() * 0.5 || struck.get(n)) continue;
            // Started past this bomb's landing (caldera_preview at): it is not thrown again.
            if (t > bomb.flight() + more + 2) {
                struck.set(n);
                continue;
            }
            double[] at = bomb.at(Math.min(t, bomb.flight() + more));
            BlockPos column = BlockPos.containing(ox + at[0], 0, oz + at[2]);
            // Its bang reads the blocks round it: only with the land round its chunk loaded.
            if (!level.hasChunkAt(column) || !CalderaAftermath.ringLoaded(level, column.getX() >> 4, column.getZ() >> 4)) {
                if (t > bomb.flight() + more) struck.set(n);
                continue;
            }
            int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    column.getX(), column.getZ());
            // Thrown from where its vent stood then (down in a blown summit's bowl after the main blast), as the clients draw it.
            double from = oy - scene.ventDropAt(bomb.start() - profile.ignitionSeconds());
            if (from + at[1] > ground && t <= bomb.flight() + more) continue;
            struck.set(n);
            if (takenUp != null) {
                double was = takenUp - 0.05 - bomb.start();
                if (was >= bomb.flight() * 0.5
                        && (was > bomb.flight() + more || from + bomb.at(Math.min(was, bomb.flight() + more))[1] <= ground)) continue;
            }
            BlockPos landing = new BlockPos(column.getX(), ground, column.getZ());
            // On a building: what it hits and what stands round it comes down, what burns catches fire.
            wreck(level, landing, bomb.size(), ox, oz);
            // The bang, the blow on what stands near and the sound; the ground is the scar's to shape, not the blast's,
            // which threw what it broke about as items and minded neither what players built nor calderaCurrentRazes.
            float power = (float) (1.4 + 3.0 * Math.min(bomb.size(), 0.6) / 0.6);
            level.explode(null, column.getX() + 0.5, ground + 0.5, column.getZ() + 0.5, power, false,
                    net.minecraft.world.level.Level.ExplosionInteraction.NONE);
            // A fist-sized bomb a pit a few blocks across with a single glowing block in it; the biggest a crater twenty
            // across with a ball of rock three blocks round.
            BombScar.land(level, landing.below(), bomb.size());
            // The flash, spatter and thrown ground where someone sees it.
            CalderaDebris.impact(level, landing, bomb.size(), level.getRandom());
            // The bombs marked by hand come last in the list: each told in the log, to check a shot by.
            int marked = markNumber(scene, n - bombs.size());
            if (marked >= 0) {
                GeysersMod.LOGGER.info("Marked bomb {} struck at {} ({} s after the main blast)", marked + 1, landing,
                        String.format(java.util.Locale.ROOT, "%.1f", seconds - profile.ignitionSeconds()));
            }
        }
    }

    private static final Map<CalderaPreviewPacket, java.util.List<CalderaScene.Bomb>> BOMBS = new HashMap<>();

    /**
     * Which of the scene's marks a bomb is, from its place counted back from the end of the list ({@code fromEnd}, -1
     * the last): the marks kept come last, in order (CalderaScene.bombs); -1 for one of the eruption's own.
     */
    private static int markNumber(CalderaPreviewPacket scene, int fromEnd) {
        int seen = 0;
        for (int i = scene.marks().size() - 1; i >= 0; i--) {
            if (!CalderaScene.markInScene(scene.profile(), scene.marks().get(i))) continue;
            if (--seen == fromEnd) return i;
        }
        return -1;
    }

    /**
     * A bomb come down on or beside something built: a block of hot rock up to a few metres across, falling at hundreds
     * of kilometres an hour, goes through a roof and the floors under it. What was built within some three to eight
     * blocks of where it struck (the bigger the bomb, the further) comes down, pushed out from it, and what burns of it
     * catches fire: walls, roofs and floors alike, as calderaCurrentRazes allows (players' builds with ALL).
     */
    private static void wreck(ServerLevel level, BlockPos landing, double size, double ox, double oz) {
        CalderaFallout.Razes razes = CalderaFallout.razes();
        if (razes == CalderaFallout.Razes.NONE) return;
        int radius = (int) Math.round(3 + 5 * Math.min(1, size));
        net.minecraft.util.RandomSource rng = level.getRandom();
        boolean fires = com.jeladastudios.ftsgeology.config.GeyserConfig.ERUPTIONS_START_FIRES.get();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        java.util.Map<Long, it.unimi.dsi.fastutil.longs.LongSet> placed = new java.util.HashMap<>();
        java.util.Map<Long, java.util.List<net.minecraft.world.level.levelgen.structure.BoundingBox>> pieces = new java.util.HashMap<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double r = Math.sqrt(dx * dx + dz * dz);
                if (r > radius) continue;
                int x = landing.getX() + dx, z = landing.getZ() + dz;
                if (!level.hasChunk(x >> 4, z >> 4) || !CalderaAftermath.ringLoaded(level, x >> 4, z >> 4)) continue;
                long key = net.minecraft.world.level.ChunkPos.asLong(x >> 4, z >> 4);
                var own = placed.computeIfAbsent(key, k -> com.jeladastudios.ftsgeology.quake.PlayerBuilt.inChunk(level, x >> 4, z >> 4));
                var boxes = pieces.computeIfAbsent(key, k -> com.jeladastudios.ftsgeology.quake.ShakingDamage.structureBoxes(
                        level, level.getChunk(x >> 4, z >> 4), level.getMinBuildHeight()));
                int top = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                // A tree it comes down through is broken too, its crown and the top of its trunk thrown
                // out by the blow (or the leaves shed where too many are thrown already).
                if (r <= radius * 0.75) {
                    for (int y = top; y > landing.getY() + 1 && y > top - 24; y--) {
                        net.minecraft.world.level.block.state.BlockState s = level.getBlockState(m.set(x, y, z));
                        if (s.isAir()) continue;
                        boolean leaves = s.is(net.minecraft.tags.BlockTags.LEAVES);
                        if (!leaves && !s.is(net.minecraft.tags.BlockTags.LOGS)) break;
                        // A player's timber and hedges only where the current takes players' builds (ALL).
                        boolean built = own.contains(m.asLong());
                        if (built && razes != CalderaFallout.Razes.ALL) break;
                        if (rng.nextFloat() < 0.6f && CalderaDebris.burst(level, m.immutable(), s, landing, rng)) {
                            if (built) com.jeladastudios.ftsgeology.quake.PlayerBuilt.unmark(level, m);
                            continue;
                        }
                        if (leaves) {
                            level.setBlock(m, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
                            if (built) com.jeladastudios.ftsgeology.quake.PlayerBuilt.unmark(level, m);
                        }
                    }
                }
                // Down through the floors to the radius under where it struck (a roof's bomb takes the walls with it),
                // less towards the edge.
                int bottom = landing.getY() - radius + (int) Math.round(r * 0.5);
                double push = 1.0 / Math.max(1, r);
                for (int y = top; y >= bottom && y > level.getMinBuildHeight(); y--) {
                    net.minecraft.world.level.block.state.BlockState s = level.getBlockState(m.set(x, y, z));
                    if (s.isAir() || !CalderaFallout.takes(level, s, m, own, boxes, razes)) continue;
                    if (fires && s.isFlammable(level, m, net.minecraft.core.Direction.UP) && rng.nextFloat() < 0.35f
                            && CalderaFallout.fireSafe(level, x >> 4, z >> 4)) {
                        level.setBlock(m, net.minecraft.world.level.block.Blocks.FIRE.defaultBlockState(), 3);
                        continue;
                    }
                    // Seen, most of what stood near where it struck is thrown up and out by the blow.
                    if (rng.nextFloat() < (r <= radius * 0.6 ? 0.75f : 0.4f)
                            && CalderaDebris.burst(level, m.immutable(), s, landing, rng)) {
                        if (own.contains(m.asLong())) com.jeladastudios.ftsgeology.quake.PlayerBuilt.unmark(level, m);
                        continue;
                    }
                    com.jeladastudios.ftsgeology.quake.Collapse.down(level, m.immutable(), s, dx * push, dz * push, false);
                    if (own.contains(m.asLong())) com.jeladastudios.ftsgeology.quake.PlayerBuilt.unmark(level, m);
                }
            }
        }
    }

    @SubscribeEvent
    public static void onUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) {
            // What was kept for its scene goes with it; its tickets go with the level.
            CalderaPreviewPacket was = ACTIVE.remove(level);
            if (was != null) {
                CalderaVillages.forget(null, was);
                let(was);
            }
            CHECKED.remove(level);
            CurrentNews.forget(level);
            BombScar.forget(level);
        }
    }
}
