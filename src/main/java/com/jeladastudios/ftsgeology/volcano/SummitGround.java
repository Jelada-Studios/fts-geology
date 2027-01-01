// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.network.CalderaGroundPacket;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.volcano.preview.CalderaGround;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * The lie of the land round a small eruption's summit, coarse, for the clients to hide its bombs' trails behind hills
 * with (ClientVolcanoBombs, through ClientCalderaGround as the caldera's ground is).
 *
 * <p>The client tests each puff of a trail against the ground on the line to it: the blocks round the eye, the chunks
 * it holds, and past them only what the server has told it. A viewer a few hundred blocks off holds a dozen chunks
 * round them; a ridge between them and the mountain past those was not there, and under a shader pack (which leaves
 * the puffs' depth test to the mod's own) a trail behind it showed through it. So as an eruption begins, the ground
 * round its summit, {@link #MARGIN} blocks past where its bombs come down, goes to everyone near enough to be told of
 * its bombs: {@link #CELL} blocks between heights, a few thousand heights in all, as the caldera's coarse squares go
 * (CalderaGroundPacket, as its layer {@link CalderaGroundPacket#SUMMIT}).</p>
 *
 * <p>The heights are the server's loaded chunks' own (the ground's top, leaves left out), read once on the server's
 * thread when the eruption is first seen erupting: some two or three thousand heightmap reads, no block read and no
 * chunk loaded. A column not loaded is sent as unknown, and the client reads no ground there. The square is kept while
 * the eruption goes on and let go {@link #KEPT} ticks after it was last told of, so the next eruption reads the
 * ground afresh.</p>
 */
public final class SummitGround {

    /** Blocks between heights; blocks past the bombs' reach the square goes on; heights a side at the most. */
    public static final int CELL = 16, MARGIN = 96, MOST_CELLS = 81;
    /** Ticks after an eruption was last told of that its square is let go. */
    private static final int KEPT = 200;
    /**
     * A waking summit's square: finer and smaller, {@link #WAKING_CELL} blocks between heights and
     * {@link #WAKING_CELLS} a side (64 blocks each way from the vent), read again every {@link #WAKING_AGAIN} ticks.
     */
    public static final int WAKING_CELL = 4, WAKING_CELLS = 33, WAKING_AGAIN = 600;
    /** How far off a waking summit's square is sent, blocks: as far as its smoke is told of (ModNetwork's eruption range). */
    private static final double WAKING_SEEN = 1024.0;

    private record Key(net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> dimension, long summit) {}

    private static final class Square {
        final ServerLevel level;
        final CalderaGroundPacket packet;
        final IntOpenHashSet told = new IntOpenHashSet(4);
        long lastNeeded;
        /** When it was read (a waking summit's is read again now and then, as its chunks come in). */
        long readAt;

        Square(ServerLevel level, CalderaGroundPacket packet) {
            this.level = level;
            this.packet = packet;
        }
    }

    private static final Map<Key, Square> SQUARES = new HashMap<>();

    private SummitGround() {}

    /** Heights a side of a square that reaches {@code reach} blocks from its summit and {@link #MARGIN} on: odd. */
    public static int cells(double reach) {
        int half = (int) Math.ceil((Math.max(0, reach) + MARGIN) / CELL);
        return Math.min(MOST_CELLS, 2 * half + 1);
    }

    /**
     * Every tick of a small eruption: its square read the first time, and once a second sent to whoever near enough to
     * be told of its bombs has not had it. {@code reach}: how far from the vent its bombs come down, blocks.
     */
    public static void erupting(ServerLevel level, BlockPos summit, double reach) {
        long now = level.getGameTime();
        Key key = new Key(level.dimension(), summit.asLong());
        Square square = SQUARES.get(key);
        // A square from an eruption of this summit gone quiet longer than KEPT is the ground as it was then: read again.
        // So is the small fine one of its waking (waking): the eruption's reaches as far as its bombs do.
        if (square != null && (stale(now, square.lastNeeded) || square.packet.cell() != CELL)) {
            SQUARES.remove(key);
            square = null;
        }
        if (square == null) {
            forgetOld(level, now);
            square = new Square(level, read(level, summit, cells(reach)));
            SQUARES.put(key, square);
            offerAll(level, summit, square, VolcanoEruption.BOMB_SEEN);
        } else if (now % 20 == 0) {
            offerAll(level, summit, square, VolcanoEruption.BOMB_SEEN);
        }
        square.lastNeeded = now;
    }

    /**
     * Once a second of a volcano restless or rumbling, not yet erupting: the ground close round its vent, for the
     * clients to hide its crater's smoke and ash puffs behind its own rim with (client.VolcanoSigns.clearOver). They
     * are the game's particles, hidden only by the terrain the game itself drew; seen from some hundreds of blocks
     * off, with the summit drawn by Distant Horizons, the smoke rising inside the crater stood on the near rim's
     * outer slope. The square is the crater and its rim: the chunks the waking volcano holds (its own and the ring
     * round it) and whatever a player near has loaded; the highest ground of each cell, since a rim's crest is
     * narrow. Read again every half minute, as the held chunks come in; an erupting summit's own square takes its
     * place (erupting).
     */
    public static void waking(ServerLevel level, BlockPos summit) {
        long now = level.getGameTime();
        Key key = new Key(level.dimension(), summit.asLong());
        Square square = SQUARES.get(key);
        // An eruption's square still held (it has just ended): that one serves.
        if (square != null && square.packet.cell() == CELL && !stale(now, square.lastNeeded)) return;
        if (square == null || square.packet.cell() != WAKING_CELL || now - square.readAt >= WAKING_AGAIN || now < square.readAt) {
            forgetOld(level, now);
            square = new Square(level, readFine(level, summit));
            square.readAt = now;
            SQUARES.put(key, square);
        }
        offerAll(level, summit, square, WAKING_SEEN);
        square.lastNeeded = now;
    }

    /** The waking square: the highest ground of each cell's columns, CalderaGround.UNKNOWN where none is loaded. */
    static CalderaGroundPacket readFine(ServerLevel level, BlockPos summit) {
        int cells = WAKING_CELLS, cell = WAKING_CELL;
        short[] heights = new short[cells * cells];
        int ox = summit.getX(), oz = summit.getZ();
        for (int j = 0; j < cells; j++) {
            int z0 = CalderaGround.column(oz, j, cells, cell) - cell / 2;
            for (int i = 0; i < cells; i++) {
                int x0 = CalderaGround.column(ox, i, cells, cell) - cell / 2;
                int top = Integer.MIN_VALUE;
                for (int dz = 0; dz < cell; dz++) {
                    for (int dx = 0; dx < cell; dx++) {
                        int x = x0 + dx, z = z0 + dz;
                        LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                        if (chunk != null) top = Math.max(top, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1);
                    }
                }
                heights[j * cells + i] = top == Integer.MIN_VALUE ? CalderaGround.UNKNOWN
                        : (short) Math.max(CalderaGround.UNKNOWN + 1, Math.min(Short.MAX_VALUE, top));
            }
        }
        return new CalderaGroundPacket(summit.asLong(), CalderaGroundPacket.SUMMIT, ox, oz, cells, cell, heights);
    }

    /** A player about to be told of a bomb from this summit: its square first, if there is one and they lack it. */
    public static void offer(ServerLevel level, BlockPos summit, ServerPlayer player) {
        Square square = SQUARES.get(new Key(level.dimension(), summit.asLong()));
        if (square != null && square.told.add(player.getId())) ModNetwork.sendTo(player, square.packet);
    }

    private static void offerAll(ServerLevel level, BlockPos summit, Square square, double reach) {
        double r2 = reach * reach;
        for (ServerPlayer p : level.players()) {
            if (p.distanceToSqr(summit.getX() + 0.5, summit.getY(), summit.getZ() + 0.5) > r2) continue;
            if (square.told.add(p.getId())) ModNetwork.sendTo(p, square.packet);
        }
    }

    /**
     * Whether a square last needed then is past keeping now: not told of for {@link #KEPT} ticks, or from a time after
     * now (the world's clock set back). A square was only let go when another summit's was made; the same volcano
     * erupting again later took up its old heights, the ground its last eruption had changed unread, and the players
     * told then were not told again.
     */
    static boolean stale(long now, long lastNeeded) {
        return now - lastNeeded > KEPT || now < lastNeeded;
    }

    /** Lets go the squares of this level's eruptions not told of for {@link #KEPT} ticks. */
    private static void forgetOld(ServerLevel level, long now) {
        for (Iterator<Square> it = SQUARES.values().iterator(); it.hasNext(); ) {
            Square s = it.next();
            if (s.level == level && stale(now, s.lastNeeded)) it.remove();
        }
    }

    /**
     * A player gone to another level or respawned: no longer counted as having any square. The client lets its squares
     * go when its level changes and keeps only a few, while the server remembered by the player's id, which a respawn
     * and a change of dimension keep; such a player was never sent the square again.
     */
    public static void forgetPlayer(ServerPlayer player) {
        int id = player.getId();
        for (Square s : SQUARES.values()) s.told.remove(id);
    }

    /** A world closed: every square let go. */
    public static void forgetAll() {
        SQUARES.clear();
    }

    /**
     * The square round a summit: {@code cells} heights a side, {@link #CELL} blocks apart, centred on the summit's
     * column; the ground's top as a heightmap has it (the first block over it), or CalderaGround.UNKNOWN where the
     * chunk is not loaded.
     */
    static CalderaGroundPacket read(ServerLevel level, BlockPos summit, int cells) {
        short[] heights = new short[cells * cells];
        int ox = summit.getX(), oz = summit.getZ();
        for (int j = 0; j < cells; j++) {
            int z = CalderaGround.column(oz, j, cells, CELL);
            for (int i = 0; i < cells; i++) {
                int x = CalderaGround.column(ox, i, cells, CELL);
                // Only a chunk loaded whole: one still loading is not waited for.
                LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
                heights[j * cells + i] = chunk == null ? CalderaGround.UNKNOWN : (short) Math.max(CalderaGround.UNKNOWN + 1,
                        Math.min(Short.MAX_VALUE, chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x & 15, z & 15) + 1));
            }
        }
        return new CalderaGroundPacket(summit.asLong(), CalderaGroundPacket.SUMMIT, ox, oz, cells, CELL, heights);
    }
}
