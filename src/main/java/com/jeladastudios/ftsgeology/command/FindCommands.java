// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.mojang.brigadier.context.CommandContext;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.volcano.VolcanoType;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import static com.jeladastudios.ftsgeology.command.InspectCommands.*;

/** /geology find and field: locating settings and large volcanoes. */
public final class FindCommands {

    private FindCommands() {}

    // === /geology find ======================================================

    /**
     * Walks outward from the player in a coarse spiral until it finds the requested setting. This
     * is the command that makes the rest testable: hunting for a continental collision zone by
     * wandering could take thousands of blocks, and this answers in a moment because the whole model
     * is pure maths over the seed.
     */
    static int find(CommandContext<CommandSourceStack> ctx, String what, boolean teleport) {
        return find(ctx, what, null, teleport);
    }

    /**
     * As {@link #find(CommandContext, String, boolean)}, for one of Yellowstone's named places when {@code place} is set
     * ({@link com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone#PLACES}): worked out from the site, no
     * spiral, and told with the place's name.
     */
    static int find(CommandContext<CommandSourceStack> ctx, String what, String place, boolean teleport) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        // One of the listed settings only, since an unknown word spirals all the way out for nothing. A player without the
        // full commands (PlayerFinding): no teleport; a wait between two searches and one such search at a time.
        final boolean full = PlayerFinding.full(source);
        if (!full && teleport || !java.util.Arrays.asList(TectonicCommands.SETTINGS).contains(what)) {
            source.sendFailure(Component.translatable("command.fts_geology.find.unknown", what));
            return 0;
        }
        // Yellowstone has an answer of its own for another dimension.
        if (!what.equals("yellowstone") && noPlates(source, level)) return 0;
        if (!full) {
            Component no = PlayerFinding.begin(source);
            if (no != null) {
                source.sendFailure(no);
                return 0;
            }
        }
        final long started = System.nanoTime();
        // A player's spiral gives way to a server that has fallen behind and stops when its budget is spent.
        // An operator's has no budget, but a newer one takes its place.
        final Spiral spiral = new Spiral(level.getServer(), full ? null : SearchBudget.seconds(PlayerFinding.workSeconds()));
        if (full) takePlace(spiral);

        source.sendSuccess(() -> Component.translatable("command.fts_geology.searching_for_the_nearest_s", what)
                .withStyle(ChatFormatting.GRAY), false);

