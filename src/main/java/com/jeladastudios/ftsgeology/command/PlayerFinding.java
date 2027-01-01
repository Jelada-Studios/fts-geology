// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@code /geology find} and {@code /geology field} for players who may not use the rest of the commands (round 352).
 * Players asked how to find an oil field or a volcano without an operator at hand; the searches are pure arithmetic
 * over the seed, so there is nothing to hide but the exact answer. Such a player is told which way and roughly how far
 * ({@link RoughBearing}): "about 3200 blocks to the north-east", never the coordinates, and cannot teleport. Operators
 * keep the full answer.
 *
 * <p>A search can take a thread for a long time: a setting the world does not have near spirals out to about 21000
 * blocks before it gives up (a hot spot that was not there took five and a half minutes on a test server), and a volcano
 * search works out the generator's own ground for each cell it has not seen. So a player's search runs on a thread of
 * its own at the lowest priority ({@link #executor}), never on the game's worker threads that build chunks, and is held
 * to two limits: one such search at a time on the whole server, and a wait of {@code playerFindCooldownSeconds} for
 * each player from the end of their last one, however long it ran. A search refused for either costs the player
 * nothing. The server can turn the whole thing off with {@code playerFinding}.</p>
 *
 * <p>A thread's priority alone gives the game no room on a Linux server, whose Java runs every thread alike, and the
 * one place was a player's to hold: a hot spot that was not there, asked for again after each wait, kept it five
 * minutes in six. So a player's spiral also waits while the server falls behind, as the volcano search does
 * ({@link ServerPace}), and stops after {@code playerFindSeconds} of work ({@link SearchBudget}), telling the player how
 * far out it looked.</p>
 */
public final class PlayerFinding {

    private PlayerFinding() {}

    /** When each player last started a search. */
    private static final FindCooldown COOLDOWN = new FindCooldown();

    /** Whether a player's search is running now, anywhere on the server. */
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    /** The thread a player's {@code /geology find} runs on: one, a daemon, at the lowest priority. */
    private static final java.util.concurrent.ExecutorService THREAD =
            java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "FTs Geology player search");
                t.setDaemon(true);
                t.setPriority(Thread.MIN_PRIORITY);
                return t;
            });

    /** Where a player's find runs; a player's field runs on the volcano search's own thread as an operator's does. */
    static java.util.concurrent.Executor executor() {
        return THREAD;
    }

    /** Whether this source gets the full answer, coordinates and tp: who may use the mod's commands. */
    static boolean full(CommandSourceStack source) {
        return CommandAccess.op(source);
    }

    /** Who sees {@code /geology find} and {@code field} at all: those with the full answer, and players while it is on. */
    static boolean mayAsk(CommandSourceStack source) {
        return full(source) || GeyserConfig.PLAYER_FINDING.get();
    }

    /** How many seconds of work a player's spiral may do before it stops: {@code playerFindSeconds}. */
    static int workSeconds() {
        return GeyserConfig.PLAYER_FIND_SECONDS.get();
    }

    /** Who a wait belongs to: the player (or other entity) asking, else the name of the source. */
    private static Object asker(CommandSourceStack source) {
        return source.getEntity() != null ? source.getEntity().getUUID() : source.getTextName();
    }

    /**
     * Before a player's search: null when it may start, and then the server's one place for a player's search is taken
     * until {@link #end}; otherwise the reason it may not, for chat.
     */
    static Component begin(CommandSourceStack source) {
        if (!GeyserConfig.PLAYER_FINDING.get())
            return Component.translatable("command.fts_geology.find.player_off");
        int cooldown = GeyserConfig.PLAYER_FIND_COOLDOWN.get();
        long now = System.currentTimeMillis();
        long left = COOLDOWN.secondsLeft(asker(source), now, cooldown);
        if (left > 0) return Component.translatable("command.fts_geology.find.cooldown", left);
        if (!RUNNING.compareAndSet(false, true)) return Component.translatable("command.fts_geology.find.busy");
        COOLDOWN.start(asker(source), now, cooldown);
        lastStart = now;
        return null;
    }

    /** When the last player's search started (ms), so one that could not start after all gives back its wait. */
    private static volatile long lastStart;

    /** A search {@link #begin} let through that could not run after all: the place is freed and the wait given back. */
    static void cancel(CommandSourceStack source) {
        COOLDOWN.undo(asker(source), lastStart);
        RUNNING.set(false);
    }

    /** A player's search is over, found or not: their wait runs from now, and the next one may run. */
    static void end(CommandSourceStack source) {
        long now = System.currentTimeMillis();
        COOLDOWN.start(asker(source), now, GeyserConfig.PLAYER_FIND_COOLDOWN.get());
        RUNNING.set(false);
    }

    /**
     * The rough answer: {@code what} lies about so many blocks off, on this point of the compass; or close by. The
     * {@code key} is {@code command.fts_geology.find} or {@code command.fts_geology.field}, with {@code .rough} and
     * {@code .close} under it.
     */
    static Component answer(String key, Object what, int dx, int dz) {
        int distance = (int) Math.round(Math.hypot(dx, dz));
        if (RoughBearing.near(distance))
            return Component.translatable(key + ".close", what).withStyle(ChatFormatting.GREEN);
        return Component.translatable(key + ".rough", what, String.valueOf(RoughBearing.rounded(distance)),
                Component.translatable("command.fts_geology.compass." + RoughBearing.pointName(dx, dz)))
                .withStyle(ChatFormatting.GREEN);
    }
}
