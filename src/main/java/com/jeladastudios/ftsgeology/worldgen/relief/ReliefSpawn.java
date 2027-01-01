// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.PlayerRespawnLogic;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Where a new relief world puts its spawn. Vanilla takes the point its climate says is inland and looks round it for
 * grass; the relief world's land and sea are its own, and in four seeds of twenty that point lay out at sea, the spawn
 * on the water or on sea ice over deep water (round 191). Where the ground at vanilla's point is under the sea, the
 * nearest dry, level ground is found from the terrain itself, and vanilla's look for grass is made round it instead.
 * Only once, when the world is made: no ground changes.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ReliefSpawn {

    private ReliefSpawn() {}

    /**
     * How far apart the points looked at lie, and how far out the look goes, in blocks. One seed's spawn lay in an
     * ocean six kilometres across every way; the look goes out over the broad ground, which is quick to ask.
     */
    private static final int STEP = 128, REACH = 32768;
    /** How far round a point the broad ground is read to take it for land, and how much it may rise or fall there. */
    private static final int COARSE_AROUND = 24, COARSE_LEVEL = 8;
    /** How far round a point the ground is read to call it dry and level, and how much it may rise or fall there. */
    private static final int AROUND = 12, LEVEL = 4;
    /** How far round a point the broad ground took for land the true ground is tried, and how many such points at most. */
    private static final int NEAR = 32, CANDIDATES = 64;
    /**
     * How far under the sea's level the ground at vanilla's point must lie to count as sea, and how high over it the
     * ground found instead may stand: one seed's spawn moved off a river onto a snowfield at y 382.
     */
    private static final int SEA_DEPTH = 3, HIGHEST = 120;

    @SubscribeEvent
    public static void onCreateSpawn(LevelEvent.CreateSpawnPosition event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !Level.OVERWORLD.equals(level.dimension()) || !Relief.active()) return;
        // The true ground, not the server thread's blunt reading off light tiles: that one put dry land at a point of
        // seed 31337 where the sea is a hundred blocks deep.
        ServerThreadGround.enterExact();
        try {
            StartPlace kind = ReliefStartPlace.take();
            if (kind != StartPlace.RANDOM) {
                if (start(event, level, kind)) return;
            }
            place(event, level);
        } finally {
            ServerThreadGround.exitExact();
        }
    }

    private static void place(LevelEvent.CreateSpawnPosition event, ServerLevel level) {
        int sea = level.getSeaLevel();
        BlockPos start = level.getChunkSource().randomState().sampler().findSpawnPosition();
        // Vanilla's own look finds the grass unless its point is out at sea: a river or a lake there is no sea, and the
        // shore near it vanilla finds itself.
        if (ReliefGround.groundAt(start.getX(), start.getZ()) > sea - SEA_DEPTH) return;
        BlockPos found = null;
        int tried = 0;
        for (int r = STEP; r <= REACH && found == null && tried < CANDIDATES; r += STEP) {
            // The ring at r, a point every STEP blocks along it, the nearest first.
            for (int i = -r; i < r && found == null && tried < CANDIDATES; i += STEP) {
                int[][] ring = {{start.getX() + i, start.getZ() - r}, {start.getX() + r, start.getZ() + i},
                        {start.getX() - i, start.getZ() + r}, {start.getX() - r, start.getZ() - i}};
                for (int[] p : ring) {
                    if (!land(p[0], p[1], sea)) continue;
                    tried++;
                    found = near(p[0], p[1], sea);
                    if (found != null) break;
                }
            }
        }
        if (found == null) {
            GeysersMod.LOGGER.warn("Relief spawn: no dry ground within {} blocks of {}, {}; the spawn stays where vanilla puts it",
                    REACH, start.getX(), start.getZ());
            return;
        }
        settle(event, level, found);
        event.setCanceled(true);
        GeysersMod.LOGGER.info("Relief spawn: {}, {} lies at sea (ground at y {}); spawn moved to dry ground at {}", start.getX(),
                start.getZ(), (int) Math.floor(ReliefGround.groundAt(start.getX(), start.getZ())),
                event.getSettings().getXSpawn() + ", " + event.getSettings().getZSpawn());
    }

    /**
     * A start place other than anywhere (round 402): the spawn near the ground asked for, true when one was found in
     * time. Else one line to the log and false, and the spawn goes where it would have gone.
     */
    private static boolean start(LevelEvent.CreateSpawnPosition event, ServerLevel level, StartPlace kind) {
        BlockPos start = level.getChunkSource().randomState().sampler().findSpawnPosition();
        long t0 = System.nanoTime();
        ReliefStartPlace.Found f = null;
        try {
            int[] point = ReliefStartPlace.takePoint();
            if (kind == StartPlace.MAP) {
                if (point != null) f = ReliefStartPlace.picked(level, point[0], point[1]);
            } else {
                f = ReliefStartPlace.find(level, kind, start.getX(), start.getZ());
            }
        } catch (RuntimeException e) {
            GeysersMod.LOGGER.error("Relief start place {}: search failed ({})", kind.id(), e.toString());
        }
        long ms = (System.nanoTime() - t0) / 1_000_000;
        if (f == null) {
            GeysersMod.LOGGER.warn("Relief start place {}: none found from {}, {} in {} ms ({}); the spawn goes where the world puts it",
                    kind.id(), start.getX(), start.getZ(), ms, ReliefStartPlace.note);
            ReliefStartPlace.keep(level, kind, null, start);
            return false;
        }
        settle(event, level, f.at());
        event.setCanceled(true);
        BlockPos spawn = new BlockPos(event.getSettings().getXSpawn(), event.getSettings().getYSpawn(), event.getSettings().getZSpawn());
        ReliefStartPlace.keep(level, kind, f, spawn);
        GeysersMod.LOGGER.info("Relief start place {}: spawn at {}, {}, {}, {} blocks from the {} at {}, {} ({} blocks from {}, {}), found in {} ms",
                kind.id(), spawn.getX(), spawn.getY(), spawn.getZ(),
                (int) Math.round(Math.hypot(spawn.getX() - f.fx(), spawn.getZ() - f.fz())), f.what(), f.fx(), f.fz(),
                (int) Math.round(Math.hypot(spawn.getX() - start.getX(), spawn.getZ() - start.getZ())), start.getX(), start.getZ(), ms);
        return true;
    }

    /** As vanilla does round its point: the first chunk, spiralling out, with grass to stand on. */
    private static void settle(LevelEvent.CreateSpawnPosition event, ServerLevel level, BlockPos found) {
        ChunkPos centre = new ChunkPos(found);
        event.getSettings().setSpawn(found, 0.0F);
        int dx = 0, dz = 0, sx = 0, sz = -1;
        for (int n = 0; n < 121; n++) {
            BlockPos at = PlayerRespawnLogic.getSpawnPosInChunk(level, new ChunkPos(centre.x + dx, centre.z + dz));
            if (at != null) {
                event.getSettings().setSpawn(at, 0.0F);
                break;
            }
            if (dx == dz || dx < 0 && dx == -dz || dx > 0 && dx == 1 - dz) {
                int t = sx;
                sx = -sz;
                sz = t;
            }
            dx += sx;
            dz += sz;
        }
        bonusChest(event, level);
    }

    /**
     * The bonus chest by the spawn, as vanilla lays it, in a world made with it on: the game stops short of laying it
     * once the spawn has been taken from it.
     */
    private static void bonusChest(LevelEvent.CreateSpawnPosition event, ServerLevel level) {
        if (!level.getServer().getWorldData().worldGenOptions().generateBonusChest()) return;
        BlockPos at = new BlockPos(event.getSettings().getXSpawn(), event.getSettings().getYSpawn(), event.getSettings().getZSpawn());
        try {
            level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.CONFIGURED_FEATURE)
                    .getHolder(net.minecraft.data.worldgen.features.MiscOverworldFeatures.BONUS_CHEST)
                    .ifPresent(f -> f.value().place(level, level.getChunkSource().getGenerator(), level.random, at));
        } catch (RuntimeException e) {
            GeysersMod.LOGGER.error("Relief spawn: the bonus chest at {} could not be laid", at.toShortString(), e);
        }
    }

    /** The point, or one a little way round it, where the true ground is dry and level; null if none is. */
    private static BlockPos near(int x, int z, int sea) {
        for (int ox = -NEAR; ox <= NEAR; ox += NEAR) {
            for (int oz = -NEAR; oz <= NEAR; oz += NEAR) {
                if (dry(x + ox, z + oz, sea)) return new BlockPos(x + ox, ReliefChunkGenerator.top(x + ox, z + oz) + 1, z + oz);
            }
        }
        return null;
    }

    /** Whether the broad ground round a point stands over the sea and is fairly level: land worth a closer look. */
    private static boolean land(int x, int z, int sea) {
        double here = ReliefGround.coarseAt(x, z);
        if (here <= sea + 2 || here > sea + HIGHEST) return false;
        int[][] d = {{COARSE_AROUND, 0}, {-COARSE_AROUND, 0}, {0, COARSE_AROUND}, {0, -COARSE_AROUND}};
        for (int[] e : d) {
            double y = ReliefGround.coarseAt(x + e[0], z + e[1]);
            if (y <= sea + 1 || Math.abs(y - here) > COARSE_LEVEL) return false;
        }
        return true;
    }

    /**
     * Whether the ground round a point stands over the sea, not high up a mountain, and is level enough to stand on.
     * The ground before the rivers are cut, so a river's channel does not count as the sea.
     */
    static boolean dry(int x, int z, int sea) {
        return dry(x, z, sea, HIGHEST);
    }

    /** {@link #dry(int, int, int)} with the height over the sea it may lie at given. */
    static boolean dry(int x, int z, int sea, int highest) {
        double here = ReliefGround.groundAt(x, z);
        if (here <= sea + 1 || here - sea > highest) return false;
        int[][] d = {{AROUND, 0}, {-AROUND, 0}, {0, AROUND}, {0, -AROUND}, {AROUND, AROUND}, {-AROUND, -AROUND}, {AROUND, -AROUND}, {-AROUND, AROUND}};
        for (int[] e : d) {
            double y = ReliefGround.groundAt(x + e[0], z + e[1]);
            if (y <= sea || Math.abs(y - here) > LEVEL) return false;
        }
        return true;
    }
}