        // Searching outward can mean a hundred thousand plate samples before a rare setting turns
        // up, and doing that on the server thread stalled the game for seconds. It is pure maths
        // over the seed, so it runs on a worker and only the answer comes back.
        CompletableFuture
                .supplyAsync(() -> {
                    Hit hit = place != null ? yellowstonePlace(level, at, place) : search(level, at, what, spiral);
                    // A neck whose dikes give no dry foothold: no place to send anyone. An op is told which neck
                    // it was (DikeLanding.none); everyone else gets the plain "none found".
                    if (hit == null && full && what.equals("dike")
                            && com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) {
                        var bare = com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.nearest(at.getX(), at.getZ(), 9);
                        return bare == null ? null : new Located(null, 0, null, bare, java.util.List.of());
                    }
                    // The generator's own surface there. The chunk is usually not loaded, and reading it would give
                    // the bottom of the world or build the chunk inside the tick.
                    if (hit == null) return null;
                    var oil = what.equals("oil") ? com.jeladastudios.ftsgeology.worldgen.PetroleumFields.nearest(level, hit.x(), hit.z(), 0) : null;
                    // A dike's footholds, the same search() went by, for the look at the blocks before a teleport.
                    var neck = what.equals("dike") ? com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.nearest(at.getX(), at.getZ(), 9) : null;
                    var holds = neck == null ? null : DikeLanding.footholds(neck);
                    return new Located(hit, surfaceY(level, hit.x(), hit.z()), oil, neck, holds);
                }, full ? OPERATOR_THREAD : PlayerFinding.executor())
                .whenComplete((f, t) -> {
                    if (!full) PlayerFinding.end(source);
                    else OPERATOR_SEARCH.compareAndSet(spiral, null);
                })
                .thenAcceptAsync(found -> {
                    if (found == null || found.hit() == null) {
                        if (spiral.calledOff()) {
                            source.sendFailure(Component.translatable("command.fts_geology.find.replaced", what));
                            return;
                        }
                    }
                    if (found == null) {
                        // A player's search that ran out of time says how far out it looked, roughly.
                        if (spiral.budget != null && spiral.budget.cut()) {
                            GeysersMod.LOGGER.info("No {} found for {} within {} blocks, stopped after {} ms", what,
                                    source.getTextName(), spiral.budget.reached(), (System.nanoTime() - started) / 1_000_000);
                            source.sendFailure(Component.translatable("command.fts_geology.find.cut", what,
                                    String.valueOf(RoughBearing.rounded(spiral.budget.reached()))));
                            return;
                        }
                        GeysersMod.LOGGER.info("No {} found, searched in {} ms", what, (System.nanoTime() - started) / 1_000_000);
                        // No Yellowstone is no matter of distance: the world has none, and why, as /geology yellowstone says.
                        // Asked from another dimension, where it is.
                        source.sendFailure(what.equals("yellowstone")
                                && !com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)
                                && com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.site() != null
                                ? Component.translatable("command.fts_geology.yellowstone.none.dimension")
                                : what.equals("yellowstone")
                                ? com.jeladastudios.ftsgeology.volcano.preview.YellowstoneUnrest.none()
                                : Component.translatable("command.fts_geology.no_s_found_within_about_21000_blocks_try", what));
                        return;
                    }
                    if (found.hit() == null) {
                        DikeLanding.none(source, found.neck());
                        return;
                    }
                    Hit hit = found.hit();
                    long ms = (System.nanoTime() - started) / 1_000_000;
                    // Also to the log, for a console over RCON, which never sees the reply.
                    GeysersMod.LOGGER.info("Nearest {}{}: {} {} {}, {} blocks away, found in {} ms{}", what,
                            place != null ? " " + place : hit.name() != null ? " (" + hit.name() + ")" : "", hit.x(), found.y(),
                            hit.z(), hit.distance(), ms, full ? "" : " for " + source.getTextName() + ", told roughly");
                    // A dike with a teleport says where the player lands, which the look at the blocks picks
                    // (DikeLanding.request); the first foothold may not pass.
                    boolean dikeTp = teleport && full && what.equals("dike") && found.neck() != null
                            && !found.holds().isEmpty();
                    if (place != null) {
                        // One of Yellowstone's named places: told by its name, not as "the nearest" of a kind.
                        Component name = Component.translatable("yellowstone_place.fts_geology." + place);
                        if (full) source.sendSuccess(() -> Component.translatable("command.fts_geology.find.yellowstone_place",
                                name, hit.x(), found.y(), hit.z(), hit.distance()).withStyle(ChatFormatting.GREEN), false);
                        else source.sendSuccess(() -> PlayerFinding.answer("command.fts_geology.find", name,
                                hit.x() - at.getX(), hit.z() - at.getZ()), false);
                    } else if (full && !dikeTp) source.sendSuccess(() -> Component.translatable("command.fts_geology.nearest_s_d_d_d_about_d_blocks_away", what, hit.x(), found.y(), hit.z(), hit.distance()).withStyle(ChatFormatting.GREEN), false);
                    else if (!full) source.sendSuccess(() -> PlayerFinding.answer("command.fts_geology.find", what,
                            hit.x() - at.getX(), hit.z() - at.getZ()), false);
                    // The hotspot found is Yellowstone's: said so (YellowstoneHotspot).
                    if (YELLOWSTONE.equals(hit.name())) source.sendSuccess(() -> Component.translatable(
                            "command.fts_geology.find.hotspot_yellowstone").withStyle(ChatFormatting.LIGHT_PURPLE), false);
                    // A neck's height and its dikes: the coordinates are its middle, the height the plain's round it.
                    if (what.equals("neck") && full) {
                        var n = com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.nearest(hit.x(), hit.z(), 0);
                        if (n != null) source.sendSuccess(() -> Component.translatable("command.fts_geology.find.neck",
                                n.shape().height(), n.top(), n.shape().dikes().length, n.shape().radius() * 2)
                                .withStyle(ChatFormatting.GREEN), false);
                    }
                    // The dike it stands by: how long, from which neck, and whether a wall or a low ridge. With a
                    // teleport the blocks are looked at first (DikeLanding), and the line comes with the landing.
                    if (what.equals("dike") && full && found.neck() != null) {
                        if (found.holds().isEmpty()) {
                            DikeLanding.none(source, found.neck());
                            return;
                        }
                        if (teleport) {
                            DikeLanding.request(source, level, found.neck(), found.holds(), at.getX(), at.getZ());
                            return;
                        }
                        source.sendSuccess(() -> DikeLanding.line(found.neck(), found.holds().get(0)), false);
                    }
                    // Where the oil is, under that crest: the height the coordinates give is the ground's, and a well
                    // taken down to the bottom of the world from there went past it.
                    var f = found.oil();
                    if (f != null) {
                        int oilTop = Math.min(f.goc(), f.crest()), oilFoot = Math.max(f.owc() + 1, f.crest() - f.thick() + 1);
                        GeysersMod.LOGGER.info("The oil there lies from Y {} to Y {}, the gas cap up to Y {}", oilFoot, oilTop, f.crest());
                        source.sendSuccess(() -> Component.translatable("command.fts_geology.oil_depth", oilFoot, oilTop,
                                f.crest()).withStyle(ChatFormatting.GREEN), false);
                    }
                    // A named mountain's own fault: which, and where it passes nearest the summit.
                    // Its coordinates are the operators' only.
                    var fault = full ? com.jeladastudios.ftsgeology.tectonics.LandmarkFaults.nearest(level, what) : null;
                    if (fault != null) {
                        GeysersMod.LOGGER.info("{} fault: {} at {} {}, {} blocks from the summit", what, fault.name(),
                                fault.x(), fault.z(), fault.distance());
                        source.sendSuccess(() -> Component.translatable("command.fts_geology.landmark_fault",
                                Component.translatable("landmark_fault.fts_geology." + what), fault.distance(), fault.x(),
                                fault.z()).withStyle(ChatFormatting.GOLD), false);
                    }
                    if (teleport && full) SiteTeleport.request(source, level, hit.x(), hit.z());
                }, level.getServer())
                .exceptionally(t -> {
                    source.sendFailure(Component.translatable("command.fts_geology.search_failed_s", t));
                    return null;
                });
        return 1;
    }

    /**
     * The thread an operator's {@code /geology find} runs on (round 406): one, a daemon, at the lowest priority. It ran on
     * the game's own workers, which build the chunks: a search that finds nothing takes minutes, and each one asked for
     * meanwhile held another of them. Not the players' thread, which one such search would keep from them.
     */
    private static final java.util.concurrent.ExecutorService OPERATOR_THREAD =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "FTs Geology operator search");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });

    /** The operator's search running or waiting to run; a newer one calls it off. */
    private static final java.util.concurrent.atomic.AtomicReference<Spiral> OPERATOR_SEARCH =
            new java.util.concurrent.atomic.AtomicReference<>();

    /** Puts an operator's search in the place of the last one, which stops; null only stops the last one. */
    private static void takePlace(Spiral mine) {
        Spiral before = OPERATOR_SEARCH.getAndSet(mine);
        if (before != null) before.callOff();
    }

    /**
     * Refuses a search asked in a dimension without plates: the relief world's volcanoes, necks and settings are the
     * overworld's, and their places there were given, and players set down at them, in the End's void.
     */
    private static boolean noPlates(CommandSourceStack source, ServerLevel level) {
        if (com.jeladastudios.ftsgeology.quake.Earthquake.hasPlates(level)) return false;
        source.sendFailure(Component.translatable("command.fts_geology.find.dimension"));
        return true;
    }

    /** A located setting: where it is and roughly how far away; {@code name} a named one's, such as {@link #YELLOWSTONE}, or null. */
    record Hit(int x, int z, int distance, String name) {
        Hit(int x, int z, int distance) {
            this(x, z, distance, null);
        }
    }

    /** The name a hotspot found at Yellowstone's caldera carries. */
    static final String YELLOWSTONE = "yellowstone";

    /** One of Yellowstone's named places, from the site alone; null with no site or in another dimension. Pure arithmetic over the seed. */
    static Hit yellowstonePlace(ServerLevel level, BlockPos at, String place) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return null;
        int[] p = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.place(place);
        return p == null ? null : new Hit(p[0], p[1], (int) Math.round(Math.hypot(p[0] - at.getX(), p[1] - at.getZ())));
    }

    /**
     * A located setting and the generator's surface height there; for an oil field, the field; for a dike, its neck and
     * the footholds by its dikes (DikeLanding), the likeliest first.
     */
    record Located(Hit hit, int y, com.jeladastudios.ftsgeology.worldgen.PetroleumFields.Field oil,
                   com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.Site neck,
                   java.util.List<com.jeladastudios.ftsgeology.worldgen.relief.NeckShape.Foothold> holds) {}

    /** The generator's surface at a column, without loading or building its chunk. Safe off the server thread. */
    static int surfaceY(ServerLevel level, int x, int z) {
        return level.getChunkSource().getGenerator().getBaseHeight(x, z,
                net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level,
                level.getChunkSource().randomState());
    }

    /**
     * A player's spiral (round 352): before each of its points it may wait for a server that has fallen behind
     * ({@link ServerPace}), and it stops once its {@link SearchBudget} is spent or the server shuts down, noting how far out
     * it had looked all the way round. An operator's spiral has no budget and does not wait: it stops with the server, or
     * when a newer operator's search takes its place.
     */
    static final class Spiral {
        /** A look at the server's pace every so many points: a point costs a millisecond or two at the most. */
        private static final int PACE_EVERY = 32;

        private final MinecraftServer server;
        final SearchBudget budget;
        private final ServerPace pace = new ServerPace();
        private int points;
        private volatile boolean off;

        /** Calls the search off: it stops at its next point. */
        void callOff() {
            off = true;
        }

        boolean calledOff() {
            return off;
        }

        Spiral(MinecraftServer server, SearchBudget budget) {
            this.server = server;
            this.budget = budget;
        }

        /** Before a point {@code done} blocks out of a full ring already looked at: whether to stop here. */
        boolean stop(int done) {
            if (budget == null) return off || !server.isRunning();
            if (++points % PACE_EVERY == 0) budget.waited(pace.pace(server, () -> !server.isRunning()));
            if (!server.isRunning() || budget.spent()) {
                budget.reached(done);
                return true;
            }
            return false;
        }
    }

    /** Whether a spiral stops before a point: a player's when its budget is spent, any when the server shuts down. */
    private static boolean stop(ServerLevel level, Spiral spiral, int done, int i) {
        if (spiral != null) return spiral.stop(done);
        return i == 0 && !level.getServer().isRunning();
    }

    /** Spirals outward looking for the requested setting. Pure maths - runs off the server thread. */
    static Hit search(ServerLevel level, BlockPos at, String what, Spiral spiral) {
        // A lava tube is a point on a seeded grid, not a setting to spiral for: the nearest start is worked out directly.
        if (what.equals("tube")) {
            int[] s = com.jeladastudios.ftsgeology.worldgen.LavaTubes.nearestStart(level, at.getX(), at.getZ());
            return s == null ? null : new Hit(s[0], s[1], (int) Math.round(Math.hypot(s[0] - at.getX(), s[1] - at.getZ())));
        }
        if (what.equals("valley")) return searchValley(level, at, spiral);
        // An oil field is a dome on a seeded grid: the nearest crest is worked out directly.
        if (what.equals("oil")) {
            var f = com.jeladastudios.ftsgeology.worldgen.PetroleumFields.nearest(level, at.getX(), at.getZ(), 8000);
            if (f != null) GeysersMod.LOGGER.info("oil field at {} {}: crest {}, gas to {}, oil to {}, {} by {} blocks, closure {}, {} thick, sour {}, richness {}",
                    f.x(), f.z(), f.crest(), f.goc(), f.owc(), (int) (2 * f.a()), (int) (2 * f.b()), f.closure(), f.thick(),
                    String.format(java.util.Locale.ROOT, "%.3f", f.sour()), String.format(java.util.Locale.ROOT, "%.2f", f.richness()));
            return f == null ? null : new Hit(f.x(), f.z(), (int) Math.round(Math.hypot(f.x() - at.getX(), f.z() - at.getZ())));
        }
        // A large ore body: one of a seeded grid, where the rock allows it.
        if (what.equals("porphyry") || what.equals("reef")) {
            if (!com.jeladastudios.ftsgeology.worldgen.OreOutcrops.active(level)) return null;
            var b = com.jeladastudios.ftsgeology.worldgen.OreOutcrops.nearest(level, at.getX(), at.getZ(),
                    what.equals("porphyry") ? com.jeladastudios.ftsgeology.worldgen.OreOutcrops.Kind.PORPHYRY
                            : com.jeladastudios.ftsgeology.worldgen.OreOutcrops.Kind.REEF, 12000);
            if (b != null) GeysersMod.LOGGER.info("ore body at {} {} {}: {}, reaches {} blocks, down to Y {}", b.x(), b.ground(), b.z(),
                    b.kind(), b.reach(), b.bottom());
            return b == null ? null : new Hit(b.x(), b.z(), (int) Math.round(Math.hypot(b.x() - at.getX(), b.z() - at.getZ())));
        }
        // Natural hydrogen: a lens on a seeded grid, in an ophiolite's mantle rock only.
        if (what.equals("hydrogen")) {
            BlockPos h = com.jeladastudios.ftsgeology.gas.world.HydrogenTraps.nearest(level, at.getX(), at.getZ(), 8000);
            if (h != null) GeysersMod.LOGGER.info("natural hydrogen at {} {} {}", h.getX(), h.getY(), h.getZ());
            return h == null ? null : new Hit(h.getX(), h.getZ(), (int) Math.round(Math.hypot(h.getX() - at.getX(), h.getZ() - at.getZ())));
        }
        // A bone bed (Jurassic Reborn's fossils, where the geology lays them) hangs off a seeded grid too.
        if (what.equals("fossils")) {
            var b = com.jeladastudios.ftsgeology.worldgen.OreGenesis.nearestBoneBed(level, at.getX(), at.getZ(), 3000);
            if (b != null) GeysersMod.LOGGER.info("bone bed at {} {} {}: {} {}, {} species, {} bones over {} blocks{}{}{}",
                    b.x(), b.y(), b.z(), b.age().name().toLowerCase(java.util.Locale.ROOT), b.sea() ? "sea" : "land",
                    b.species().length, b.bones(), b.r(), b.rich() ? ", rich" : "", b.nest() != null ? ", a nest" : "",
                    b.amber() != null ? ", amber" : "");
            return b == null ? null : new Hit(b.x(), b.z(), (int) Math.round(Math.hypot(b.x() - at.getX(), b.z() - at.getZ())));
        }
        // Karst stands on the seed too: a sinkhole on its grid, a swallow hole where the network takes a river into a hill.
        if (what.equals("sinkhole") || what.equals("swallowhole")) {
            if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return null;
            double[] s = what.equals("sinkhole")
                    ? com.jeladastudios.ftsgeology.worldgen.Dolines.nearest(at.getX(), at.getZ(), 300)
                    : com.jeladastudios.ftsgeology.hydrology.RiverNetwork.nearestSwallow(at.getX(), at.getZ(), 24);
            return s == null ? null : new Hit((int) Math.floor(s[0]), (int) Math.floor(s[1]),
                    (int) Math.round(Math.hypot(s[0] - at.getX(), s[1] - at.getZ())));
        }
        // The nearest pocket of Yellowstone's hot ground, for a test: none outside its caldera.
        if (what.equals("hotcrust")) {
            if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return null;
            int[] p = com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.nearest(level, at.getX(), at.getZ(), 40);
            return p == null ? null : new Hit(p[0], p[1], (int) Math.round(Math.hypot(p[0] - at.getX(), p[1] - at.getZ())));
        }
        // An old volcano's neck with its dikes (DIKES): one at most to a cell of the relief world, from the seed.
        if (what.equals("neck")) {
            // The relief world's own, wherever the player stands: asked in the Nether, its places were given there.
            if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return null;
            var n = com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.nearest(at.getX(), at.getZ(), 9);
            return n == null ? null : new Hit(n.x(), n.z(), (int) Math.round(Math.hypot(n.x() - at.getX(), n.z() - at.getZ())));
        }
        // Its dikes: the nearest neck's, at the foot of the likeliest standing stretch clear of the water, so the player
        // stands by the wall and not on the plug or in a river (DikeLanding). Dikes run out only from necks.
        if (what.equals("dike")) {
            if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return null;
            var n = com.jeladastudios.ftsgeology.worldgen.relief.VolcanicNecks.nearest(at.getX(), at.getZ(), 9);
            if (n == null) return null;
            var holds = DikeLanding.footholds(n);
            // No dry foothold: no answer, rather than the neck's middle, the plug the footholds keep players off.
            if (holds.isEmpty()) return null;
            int[] p = {holds.get(0).footX(), holds.get(0).footZ()};
            return new Hit(p[0], p[1], (int) Math.round(Math.hypot(p[0] - at.getX(), p[1] - at.getZ())));
        }
        // Yellowstone: one to a relief world, at its seed's place; not to its other dimensions.
        if (what.equals("yellowstone")) {
            if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return null;
            var y = com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.site();
            return y == null ? null : new Hit(y.x(), y.z(), (int) Math.round(Math.hypot(y.x() - at.getX(), y.z() - at.getZ())));
        }
        // A named mountain stands in one place in a world, worked out from the seed: there is nothing to spiral for.
        for (String name : com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary.LANDMARKS) {
            if (!what.equals(name)) continue;
            // Only the mod's own world types raise them; anywhere else there is nothing at the seed's place.
            if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return null;
            var site = com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites.of(
                    com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(),
                    com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), name);
            if (site == null) return null;
            // The summit itself, where the mountain's own ground is known; the middle of its ground otherwise.
            var peak = com.jeladastudios.ftsgeology.tectonics.LandmarkFaults.nearest(level, name);
            int x = peak != null ? peak.summitX() : site.x(), z = peak != null ? peak.summitZ() : site.z();
            return new Hit(x, z, (int) Math.round(Math.hypot(x - at.getX(), z - at.getZ())));
        }
        // Yellowstone is a hotspot too, though no cell of the plume grid: its caldera's middle is taken once the spiral
        // has come out as far as it without a plume (YellowstoneHotspot).
        Hit yellowstone = null;
        if (what.equals("hotspot")) {
            int[] c = com.jeladastudios.ftsgeology.tectonics.YellowstoneHotspot.centre(level);
            if (c != null) yellowstone = new Hit(c[0], c[1],
                    (int) Math.round(Math.hypot(c[0] - at.getX(), c[1] - at.getZ())), YELLOWSTONE);
        }
        int step = 96;
        int maxRings = 220;                 // reaches out about 21k blocks
        for (int ring = 1; ring <= maxRings; ring++) {
            int r = ring * step;
            if (yellowstone != null && yellowstone.distance() <= r) return yellowstone;
            for (int i = 0; i < ring * 8; i++) {
                if (stop(level, spiral, r - step, i)) return null;
                double ang = (Math.PI * 2 * i) / (ring * 8);
                int x = at.getX() + (int) Math.round(Math.cos(ang) * r);
                int z = at.getZ() + (int) Math.round(Math.sin(ang) * r);
                if (matches(level, x, z, what)) return new Hit(x, z, r);
            }
        }
        return yellowstone;
    }

    /**
     * The nearest real valley: the plate test alone found the pass line of the crest noise, which is where a valley
     * runs, and sent the player to the first grid point on it, where the ground could be a saddle or a slope. Each
     * candidate's ground is read across the valley: the way the crest rises fastest, and both axes for a valley the
     * grid cuts on the skew. It is a valley when both flanks stand {@code VALLEY_FLANK} blocks over the floor at
     * {@code VALLEY_REACH}; the nearest ring with a valley on it is taken, and the deepest valley on that ring.
     */
    static Hit searchValley(ServerLevel level, BlockPos at, Spiral spiral) {
        int step = 96, maxRings = 220;
        Hit best = null;
        int bestDepth = 0;
        for (int ring = 1; ring <= maxRings && best == null; ring++) {
            int r = ring * step;
            for (int i = 0; i < ring * 8; i++) {
                // A valley found on this ring already is kept: the deepest of those looked at so far.
                if (stop(level, spiral, r - step, i)) return best;
                double ang = (Math.PI * 2 * i) / (ring * 8);
                int x = at.getX() + (int) Math.round(Math.cos(ang) * r);
                int z = at.getZ() + (int) Math.round(Math.sin(ang) * r);
                if (!matches(level, x, z, "valley")) continue;
                int depth = valleyDepth(level, x, z);
                if (depth < VALLEY_FLANK) continue;
                if (depth > bestDepth) { bestDepth = depth; best = new Hit(x, z, r); }
            }
        }
        return best;
    }

    private static final int VALLEY_REACH = 128, VALLEY_FLANK = 30;

    /**
     * How far both flanks stand over the ground at a column, the lower of the two, along the best of three lines. A
     * line only counts when the ground along the valley, at right angles to it, does not fall away both ways: that
     * is a saddle between two ridges, which the pass line of the crest noise runs over as well as through valleys.
     */
    static int valleyDepth(ServerLevel level, int x, int z) {
        long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
        var p = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
        var crest = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.Field.CREST;
        double gx = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.field(crest, seed, p, x + 64, z)
                - com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.field(crest, seed, p, x - 64, z);
        double gz = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.field(crest, seed, p, x, z + 64)
                - com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.field(crest, seed, p, x, z - 64);
        double g = Math.hypot(gx, gz);
        int floor = surfaceY(level, x, z);
        // The generator's ground, so a bay or a lake in the belt reads as its floor: the deepest "valley" found was
        // a fjord floor forty blocks under the sea. A valley for the player is dry.
        if (floor < level.getSeaLevel()) return 0;
        int depth = Math.max(flanks(level, x, z, 1, 0, floor), flanks(level, x, z, 0, 1, floor));
        if (g > 1e-6) {
            depth = Math.max(depth, flanks(level, x, z, gx / g, gz / g, floor));
        }
        return depth;
    }

    private static int flanks(ServerLevel level, int x, int z, double dx, double dz, int floor) {
        int a = surfaceY(level, x + (int) Math.round(dx * VALLEY_REACH), z + (int) Math.round(dz * VALLEY_REACH));
        int b = surfaceY(level, x - (int) Math.round(dx * VALLEY_REACH), z - (int) Math.round(dz * VALLEY_REACH));
        int c = surfaceY(level, x - (int) Math.round(dz * VALLEY_REACH), z + (int) Math.round(dx * VALLEY_REACH));
        int d = surfaceY(level, x + (int) Math.round(dz * VALLEY_REACH), z - (int) Math.round(dx * VALLEY_REACH));
        if (Math.max(c, d) < floor - SADDLE_DROP) return 0;
        return Math.min(a, b) - floor;
    }

    /** Ground this far below the floor both ways along the line makes it a saddle, not a valley. */
    private static final int SADDLE_DROP = 4;

    /** Whether a column is the setting asked for, as find's spiral tests it (also the relief world's start place). */
    public static boolean matches(ServerLevel level, int x, int z, String what) {
        if (what.equals("hotspot")) {
            return HotspotMap.sample(level, x, z).strength() > 0.35;
        }
        if (what.equals("valley")) {
            // A valley through a mountain belt is the terrain's own field, so only the mod's world type has one.
            if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) return false;
            long seed = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed();
            var p = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params();
            double belt = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.field(
                    com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.Field.BELT, seed, p, x, z);
            // A valley is a pass of the crest noise (0 in the pass, 1 on the ridge) in a convergent belt's core.
            double crest = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.field(
                    com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.Field.CREST, seed, p, x, z);
            FaultType k = com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.sampleAt(seed, p, x, z).boundaryType();
            boolean convergent = k == FaultType.CONVERGENT_COLLISION || k == FaultType.CONVERGENT_SUBDUCTION;
            return convergent && belt >= 0.45 && crest <= 0.05;
        }
        // On the mod's own world types a rift is its valley: the graben the terrain sinks between the two scarps, which
        // the plate model's stress alone missed by hundreds of blocks.
        if (what.equals("rift") && com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld.isOwn(level)) {
            // The relief world lays its rifts out wider and elsewhere, and only between continents: a ridge in the sea
            // is not one.
            if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) {
                return com.jeladastudios.ftsgeology.worldgen.relief.Relief.graben(x, z) >= 0.9;
            }
            return com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.field(
                    com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields.Field.GRABEN,
                    com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.seed(),
                    com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext.params(), x, z) >= 0.9;
        }
        PlateSample s = TectonicMap.sampleCached(level, x, z);
        // Require decent stress so we land somewhere the setting is actually expressed, not on the
        // faint outer edge of the fault zone.
        if (s.stress() < 0.25) return false;
        return switch (what) {
            case "subduction" -> s.faultType() == FaultType.CONVERGENT_SUBDUCTION;
            case "collision" -> s.faultType() == FaultType.CONVERGENT_COLLISION;
            case "rift" -> s.faultType() == FaultType.DIVERGENT;
            case "transform" -> s.faultType() == FaultType.TRANSFORM;
            default -> false;
        };
    }

    // === /geology field =====================================================

    /** Finds the nearest large volcano, and with tp puts the player beside its summit. */
    static int field(CommandContext<CommandSourceStack> ctx, String typeName, boolean teleport) {
        // Unrecognised or absent means any type.
        final VolcanoType only = typeName == null ? null : switch (typeName) {
            case "strato" -> VolcanoType.STRATOVOLCANO;
            case "shield" -> VolcanoType.SHIELD;
            case "fissure" -> VolcanoType.FISSURE;
            case "caldera", "flooded" -> VolcanoType.CALDERA;
            default -> null;
        };
        if ("caldera".equals(typeName)) {   // the land caldera is switched off in VolcanoField
            ctx.getSource().sendFailure(Component.translatable("command.fts_geology.field.calderas_off"));
            return 0;
        }
        final com.jeladastudios.ftsgeology.volcano.VolcanoSetting onlySetting = typeName == null ? null : switch (typeName) {
            // A type on its own means the mountain on land; the islands have their own words.
            case "strato", "shield", "fissure", "caldera" -> com.jeladastudios.ftsgeology.volcano.VolcanoSetting.LAND;
            case "island", "flooded" -> com.jeladastudios.ftsgeology.volcano.VolcanoSetting.ISLAND;
            case "eroded" -> com.jeladastudios.ftsgeology.volcano.VolcanoSetting.ERODED;
            case "atoll" -> com.jeladastudios.ftsgeology.volcano.VolcanoSetting.ATOLL;
            case "guyot" -> com.jeladastudios.ftsgeology.volcano.VolcanoSetting.GUYOT;
            default -> null;
        };
        final com.jeladastudios.ftsgeology.volcano.VolcanoActivity onlyActivity = typeName == null ? null : switch (typeName) {
            case "active" -> com.jeladastudios.ftsgeology.volcano.VolcanoActivity.ACTIVE;
            case "dormant" -> com.jeladastudios.ftsgeology.volcano.VolcanoActivity.DORMANT;
            case "extinct" -> com.jeladastudios.ftsgeology.volcano.VolcanoActivity.EXTINCT;
            default -> null;
        };
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        if (noPlates(source, level)) return 0;
        final int rings = 8;
        // A player without the full commands (PlayerFinding): no teleport, a wait between two searches, and never
        // while another volcano search runs, which theirs would call off.
        final boolean full = PlayerFinding.full(source);
        if (!full) {
            if (teleport) return 0;
            if (FIELD_SEARCH.get() != null) {
                source.sendFailure(Component.translatable("command.fts_geology.find.busy"));
                return 0;
            }
            Component no = PlayerFinding.begin(source);
            if (no != null) {
                source.sendFailure(no);
                return 0;
            }
        }
        FieldSearch mine = new FieldSearch(source, level, rings);
        if (full) {
            // One search at a time: a new one calls the last off, whose cells worked out so far stay known.
            FieldSearch before = FIELD_SEARCH.getAndSet(mine);
            if (before != null) before.stop();
        } else if (!FIELD_SEARCH.compareAndSet(null, mine)) {
            PlayerFinding.cancel(source);
            source.sendFailure(Component.translatable("command.fts_geology.find.busy"));
            return 0;
        }
        source.sendSuccess(() -> Component.translatable("command.fts_geology.field.searching")
                .withStyle(ChatFormatting.GRAY), false);
        long started = System.nanoTime();
        // A cell is worked out from the generator's own terrain the first time it is asked about,
        // which is slow; like find, it runs off the server thread and only the answer comes back.
        CompletableFuture
                .supplyAsync(() -> VolcanoField.nearest(level, at.getX(), at.getZ(), rings, only, onlySetting, onlyActivity, mine),
                        FIELD_THREAD)
                .whenComplete((f, t) -> {
                    FIELD_SEARCH.compareAndSet(mine, null);
                    if (!full) PlayerFinding.end(source);
                })
                .thenAcceptAsync(found -> {
                    if (found == null) return;   // called off, and told so
                    long ms = (System.nanoTime() - started) / 1_000_000;
                    // What the search turned down, as water / relief / structure / other per type, so a
                    // type that never turns up can be told from one that is only rare.
                    int[] no = found.refused();
                    Object[] perType = new Object[VolcanoType.values().length];
                    for (VolcanoType type : VolcanoType.values()) {
                        int b = type.ordinal() * VolcanoField.REASONS;
                        perType[type.ordinal()] = no[b + VolcanoField.WATER] + "/" + no[b + VolcanoField.RELIEF]
                                + "/" + no[b + VolcanoField.STRUCTURE] + "/" + no[b + VolcanoField.OTHER];
                    }
                    GeysersMod.LOGGER.info("Large volcano candidates refused, water/relief/structure/other: {}; {} of {} rings in {} ms",
                            java.util.Arrays.toString(perType), found.ringsSearched(), rings, ms);
                    Component refusedLine = Component.translatable("command.fts_geology.field.refused", perType)
                            .withStyle(ChatFormatting.GRAY);
                    if (found.site() == null) {
                        source.sendFailure(Component.translatable("command.fts_geology.field.none",
                                rings * VolcanoField.cell()));
                        if (full) source.sendSuccess(() -> refusedLine, false);
                        return;
                    }
                    VolcanoField.Site s = found.site();
                    int distance = (int) Math.round(Math.hypot(s.x() - at.getX(), s.z() - at.getZ()));
                    // Also to the log: the reply arrives after the command has returned, which a
                    // console connected over RCON never sees.
                    GeysersMod.LOGGER.info("Nearest large volcano: {} at {} {} base {} summit {} reach {}, {} blocks away, {} in the search {}, setting {} {}, {}, activity on land and live islands {}{}",
                            s.type(), s.x(), s.z(), s.baseY(), s.summitY(), s.reach(), distance, found.count(),
                            java.util.Arrays.toString(found.byType()), s.setting(),
                            java.util.Arrays.toString(found.bySetting()), s.activity(),
                            java.util.Arrays.toString(found.byActivity()),
                            full ? "" : ", for " + source.getTextName() + ", told roughly");
                    if (!full) {
                        source.sendSuccess(() -> PlayerFinding.answer("command.fts_geology.field", kindName(s),
                                s.x() - at.getX(), s.z() - at.getZ()), false);
                        return;
                    }
                    source.sendSuccess(() -> Component.translatable("command.fts_geology.field.found",
                            kindName(s), s.x(), s.z(),
                            s.baseY(), s.summitY(), distance, found.count()).withStyle(ChatFormatting.GREEN), false);
                    source.sendSuccess(() -> refusedLine, false);
                    // Beside the summit rather than on it: the crater is cut once the area loads.
                    if (teleport) SiteTeleport.request(source, level, s.x() + 40, s.z());
                }, level.getServer())
                .exceptionally(t -> {
                    source.sendFailure(Component.translatable("command.fts_geology.search_failed_s", t));
                    return null;
                });
        return 1;
    }

    /** How many slot cells out {@code /geology find volcano} looks: 8 rings, about 12 km. */
    static final int SLOT_RINGS = 8;

    /**
     * {@code /geology find volcano [active|dormant|extinct|any] [tp]}: the nearest small composite volcano, from the
     * seeded slots ({@link com.jeladastudios.ftsgeology.volcano.CompositeSlots}) in rings round the player and the
     * record of what stood in each once its chunk generated ({@link com.jeladastudios.ftsgeology.volcano.SmallVolcanoes}).
     * No block is read. A slot the record knows answers for itself, and one where no cone could stand is passed over;
     * one it does not know yet is told as a slot that may hold a cone, with the activity its die rolled. Players get the
     * rough answer and no teleport, as with the other searches (PlayerFinding).
     */
    static int findVolcano(CommandContext<CommandSourceStack> ctx, String filter, boolean teleport) {
        final com.jeladastudios.ftsgeology.volcano.VolcanoActivity want = filter == null ? null : switch (filter) {
            case "active" -> com.jeladastudios.ftsgeology.volcano.VolcanoActivity.ACTIVE;
            case "dormant" -> com.jeladastudios.ftsgeology.volcano.VolcanoActivity.DORMANT;
            case "extinct" -> com.jeladastudios.ftsgeology.volcano.VolcanoActivity.EXTINCT;
            default -> null;
        };
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        if (noPlates(source, level)) return 0;
        // The slots stand only where slotVolcano lays them (SurfaceFeatures): the relief world made with VOLC_FIELDS.
        if (!com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()
                || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.VOLC_FIELDS)
                || com.jeladastudios.ftsgeology.config.GeyserConfig.VOLCANO_SPAWN_CHANCE.get() <= 0) {
            source.sendFailure(Component.translatable("command.fts_geology.find_volcano.off"));
            return 0;
        }
        final boolean full = PlayerFinding.full(source);
        if (!full) {
            if (teleport) return 0;
            Component no = PlayerFinding.begin(source);
            if (no != null) {
                source.sendFailure(no);
                return 0;
            }
        }
        final Component what = Component.translatable("command.fts_geology.find_volcano.what."
                + (want == null ? "any" : want.name().toLowerCase(Locale.ROOT)));
        source.sendSuccess(() -> Component.translatable("command.fts_geology.searching_for_the_nearest_s", what)
                .withStyle(ChatFormatting.GRAY), false);
        // Taken here, on the server thread; read from the search's thread (its map is a concurrent one).
        final com.jeladastudios.ftsgeology.volcano.SmallVolcanoes kept = com.jeladastudios.ftsgeology.volcano.SmallVolcanoes.of(level);
        // With retrogenEnabled off no slot is ever built: only what stands already is named.
        final boolean building = com.jeladastudios.ftsgeology.config.GeyserConfig.RETROGEN_ENABLED.get();
        final long seed = level.getSeed();
        // The heat slotVolcano asks, the same way.
        final com.jeladastudios.ftsgeology.volcano.CompositeSlots.Fit heat =
                com.jeladastudios.ftsgeology.config.GeyserConfig.TECTONIC_PLACEMENT.get()
                        ? (x, z) -> com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability.at(level, x, z).volcano()
                        : (x, z) -> 1.0;
        final long started = System.nanoTime();
        if (full) takePlace(null);
        CompletableFuture
                .supplyAsync(() -> withSeat(level, kept, com.jeladastudios.ftsgeology.volcano.CompositeSlots.nearest(seed, at.getX(), at.getZ(),
                        SLOT_RINGS, (cx, cz) -> {
                            var cone = kept.get(cx, cz);
                            if (cone != null) return cone.built()
                                    && com.jeladastudios.ftsgeology.volcano.CompositeSlots.wanted(want, cone.activity());
                            return building && com.jeladastudios.ftsgeology.volcano.CompositeSlots.wanted(want,
                                    com.jeladastudios.ftsgeology.volcano.CompositeSlots.activity(seed, cx, cz))
                                    && com.jeladastudios.ftsgeology.volcano.CompositeSlots.kept(seed, cx, cz, heat);
                        })), full ? OPERATOR_THREAD : PlayerFinding.executor())
                .whenComplete((f, t) -> {
                    if (!full) PlayerFinding.end(source);
                })
                .thenAcceptAsync(cell -> {
                    long ms = (System.nanoTime() - started) / 1_000_000;
                    int[] counts = kept.counts();
                    if (cell == null) {
                        GeysersMod.LOGGER.info("No small volcano slot ({}) within {} rings of {} {}, {} ms; record {} slots, {} built",
                                filter, SLOT_RINGS, at.getX(), at.getZ(), ms, counts[0], counts[1]);
                        if (!building) {
                            source.sendFailure(Component.translatable("command.fts_geology.find_volcano.not_building", what));
                            return;
                        }
                        source.sendFailure(Component.translatable("command.fts_geology.find_volcano.none", what,
                                String.valueOf(SLOT_RINGS * com.jeladastudios.ftsgeology.volcano.CompositeSlots.SLOT_CELL),
                                String.valueOf(com.jeladastudios.ftsgeology.volcano.CompositeSlots.SLOT_CELL)));
                        return;
                    }
                    var cone = kept.get(cell[0], cell[1]);
                    int x = cone != null ? cone.x() : cell[2], z = cone != null ? cone.z() : cell[3];
                    int distance = (int) Math.round(Math.hypot(x - at.getX(), z - at.getZ()));
                    var rolled = cone != null ? cone.activity()
                            : com.jeladastudios.ftsgeology.volcano.CompositeSlots.activity(seed, cell[0], cell[1]);
                    // Also to the log, for a console over RCON, which never sees the reply.
                    GeysersMod.LOGGER.info("Nearest small volcano slot ({}): cell {} {}, {} at {} {}{}, {} blocks away, {} ms; record {} slots, {} built{}",
                            filter, cell[0], cell[1], cone != null ? "built " + cone.activity() + " " + cone.type()
                                    : "not recorded, rolled " + rolled, x, z, cone != null ? " summit " + cone.summitY() : "",
                            distance, ms, counts[0], counts[1], full ? "" : ", for " + source.getTextName() + ", told roughly");
                    Component kind = cone != null ? smallKind(cone.type(), cone.activity())
                            : Component.translatable("command.fts_geology.find_volcano.what." + rolled.name().toLowerCase(Locale.ROOT));
                    if (!full) {
                        source.sendSuccess(() -> PlayerFinding.answer("command.fts_geology.find", kind,
                                x - at.getX(), z - at.getZ()), false);
                        return;
                    }
                    if (cone != null) {
                        source.sendSuccess(() -> Component.translatable("command.fts_geology.find_volcano.built", kind,
                                x, z, cone.summitY(), cone.magnitude(), distance).withStyle(ChatFormatting.GREEN), false);
                    } else {
                        source.sendSuccess(() -> Component.translatable("command.fts_geology.find_volcano.unbuilt", kind,
                                x, z, distance).withStyle(ChatFormatting.YELLOW), false);
                        if (rolled != com.jeladastudios.ftsgeology.volcano.VolcanoActivity.ACTIVE) {
                            source.sendSuccess(() -> Component.translatable("command.fts_geology.find_volcano.strato_only")
                                    .withStyle(ChatFormatting.GRAY), false);
                        }
                    }
                    source.sendSuccess(() -> Component.translatable("command.fts_geology.find_volcano.record",
                            counts[0], counts[1]).withStyle(ChatFormatting.GRAY), false);
                    // Beside the summit rather than on it: an unbuilt slot's cone is raised once its chunk generates.
                    if (teleport) SiteTeleport.request(source, level, x + SLOT_TP_OFFSET, z);
                }, level.getServer())
                .exceptionally(t -> {
                    source.sendFailure(Component.translatable("command.fts_geology.search_failed_s", t));
                    return null;
                });
        return 1;
    }

    /**
     * A slot cell found, with the place its cone will stand at if its chunk is not made yet: the slot's point, or its seat
     * off the rivers (CONE_RIVERS, SurfaceFeatures.slotSeat). On the search's thread, as it may wait for the rivers there.
     */
    private static int[] withSeat(ServerLevel level, com.jeladastudios.ftsgeology.volcano.SmallVolcanoes kept, int[] cell) {
        if (cell == null) return null;
        int[] at = kept.get(cell[0], cell[1]) == null && com.jeladastudios.ftsgeology.volcano.ConeGround.on()
                ? com.jeladastudios.ftsgeology.worldgen.SurfaceFeatures.slotSeat(level, cell[0], cell[1])
                : com.jeladastudios.ftsgeology.volcano.CompositeSlots.slot(level.getSeed(), cell[0], cell[1]);
        return new int[] {cell[0], cell[1], at[0], at[1]};
    }

    /** How far east of a small volcano's summit {@code find volcano tp} sets the player down, in blocks. */
    static final int SLOT_TP_OFFSET = 32;

    /** A small cone's kind for chat: its shape, and how alive it is when not active. */
    static Component smallKind(VolcanoType type, com.jeladastudios.ftsgeology.volcano.VolcanoActivity activity) {
        Component kind = Component.translatable("volcano.fts_geology.kind." + type.name().toLowerCase(Locale.ROOT));
        return activity != com.jeladastudios.ftsgeology.volcano.VolcanoActivity.ACTIVE
                ? Component.translatable("volcano.fts_geology.activity." + activity.name().toLowerCase(Locale.ROOT), kind)
                : kind;
    }

    /** The volcano search running now, if any. */
    private static final java.util.concurrent.atomic.AtomicReference<FieldSearch> FIELD_SEARCH =
            new java.util.concurrent.atomic.AtomicReference<>();

    /** The volcano search's own thread, for another command's search of the volcano field (CalderaPreview.plinian). */
    public static java.util.concurrent.Executor fieldThread() {
        return FIELD_THREAD;
    }

    /** The thread a volcano search runs on; one search waits for the last to wind down. */
    private static final java.util.concurrent.ExecutorService FIELD_THREAD =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "FTs Geology volcano search lead");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });

    /** A volcano search: whether it has been called off, and word in chat now and then of how far out it has got. */
    private static final class FieldSearch implements VolcanoField.Watch {
        /** Between two words of progress at least this long, ms: a quick search says nothing. */
        private static final long EVERY_MS = 5000;

        private final CommandSourceStack source;
        private final ServerLevel level;
        private final int rings;
        private volatile boolean stopped;
        private long last = System.currentTimeMillis();

        FieldSearch(CommandSourceStack source, ServerLevel level, int rings) {
            this.source = source;
            this.level = level;
            this.rings = rings;
        }

        void stop() {
            stopped = true;
            level.getServer().execute(() -> source.sendFailure(
                    Component.translatable("command.fts_geology.field.superseded")));
        }

        @Override
        public boolean stopped() {
            return stopped || !level.getServer().isRunning();
        }

        /**
         * Before each cell and each of its probes: while the server has fallen behind, or has not ticked for a while --
         * held up in a tick, waiting for a chunk the generator's workers have not finished -- the search waits, at most
         * so long at a time, and the workers have the processor ({@link ServerPace}). Costs nothing while the server
         * keeps time.
         */
        @Override
        public void pace() {
            pace.pace(level.getServer(), this::stopped);
        }

        private final ServerPace pace = new ServerPace();

        @Override
        public void ring(int done, int of) {
            long now = System.currentTimeMillis();
            if (done >= of || now - last < EVERY_MS) return;
            last = now;
            // How far out the rings searched reach, in blocks.
            int blocks = (int) Math.round((done + 0.5) * VolcanoField.cell());
            level.getServer().execute(() -> source.sendSuccess(() -> Component.translatable(
                    "command.fts_geology.field.progress", blocks, done + 1, of + 1).withStyle(ChatFormatting.GRAY), false));
        }
    }

    /** What a site is, for chat: its kind, and on land or a live island how alive it is. */
    static Component kindName(VolcanoField.Site site) {
        Component kind = Component.translatable("volcano.fts_geology.kind." + site.kindKey());
        com.jeladastudios.ftsgeology.volcano.VolcanoActivity a = site.activity();
        boolean shown = site.setting() == com.jeladastudios.ftsgeology.volcano.VolcanoSetting.LAND
                || site.setting() == com.jeladastudios.ftsgeology.volcano.VolcanoSetting.ISLAND;
        return shown && a != com.jeladastudios.ftsgeology.volcano.VolcanoActivity.ACTIVE
                ? Component.translatable("volcano.fts_geology.activity." + a.name().toLowerCase(Locale.ROOT), kind)
                : kind;
    }

    /**
     * Measures the steps in the ground across the nearest generated large volcano, separately for
     * neighbouring columns inside one chunk and for neighbours either side of a chunk border.
     *
     * <p>The body is written a chunk at a time, in whatever order the chunks come, so this is the test
     * of whether it came out as one mountain. If any chunk worked something out differently from its
     * neighbour, the steps across borders come out larger than the ones inside chunks.</p>
     */
    static int fieldSeams(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        VolcanoField.Found found = VolcanoField.nearest(level, at.getX(), at.getZ(), 1, null);
        long[] inside = new long[3], border = new long[3];    // pairs, total step, steps of 4 or more
        // A digest of every height measured. The same seed generated in a different chunk order has
        // to give the same number, which is a stricter test than the steps: it would catch a chunk
        // that is wrong all over rather than only at its edges.
        long digest = 0;
        int columns = 0;
        // The same counts in four rings out from the summit, logged, so a seam can be traced to a part.
        long[][] bands = new long[4][4];   // pairs inside, steps of 4+ inside, pairs across, steps across
        if (found.site() != null) {
            VolcanoField.Site s = found.site();
            int r = Math.min(s.edificeReach(), 240);
            for (int x = s.x() - r; x < s.x() + r; x++) {
                for (int z = s.z() - r; z < s.z() + r; z++) {
                    double d = Math.hypot(x - s.x(), z - s.z());
                    // The summit, its vents and chimneys are cut live and are meant to be steep.
                    if (d > s.edificeReach() || d < 80) continue;
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) continue;
                    int here = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, x, z);
                    if (here == Integer.MIN_VALUE) continue;
                    digest = digest * 0x100000001B3L ^ (x * 73856093L ^ z * 19349663L ^ here);
                    columns++;
                    int band = Math.min(3, (int) ((d - 80) / Math.max(1.0, s.edificeReach() - 80) * 4));
                    boolean acrossX = ((x + 1) & 15) == 0, acrossZ = ((z + 1) & 15) == 0;
                    tally(bands[band], seam(level, x + 1, z, here, acrossX ? border : inside), acrossX);
                    tally(bands[band], seam(level, x, z + 1, here, acrossZ ? border : inside), acrossZ);
                }
            }
            for (int b = 0; b < 4; b++) {
                long[] t = bands[b];
                com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(
                        "Seams ring {} of 4: inside {} pairs, {} per thousand of 4+; across borders {} pairs, {} per thousand",
                        b + 1, t[0], dec(t[0] == 0 ? 0 : 1000.0 * t[1] / t[0], 1),
                        t[2], dec(t[2] == 0 ? 0 : 1000.0 * t[3] / t[2], 1));
            }
        }
        if (inside[0] == 0 || border[0] == 0) {
            source.sendFailure(Component.translatable("command.fts_geology.field.no_seams"));
            return 0;
        }
        VolcanoField.Site s = found.site();
        final String sum = Long.toHexString(digest);
        final int measured = columns;
        source.sendSuccess(() -> Component.translatable("command.fts_geology.field.seams",
                kindName(s), s.x(), s.z(),
                inside[0], dec((double) inside[1] / inside[0], 2), dec(1000.0 * inside[2] / inside[0], 1),
                border[0], dec((double) border[1] / border[0], 2), dec(1000.0 * border[2] / border[0], 1),
                sum, measured), false);
        return 1;
    }

    /** Counts one neighbouring pair into {@code into}; returns the step, or -1 if there was none to measure. */
    static int seam(ServerLevel level, int x, int z, int here, long[] into) {
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) return -1;
        int there = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, x, z);
        if (there == Integer.MIN_VALUE) return -1;
        int step = Math.abs(there - here);
        into[0]++;
        into[1] += step;
        if (step >= 4) into[2]++;
        return step;
    }

    private static void tally(long[] band, int step, boolean across) {
        if (step < 0) return;
        int i = across ? 2 : 0;
        band[i]++;
        if (step >= 4) band[i + 1]++;
    }
}
