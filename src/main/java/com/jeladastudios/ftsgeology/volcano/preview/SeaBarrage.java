package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.network.VolcanoBombPacket;
import com.jeladastudios.ftsgeology.volcano.BombFlight;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BiomeTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Danger at sea (seaEruptions): players out on the open sea, swimming or aboard a ship (a boat,
 * Small Ships' ships, anything they ride), now and then find a volcanic island near them erupting as a Plinian eruption
 * does -- or, with no island near, a new volcano breaking the surface of the sea, as Surtsey did in 1963 -- and while it
 * goes on, besides the eruption's own bombs, bombs come down on the way each of them is going: just ahead of where they
 * will be, beside them, and now and then on them, so a ship under way has to steer through the splashes.
 *
 * <p>A bomb is aimed from where the player will be when it lands, worked out from how fast and which way they have been
 * moving (read from their place, not their motion, so a ship the client steers is read as well as a swimmer). It is
 * told to the clients as a small eruption's bomb is (VolcanoBombPacket, under a made-up id no entity has), so it is drawn
 * with the same smoke and hidden behind the same ground, and the server strikes where it comes down: in the water a
 * blast that throws up spray and harms what floats or swims near it (a ship included), on land the crater a great
 * eruption's bomb leaves.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class SeaBarrage {

    private SeaBarrage() {}

    /** How often players are looked at, ticks; how long one has to be out at sea before an eruption may come. */
    static final int LOOK = 200, AT_SEA_FOR = 600;
    /**
     * The chance at each look, once a player has been out half a minute, that an eruption begins round them: about
     * one in half an hour at sea. A moment drawn for each stay, as it was, met every voyage with one, and a server
     * whose players went out to sea was under bombs most of the time.
     */
    static final double CHANCE = 1.0 / 180.0;
    /** Ticks after one eruption at sea ends before another may begin: three game days. */
    static final long GAP = 72000;
    /** How near a volcanic island has to be to be the one that erupts, blocks; a new one rises this far out otherwise. */
    static final int ISLAND_REACH = 2500, NEW_NEAR = 900, NEW_FAR = 1600;
    /** How far from the vent players are aimed at, blocks. */
    static final int AIM_REACH = 3000;
    /** Ticks between the bombs aimed at one player, at least and at most. */
    static final int AIM_EVERY = 80, AIM_SPREAD = 80;
    /** Seconds after the main blast the aimed bombs begin, and before the scene's end they stop. */
    static final int AIM_FROM = 20, AIM_UNTIL = 90;
    /** How far ahead of or beside a player's coming place a bomb lands, blocks: never nearer than the least. */
    static final double LEAST = 7.0, AHEAD = 18.0, BESIDE = 16.0;
    /**
     * Of the bombs aimed at a player, the share that comes down on their coming place itself (within {@link #ON_THEM}
     * blocks), and the share that grazes them, {@link #GRAZE} blocks off; the rest land ahead or beside.
     */
    static final double HIT_SHARE = 0.05, GRAZE_SHARE = 0.10, ON_THEM = 2.0, GRAZE = 4.0;
    /** The blast of a bomb coming down, as an explosion's power; it breaks no blocks. */
    static final float BLAST = 3.0f;
    /** A new vent's open sea: its own floor this far under the sea at least, and round it this much of the sea floor. */
    static final int VENT_DEEP = 15, OPEN_RING_NEAR = 500, OPEN_RING_FAR = 1000, OPEN_LAND_MOST = 2;

    /** Where each player was, and how fast they have been going (blocks a tick), and since when they have been at sea. */
    static final class Track {
        double x, y, z, vx, vz;
        long seen = -1, seaSince = -1, nextAim, dueAt;
    }

    /** An eruption begun at sea: its vent, and the tick its scene began. */
    private record Barrage(BlockPos vent, long start) {}

    /** A bomb in the air: where and when it comes down, its id as the clients know it, and who was told. */
    private record Impact(long at, double x, double y, double z, int id, List<ServerPlayer> told, ServerPlayer aimedAt) {}

    private static final Map<UUID, Track> TRACKS = new HashMap<>();
    private static final Map<ServerLevel, Barrage> NOW = new HashMap<>();
    private static final List<Impact> AIR = new ArrayList<>();
    private static long lastEnd = Long.MIN_VALUE / 2;
    private static boolean searching;
    private static int nextId = -1_000_000;
    /** How many of an eruption's aimed bombs are told in the log, where they came down against where the player was. */
    private static int logged;
    static final int LOG_MOST = 12;

    @SubscribeEvent
    public static void onLevelTick(TickEvent.LevelTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.level instanceof ServerLevel level)
                || !Level.OVERWORLD.equals(level.dimension())) return;
        long now = level.getGameTime();
        strike(level, now);
        if (now % 20 == 0) track(level, now);
        Barrage b = NOW.get(level);
        if (b != null) {
            long end = b.start + EruptionProfile.PLINIAN.duration();
            // Its scene called off or replaced by another command: its bombs stop with it.
            if (now >= end || (now > b.start + 40 && !CalderaPreview.sceneLive(level))) {
                NOW.remove(level);
                lastEnd = now;
            } else {
                aimAll(level, b, now);
            }
        } else if (now % LOOK == 0 && !searching && now - lastEnd >= GAP && GeyserConfig.SEA_ERUPTIONS.get()
                && GeyserConfig.VOLCANO_ERUPTIONS.get()) {
            for (ServerPlayer p : level.players()) {
                Track t = TRACKS.get(p.getUUID());
                if (t == null || t.seaSince < 0 || now < t.dueAt) continue;
                if (level.random.nextDouble() >= CHANCE) continue;
                begin(level, p, null);
                break;
            }
        }
    }

    /** Each player's place and speed, every second, and whether they are out at sea. */
    private static void track(ServerLevel level, long now) {
        for (ServerPlayer p : level.players()) {
            Entity root = p.getRootVehicle();
            Track t = TRACKS.computeIfAbsent(p.getUUID(), k -> new Track());
            double x = root.getX(), z = root.getZ();
            if (t.seen >= 0 && now - t.seen > 0 && now - t.seen <= 60) {
                double dt = now - t.seen;
                // Smoothed a little, so one wave or one turn of the wheel does not throw the aim about.
                t.vx = 0.6 * t.vx + 0.4 * (x - t.x) / dt;
                t.vz = 0.6 * t.vz + 0.4 * (z - t.z) / dt;
            } else {
                t.vx = 0;
                t.vz = 0;
            }
            t.x = x;
            t.y = root.getY();
            t.z = z;
            t.seen = now;
            boolean sea = atSea(level, root) && !p.isSpectator();
            if (!sea) t.seaSince = -1;
            else if (t.seaSince < 0) {
                t.seaSince = now;
                t.dueAt = now + AT_SEA_FOR;
            }
        }
    }

    /** Whether an entity is on or in the open sea: water under it, the sea's own (an ocean, or deep water at sea level). */
    static boolean atSea(ServerLevel level, Entity e) {
        BlockPos p = e.blockPosition();
        boolean wet = false;
        for (int d = 0; d <= 2 && !wet; d++) wet = level.getFluidState(p.below(d)).is(FluidTags.WATER);
        if (!wet) return false;
        int sea = level.getSeaLevel();
        if (level.getBiome(p).is(BiomeTags.IS_OCEAN)) return true;
        return level.getFluidState(new BlockPos(p.getX(), sea - 6, p.getZ())).is(FluidTags.WATER);
    }

    /** Whether a volcano's own Plinian eruption waits to begin in the level and {@code source} is not the console. */
    private static boolean heldOff(ServerLevel level, CommandSourceStack source) {
        return CalderaPreview.naturalClaims(level)
                && (source == null || !com.jeladastudios.ftsgeology.command.CommandAccess.console(source));
    }

    /**
     * Begins an eruption near a player: of the nearest volcanic island within {@link #ISLAND_REACH}, looked for off the
     * server thread, or of a new volcano out at sea to one side of their way. {@code source}, if not null, is told how it
     * went (the command).
     */
    static void begin(ServerLevel level, ServerPlayer player, CommandSourceStack source) {
        if (CalderaPreview.sceneLive(level)) {
            if (source != null) source.sendFailure(Component.translatable("command.fts_geology.plinian.busy"));
            return;
        }
        // A volcano's own Plinian eruption waiting to begin: no sea eruption takes its turn (the console's may).
        if (heldOff(level, source)) {
            if (source != null) source.sendFailure(Component.translatable("command.fts_geology.plinian.locked"));
            return;
        }
        searching = true;
        int px = player.getBlockX(), pz = player.getBlockZ();
        Track t = TRACKS.get(player.getUUID());
        double heading = t != null && Math.hypot(t.vx, t.vz) > 0.05 ? Math.atan2(t.vz, t.vx) : level.random.nextDouble() * Math.PI * 2;
        long dice = level.random.nextLong();
        java.util.concurrent.CompletableFuture
                .supplyAsync(() -> {
                    var found = com.jeladastudios.ftsgeology.volcano.VolcanoField.nearest(level, px, pz, 1, null,
                            com.jeladastudios.ftsgeology.volcano.VolcanoSetting.ISLAND);
                    var site = found == null ? null : found.site();
                    if (site != null && site.chosen() && Math.hypot(site.x() - px, site.z() - pz) <= ISLAND_REACH) {
                        return new Object[]{site, null};
                    }
                    return new Object[]{null, openSea(level, px, pz, heading, new java.util.Random(dice))};
                }, com.jeladastudios.ftsgeology.command.FindCommands.fieldThread())
                .exceptionally(e -> new Object[]{null, null})
                .thenAcceptAsync(found -> {
                    searching = false;
                    if (CalderaPreview.sceneLive(level) || heldOff(level, source)) return;
                    var site = (com.jeladastudios.ftsgeology.volcano.VolcanoField.Site) found[0];
                    BlockPos at;
                    int ventY;
                    if (site != null) {
                        at = new BlockPos(site.x(), 0, site.z());
                        ventY = level.hasChunkAt(at)
                                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, site.x(), site.z())
                                : com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.ventHeight(level, site);
                    } else if (found[1] != null) {
                        at = (BlockPos) found[1];
                        ventY = level.getSeaLevel() + 2;
                    } else {
                        // No island near and no open sea round: none this time, another look in five minutes.
                        lastEnd = level.getGameTime() - GAP + 6000;
                        if (source != null) source.sendFailure(Component.translatable("fts_geology.sea_eruption.no_sea"));
                        return;
                    }
                    // The island is left whole: its summit is not blown off at sea.
                    BlockPos origin = CalderaPreview.beginPlinian(level, at, ventY, 0, false, site);
                    NOW.put(level, new Barrage(origin, level.getGameTime()));
                    logged = 0;
                    GeysersMod.LOGGER.info("Eruption at sea at {} ({}), near {}", origin, site != null ? "an island" : "a new vent",
                            player.getName().getString());
                    Component told = Component.translatable(site != null ? "fts_geology.sea_eruption.island"
                            : "fts_geology.sea_eruption.new").withStyle(net.minecraft.ChatFormatting.GOLD);
                    for (ServerPlayer p : level.players()) {
                        if (p.distanceToSqr(origin.getX(), p.getY(), origin.getZ()) <= (double) AIM_REACH * AIM_REACH) {
                            p.sendSystemMessage(told);
                        }
                    }
                    if (source != null) {
                        source.sendSuccess(() -> Component.translatable("command.fts_geology.plinian.start",
                                origin.getX(), origin.getY(), origin.getZ()), false);
                    }
                }, level.getServer());
    }

    /**
     * Where a new volcano may rise out at sea near a player: to one side of their way, some way out, over sea
     * floor well under the water, with open sea round it to a kilometre ({@link #OPEN_LAND_MOST} of sixteen points on
     * land at most), so its current runs over the water rather than over a coast someone lives on. Read from the
     * generator, loaded or not; null if no place will do. Off the server thread.
     * Tried at 900 to 1600 blocks out first, then further.
     */
    static BlockPos openSea(ServerLevel level, int px, int pz, double heading, java.util.Random rng) {
        int sea = level.getSeaLevel();
        var gen = level.getChunkSource().getGenerator();
        var rs = level.getChunkSource().randomState();
        for (int tries = 0; tries < 12; tries++) {
            double side = rng.nextBoolean() ? 1 : -1;
            double turn = heading + side * Math.toRadians(50 + 80 * rng.nextDouble());
            double far = NEW_NEAR + (NEW_FAR - NEW_NEAR + 400 * (tries / 6)) * rng.nextDouble();
            int x = px + (int) Math.round(Math.cos(turn) * far), z = pz + (int) Math.round(Math.sin(turn) * far);
            if (floor(level, gen, rs, x, z) > sea - VENT_DEEP) continue;
            int land = 0;
            for (int k = 0; k < 16 && land <= OPEN_LAND_MOST; k++) {
                double r = k < 8 ? OPEN_RING_NEAR : OPEN_RING_FAR, a = Math.PI * 2 * (k % 8) / 8 + (k < 8 ? 0 : Math.PI / 8);
                int sx = x + (int) Math.round(Math.cos(a) * r), sz = z + (int) Math.round(Math.sin(a) * r);
                if (floor(level, gen, rs, sx, sz) > sea - 2) land++;
            }
            if (land <= OPEN_LAND_MOST) return new BlockPos(x, 0, z);
        }
        return null;
    }

    /**
     * The ground or sea floor at a column as the generator lays it: in the relief world from its ground (a sum of
     * noises, cheap), elsewhere from the generator, which walks the whole noise column.
     */
    private static double floor(ServerLevel level, net.minecraft.world.level.chunk.ChunkGenerator gen,
                                net.minecraft.world.level.levelgen.RandomState rs, int x, int z) {
        if (com.jeladastudios.ftsgeology.worldgen.relief.Relief.active()) {
            return com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.groundAt(x, z);
        }
        return gen.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level, rs);
    }

    /** The bombs aimed at each player at sea near the vent, while the column stands. */
    private static void aimAll(ServerLevel level, Barrage b, long now) {
        long from = b.start + EruptionProfile.PLINIAN.ignition() + AIM_FROM * 20L;
        long until = b.start + EruptionProfile.PLINIAN.duration() - AIM_UNTIL * 20L;
        if (now < from || now > until) return;
        for (ServerPlayer p : level.players()) {
            Track t = TRACKS.get(p.getUUID());
            if (t == null || t.seaSince < 0 || now < t.nextAim || p.isSpectator()) continue;
            if (Math.hypot(t.x - b.vent.getX(), t.z - b.vent.getZ()) > AIM_REACH) continue;
            t.nextAim = now + AIM_EVERY + level.random.nextInt(AIM_SPREAD + 1);
            aim(level, p, t, b);
        }
    }

    /** One bomb at a player's way: thrown from the vent's column so it lands ahead of or beside where they will be. */
    private static void aim(ServerLevel level, ServerPlayer p, Track t, Barrage b) {
        RandomSource r = level.random;
        double fromX = b.vent.getX() + 0.5, fromY = b.vent.getY() + 24, fromZ = b.vent.getZ() + 0.5;
        double dist = Math.hypot(t.x - fromX, t.z - fromZ);
        int ticks = (int) Math.max(70, Math.min(170, dist / 9.0));
        // From where the player is now, not where they were at the last second's look.
        Entity root = p.getRootVehicle();
        Track now = new Track();
        now.x = root.getX();
        now.z = root.getZ();
        now.vx = t.vx;
        now.vz = t.vz;
        double roll = r.nextDouble();
        double[] spot = roll < HIT_SHARE
                ? onThem(now, ticks, r.nextDouble(), r.nextDouble())
                : target(now, ticks, r.nextDouble(), r.nextDouble(), r.nextDouble(), roll < HIT_SHARE + GRAZE_SHARE ? GRAZE : LEAST);
        double tx = spot[0], tz = spot[1];
        int bx = (int) Math.floor(tx), bz = (int) Math.floor(tz);
        double ty = level.hasChunk(bx >> 4, bz >> 4)
                ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz)
                : level.getSeaLevel();
        double[] v = throwFor(fromX, fromY, fromZ, tx, ty, tz, ticks);
        int id = nextId--;
        if (nextId > -10) nextId = -1_000_000;
        VolcanoBombPacket launch = VolcanoBombPacket.launch(id, fromX, fromY, fromZ, v[0], v[1], v[2], ticks, ty, 20,
                VolcanoBombPacket.NO_STYLE);
        List<ServerPlayer> told = new ArrayList<>();
        double seen = AIM_REACH + 600.0;
        for (ServerPlayer q : level.players()) {
            if (q.distanceToSqr(tx, q.getY(), tz) <= seen * seen || q.distanceToSqr(fromX, q.getY(), fromZ) <= seen * seen) {
                ModNetwork.sendTo(q, launch);
                told.add(q);
            }
        }
        AIR.add(new Impact(level.getGameTime() + ticks, tx, ty, tz, id, told, p));
    }

    /**
     * Where a bomb landing in {@code ticks} lands for a player going at {@code t}'s speed: their coming place, then ahead
     * of it along their way or beside it ({@code pick}, {@code a}, {@code b} in 0..1 choose which and how far), never
     * nearer it than {@code least}. A player standing still gets one on a ring round them.
     */
    static double[] target(Track t, int ticks, double pick, double a, double b, double least) {
        double cx = t.x + t.vx * ticks, cz = t.z + t.vz * ticks;
        double speed = Math.hypot(t.vx, t.vz);
        double ux, uz;
        if (speed > 0.05) {
            ux = t.vx / speed;
            uz = t.vz / speed;
        } else {
            double ang = a * Math.PI * 2;
            ux = Math.cos(ang);
            uz = Math.sin(ang);
            pick = 0.0;
        }
        double along, across;
        // A grazing one comes down at its least distance, not spread out from it.
        double spread = least < LEAST ? 0.15 : 1.0;
        if (pick < 0.5) {
            along = least + AHEAD * a * spread;
            across = (b - 0.5) * 8.0 * spread;
        } else {
            across = (b < 0.5 ? -1 : 1) * (least + 2 * spread + BESIDE * a * spread);
            along = (b - 0.5) * 12.0 * spread;
        }
        double x = cx + ux * along - uz * across, z = cz + uz * along + ux * across;
        double off = Math.hypot(x - cx, z - cz);
        if (off < least) {
            double k = off < 1e-6 ? 0 : least / off;
            x = off < 1e-6 ? cx + ux * least : cx + (x - cx) * k;
            z = off < 1e-6 ? cz + uz * least : cz + (z - cz) * k;
        }
        return new double[]{x, z};
    }

    /** A bomb on a player's coming place itself, within {@link #ON_THEM} blocks of it. */
    static double[] onThem(Track t, int ticks, double a, double b) {
        double ang = a * Math.PI * 2, r = ON_THEM * Math.sqrt(b);
        return new double[]{t.x + t.vx * ticks + Math.cos(ang) * r, t.z + t.vz * ticks + Math.sin(ang) * r};
    }

    /**
     * The throw ({@code vx, vy, vz}, blocks a tick, as BombFlight starts from) that brings a bomb from one place to
     * another in exactly {@code ticks}: a falling block's flight is linear in its throw, so each way is solved alone.
     */
    static double[] throwFor(double x0, double y0, double z0, double x1, double y1, double z1, int ticks) {
        double carry = BombFlight.carry(ticks);
        double vx = (x1 - x0) / carry, vz = (z1 - z0) / carry;
        double still = heightAfter(y0, 0.0, ticks), once = heightAfter(y0, 1.0, ticks);
        double vy = (y1 - still) / (once - still);
        return new double[]{vx, vy, vz};
    }

    private static double heightAfter(double y0, double vy, int ticks) {
        BombFlight f = new BombFlight(0, y0, 0, 0, vy, 0);
        for (int i = 0; i < ticks; i++) f.step();
        return f.y();
    }

    /** The bombs due this tick come down. */
    private static void strike(ServerLevel level, long now) {
        if (AIR.isEmpty()) return;
        for (Iterator<Impact> it = AIR.iterator(); it.hasNext(); ) {
            Impact i = it.next();
            if (i.at > now) continue;
            it.remove();
            int bx = (int) Math.floor(i.x), bz = (int) Math.floor(i.z);
            boolean loaded = level.hasChunk(bx >> 4, bz >> 4);
            double y = loaded ? level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz) : i.y;
            VolcanoBombPacket end = VolcanoBombPacket.end(loaded ? VolcanoBombPacket.LANDED : VolcanoBombPacket.LOST, i.id,
                    i.x, y, i.z);
            for (ServerPlayer p : i.told) {
                if (p.isAlive() && p.level() == level) ModNetwork.sendTo(p, end);
            }
            if (logged < LOG_MOST && i.aimedAt.isAlive()) {
                logged++;
                Entity root = i.aimedAt.getRootVehicle();
                GeysersMod.LOGGER.info("Sea bomb down at {} {} {} ({}), {} blocks from {}", (int) i.x, (int) y, (int) i.z,
                        loaded ? "loaded" : "not loaded", String.format(java.util.Locale.ROOT, "%.1f",
                                Math.hypot(root.getX() - i.x, root.getZ() - i.z)), i.aimedAt.getName().getString());
            }
            if (!loaded) continue;
            BlockPos at = BlockPos.containing(i.x, y - 1, i.z);
            boolean water = level.getFluidState(at).is(FluidTags.WATER);
            if (water) {
                level.sendParticles(ParticleTypes.SPLASH, i.x, y + 0.5, i.z, 120, 2.5, 1.0, 2.5, 0.4);
                level.sendParticles(ParticleTypes.CLOUD, i.x, y + 1.5, i.z, 40, 2.0, 2.5, 2.0, 0.08);
                level.sendParticles(ParticleTypes.BUBBLE_COLUMN_UP, i.x, y - 1, i.z, 60, 2.0, 1.5, 2.0, 0.2);
                level.playSound(null, i.x, y, i.z, SoundEvents.GENERIC_SPLASH, SoundSource.BLOCKS, 4.0f, 0.6f);
            } else {
                BombScar.land(level, at, 0.6);
            }
            // The blast: it breaks nothing, and harms what is near, a ship or a swimmer.
            level.explode(null, i.x, y + 0.5, i.z, BLAST, Level.ExplosionInteraction.NONE);
        }
    }

    @SubscribeEvent
    public static void onCommands(RegisterCommandsEvent event) {
        com.jeladastudios.ftsgeology.command.CommandAccess.register(event.getDispatcher(), Commands.literal("geology").requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                .then(Commands.literal("seabarrage").executes(ctx -> {
                    ServerPlayer p = ctx.getSource().getPlayerOrException();
                    if (!(p.level() instanceof ServerLevel level) || !Level.OVERWORLD.equals(level.dimension())) {
                        ctx.getSource().sendFailure(Component.translatable("fts_geology.sea_eruption.overworld"));
                        return 0;
                    }
                    if (searching) {
                        ctx.getSource().sendFailure(Component.translatable("fts_geology.sea_eruption.wait"));
                        return 0;
                    }
                    begin(level, p, ctx.getSource());
                    return 1;
                })));
    }

    /** Forgets a player who left: back at sea later, they are counted from then. */
    @SubscribeEvent
    public static void onLogout(net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
        TRACKS.remove(event.getEntity().getUUID());
    }

    /** Forgets what it knew: the server is stopping. */
    @SubscribeEvent
    public static void onStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        TRACKS.clear();
        NOW.clear();
        AIR.clear();
        searching = false;
        lastEnd = Long.MIN_VALUE / 2;
    }
}
