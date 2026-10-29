package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.PlayerRespawnLogic;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * Where a new relief world puts its spawn. Vanilla takes the point its climate says is inland and looks round it for
 * grass; the relief world's land and sea are its own, and in four seeds of twenty that point lay out at sea, the spawn
 * on the water or on sea ice over deep water (round 191). Where the ground at vanilla's point is under the sea, the
 * nearest dry, level ground is found from the terrain itself, and vanilla's look for grass is made round it instead.
 * Only once, when the world is made: no ground changes.
 */
@EventBusSubscriber(modid = GeysersMod.MODID)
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
        // As vanilla does round its point: the first chunk, spiralling out, with grass to stand on.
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
        event.setCanceled(true);
        GeysersMod.LOGGER.info("Relief spawn: {}, {} lies at sea (ground at y {}); spawn moved to dry ground at {}", start.getX(),
                start.getZ(), (int) Math.floor(ReliefGround.groundAt(start.getX(), start.getZ())),
                event.getSettings().getSpawnPos().getX() + ", " + event.getSettings().getSpawnPos().getZ());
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
    private static boolean dry(int x, int z, int sea) {
        double here = ReliefGround.groundAt(x, z);
        if (here <= sea + 1 || here > sea + HIGHEST) return false;
        int[][] d = {{AROUND, 0}, {-AROUND, 0}, {0, AROUND}, {0, -AROUND}, {AROUND, AROUND}, {-AROUND, -AROUND}, {AROUND, -AROUND}, {-AROUND, AROUND}};
        for (int[] e : d) {
            double y = ReliefGround.groundAt(x + e[0], z + e[1]);
            if (y <= sea || Math.abs(y - here) > LEVEL) return false;
        }
        return true;
    }
}
