package com.jeladastudios.ftsgeology.command;

import com.mojang.brigadier.context.CommandContext;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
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
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        // A player without the full commands (PlayerFinding): one of the listed settings only, since an unknown word
        // spirals all the way out for nothing; no teleport; a wait between two searches and one such search at a time.
        final boolean full = PlayerFinding.full(source);
        if (!full) {
            if (teleport || !java.util.Arrays.asList(TectonicCommands.SETTINGS).contains(what)) {
                source.sendFailure(Component.translatable("command.fts_geology.find.unknown", what));
                return 0;
            }
            Component no = PlayerFinding.begin(source);
            if (no != null) {
                source.sendFailure(no);
                return 0;
            }
        }
        final long started = System.nanoTime();
        // A player's spiral gives way to a server that has fallen behind and stops when its budget is spent.
        final Spiral spiral = full ? null : new Spiral(level.getServer(), SearchBudget.seconds(PlayerFinding.workSeconds()));

        source.sendSuccess(() -> Component.translatable("command.fts_geology.searching_for_the_nearest_s", what)
                .withStyle(ChatFormatting.GRAY), false);

        // Searching outward can mean a hundred thousand plate samples before a rare setting turns
        // up, and doing that on the server thread stalled the game for seconds. It is pure maths
        // over the seed, so it runs on a worker and only the answer comes back.
        CompletableFuture
                .supplyAsync(() -> {
                    Hit hit = search(level, at, what, spiral);
                    // The generator's own surface there. The chunk is usually not loaded, and reading it would give
                    // the bottom of the world or build the chunk inside the tick.
                    if (hit == null) return null;
                    var oil = what.equals("oil") ? com.jeladastudios.ftsgeology.worldgen.PetroleumFields.nearest(level, hit.x(), hit.z(), 0) : null;
                    return new Located(hit, surfaceY(level, hit.x(), hit.z()), oil);
                }, full ? Util.backgroundExecutor() : PlayerFinding.executor())
                .whenComplete((f, t) -> {
                    if (!full) PlayerFinding.end(source);
                })
                .thenAcceptAsync(found -> {
                    if (found == null) {
                        // A player's search that ran out of time says how far out it looked, roughly.
                        if (spiral != null && spiral.budget.cut()) {
                            GeysersMod.LOGGER.info("No {} found for {} within {} blocks, stopped after {} ms", what,
                                    source.getTextName(), spiral.budget.reached(), (System.nanoTime() - started) / 1_000_000);
                            source.sendFailure(Component.translatable("command.fts_geology.find.cut", what,
                                    String.valueOf(RoughBearing.rounded(spiral.budget.reached()))));
                            return;
                        }
                        GeysersMod.LOGGER.info("No {} found, searched in {} ms", what, (System.nanoTime() - started) / 1_000_000);
                        // No Yellowstone is no matter of distance: the world has none, and why, as /geology yellowstone says.
                        source.sendFailure(what.equals("yellowstone")
                                ? com.jeladastudios.ftsgeology.volcano.preview.YellowstoneUnrest.none()
                                : Component.translatable("command.fts_geology.no_s_found_within_about_21000_blocks_try", what));
                        return;
                    }
                    Hit hit = found.hit();
                    long ms = (System.nanoTime() - started) / 1_000_000;
                    // Also to the log, for a console over RCON, which never sees the reply.
                    GeysersMod.LOGGER.info("Nearest {}: {} {} {}, {} blocks away, found in {} ms{}", what, hit.x(), found.y(), hit.z(),
                            hit.distance(), ms, full ? "" : " for " + source.getTextName() + ", told roughly");
                    if (full) source.sendSuccess(() -> Component.translatable("command.fts_geology.nearest_s_d_d_d_about_d_blocks_away", what, hit.x(), found.y(), hit.z(), hit.distance()).withStyle(ChatFormatting.GREEN), false);
                    else source.sendSuccess(() -> PlayerFinding.answer("command.fts_geology.find", what,
                            hit.x() - at.getX(), hit.z() - at.getZ()), false);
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

    /** A located setting: where it is and roughly how far away. */
    record Hit(int x, int z, int distance) {}

    /** A located setting and the generator's surface height there; for an oil field, the field. */
    record Located(Hit hit, int y, com.jeladastudios.ftsgeology.worldgen.PetroleumFields.Field oil) {}

    /** The generator's surface at a column, without loading or building its chunk. Safe off the server thread. */
    static int surfaceY(ServerLevel level, int x, int z) {
        return level.getChunkSource().getGenerator().getBaseHeight(x, z,
                net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE_WG, level,
                level.getChunkSource().randomState());
    }

    /**
     * A player's spiral (round 352): before each of its points it may wait for a server that has fallen behind
     * ({@link ServerPace}), and it stops once its {@link SearchBudget} is spent or the server shuts down, noting how far out
     * it had looked all the way round. An operator's spiral has none and runs as it always has, only stopping with the
     * server.
     */
    static final class Spiral {
        /** A look at the server's pace every so many points: a point costs a millisecond or two at the most. */
        private static final int PACE_EVERY = 32;

        private final MinecraftServer server;
        final SearchBudget budget;
        private final ServerPace pace = new ServerPace();
        private int points;

        Spiral(MinecraftServer server, SearchBudget budget) {
            this.server = server;
            this.budget = budget;
        }

        /** Before a point {@code done} blocks out of a full ring already looked at: whether to stop here. */
        boolean stop(int done) {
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
            int[] p = com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.nearest(level, at.getX(), at.getZ(), 40);
            return p == null ? null : new Hit(p[0], p[1], (int) Math.round(Math.hypot(p[0] - at.getX(), p[1] - at.getZ())));
        }
        // Yellowstone: one to a relief world, at its seed's place.
        if (what.equals("yellowstone")) {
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
        int step = 96;
        int maxRings = 220;                 // reaches out about 21k blocks
        for (int ring = 1; ring <= maxRings; ring++) {
            int r = ring * step;
            for (int i = 0; i < ring * 8; i++) {
                if (stop(level, spiral, r - step, i)) return null;
                double ang = (Math.PI * 2 * i) / (ring * 8);
                int x = at.getX() + (int) Math.round(Math.cos(ang) * r);
                int z = at.getZ() + (int) Math.round(Math.sin(ang) * r);
                if (matches(level, x, z, what)) return new Hit(x, z, r);
            }
        }
        return null;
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

    static boolean matches(ServerLevel level, int x, int z, String what) {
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
                    if (!level.hasChunk(x >> 4, z >> 4)) continue;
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
        if (!level.hasChunk(x >> 4, z >> 4)) return -1;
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
