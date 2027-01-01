// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.fml.ModList;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Chunks the mod has changed after they were made, waiting to be drawn again in Distant Horizons' far view
 * ({@link DhChunkRefresh}). A volcano raised by the igniter, by a command or by the world's own late building, a
 * summit finished or blown off: Distant Horizons had read those chunks as they were first made, and from far off the
 * mountain was not there, or stood whole after its summit had gone, until a player had walked through it again and
 * the chunks were saved. Each is asked for a few seconds after the last block was set, when its light is done, a few
 * a tick; a box of chunks may bring something to run when the last of it has been sent (the ticket that kept it
 * loaded let go).
 *
 * <p>The server's thread only. Nothing without Distant Horizons.</p>
 */
public final class DhRefreshQueue {

    private DhRefreshQueue() {}

    /** Ticks from the change to the asking (the light engine's time), chunks asked for a tick, and the most a box may hold. */
    static final int DELAY = 100, PER_TICK = 8, MOST = 1024;
    /** Ticks a box's ground is kept after its last chunk was asked for: Distant Horizons reads it on its own threads. */
    private static final int KEEP = 40;

    private static final class Box {
        final ServerLevel level;
        final int x0, z0, x1, z1;
        final long due;
        final Runnable after;
        int at, asked;
        long sentAt = -1;

        Box(ServerLevel level, int x0, int z0, int x1, int z1, long due, Runnable after) {
            this.level = level;
            this.x0 = x0;
            this.z0 = z0;
            this.x1 = x1;
            this.z1 = z1;
            this.due = due;
            this.after = after;
        }

        int count() {
            return (x1 - x0 + 1) * (z1 - z0 + 1);
        }
    }

    private static final Deque<Box> BOXES = new ArrayDeque<>();
    private static Boolean present;
    private static long sent;

    /** Whether there is a far view to redraw at all. */
    public static boolean on() {
        if (present == null) present = ModList.get().isLoaded("distanthorizons");
        return present;
    }

    /** The chunks a box of blocks touches: the corners, as chunk coordinates. */
    static int[] chunks(int x, int z, int reach) {
        return new int[]{(x - reach) >> 4, (z - reach) >> 4, (x + reach) >> 4, (z + reach) >> 4};
    }

    /**
     * The chunks within {@code reach} blocks of a place, to be asked for {@link #DELAY} ticks from now; {@code after}
     * is run once they have been (or at once, where there is nothing to ask: no Distant Horizons, or a box too big).
     */
    public static void add(ServerLevel level, int x, int z, int reach, Runnable after) {
        int[] c = chunks(x, z, reach);
        Box box = new Box(level, c[0], c[1], c[2], c[3], level.getServer().getTickCount() + DELAY, after);
        if (!on() || box.count() > MOST) {
            if (after != null) after.run();
            return;
        }
        BOXES.add(box);
    }

    /** One chunk, to be asked for {@link #DELAY} ticks from now. */
    public static void add(ServerLevel level, int cx, int cz) {
        if (!on()) return;
        BOXES.add(new Box(level, cx, cz, cx, cz, level.getServer().getTickCount() + DELAY, null));
    }

    /** Asks for what is due, a few chunks a tick. */
    public static void tick(MinecraftServer server) {
        QuakeFarView.tick(server);
        if (BOXES.isEmpty()) return;
        long now = server.getTickCount();
        int budget = PER_TICK;
        while (budget > 0 && !BOXES.isEmpty()) {
            Box b = BOXES.peek();
            if (now < b.due) return;
            int w = b.x1 - b.x0 + 1, n = b.count();
            while (budget > 0 && b.at < n) {
                int cx = b.x0 + b.at % w, cz = b.z0 + b.at / w;
                b.at++;
                // One that is not loaded any more was saved as it went, and Distant Horizons read it then.
                LevelChunk chunk = b.level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                DhChunkRefresh.refresh(b.level, chunk);
                sent++;
                b.asked++;
                budget--;
            }
            if (b.at < n) return;
            if (b.sentAt < 0) b.sentAt = now;
            if (b.after != null && now - b.sentAt < KEEP) return;
            BOXES.poll();
            if (b.after != null) {
                b.after.run();
                com.jeladastudios.ftsgeology.util.Diagnostics.info("Far view: {} changed chunks sent to Distant Horizons round chunk {}, {} ({} refused so far)",
                        b.asked, (b.x0 + b.x1) / 2, (b.z0 + b.z1) / 2, DhChunkRefresh.refusedSinceLast());
            }
        }
    }

    /** Lets go of everything waiting, as a server stops: each box's own ending is still run. */
    public static void clear() {
        QuakeFarView.clear();
        for (Box b : BOXES) {
            if (b.after != null) {
                try {
                    b.after.run();
                } catch (RuntimeException e) {
                    GeysersMod.LOGGER.debug("A far view's box could not be let go: {}", e.toString());
                }
            }
        }
        BOXES.clear();
    }

    /** For the report: chunks asked for and refused since the game started, boxes waiting; it resets nothing. */
    public static String reportLine() {
        return sent + " changed chunks sent, " + BOXES.size() + " boxes waiting, " + DhChunkRefresh.refusedTotal()
                + " refused (since the game started)";
    }

    /** For the log: chunks asked for since the server began, boxes waiting, and Distant Horizons' refusals since last told. */
    public static String summary() {
        return sent + " changed chunks sent to Distant Horizons, " + BOXES.size() + " boxes waiting, "
                + DhChunkRefresh.refusedSinceLast() + " refused";
    }
}
