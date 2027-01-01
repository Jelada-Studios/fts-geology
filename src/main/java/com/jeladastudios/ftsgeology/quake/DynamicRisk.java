// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.quake;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.risk.TimeTerms;
import net.minecraft.server.level.ServerLevel;

/**
 * The game's side of the risk's time terms ({@link TimeTerms}): what changes at a place as time goes on, read beside the
 * student's score, which does not change ({@code RiskScore}). Shown by {@code /geology risk}, the live panel's risk tab
 * and the experiment file's last five columns; joined on to the score only where the config gives them a weight
 * ({@code risk.aftershockWeight}, {@code risk.clockWeight}, both 0 by default).
 *
 * <ul>
 *   <li><b>Time since the last quake here</b>: game minutes (1200 ticks, a real minute where the server keeps up)
 *   since the ground moved in the last quake that broke the ground within its zone of the place ({@link QuakeHistory}:
 *   256 blocks of its rupture, or as far as it moved the ground where further). Unknown where none is kept.</li>
 *   <li><b>Aftershock rate</b>: the aftershocks of magnitude {@link #FROM} or more expected in a game day at the rate of
 *   this moment, from every quake whose zone holds the place and whose sequence is still running: a main shock of
 *   {@code Aftershocks.MAIN_MIN} (5.5) or more, or an aftershock of {@code Aftershocks.BREEDS} (6) or more with its own
 *   few. With the mod's own numbers: the sequence's size ({@code Aftershocks.sequenceSize}, the config's
 *   {@code aftershockRate} and {@code aftershockMax}), its span ({@code aftershockDays}), Omori's p and c
 *   ({@code Aftershocks.P}, {@code C}), and its sizes by Gutenberg-Richter from its smallest to half a magnitude under the
 *   main shock. This is the rate the mod's sequences would have: in experiment mode, or with aftershocks off, none are
 *   set off, and the panel says so; the number is the one to compare.</li>
 *   <li><b>Aftershock share</b>: the rate of all those sequences now over their rate at their main shocks, 1 straight
 *   after a quake and falling, {@code (c / (t + c))^p} for one; 0 with none running.</li>
 *   <li><b>Clock fill</b> and <b>clock chance</b>: for the stretch of boundary nearest the place
 *   ({@code FaultClocks.nearest}), the game days since it last broke over its mean days between breaks, and its chance
 *   to break within the next {@code risk.clockDays} game days (30), by its clock's own Rayleigh renewal. Game days, as
 *   the clocks keep game time. Unknown where no stretch is within some thousand blocks.</li>
 *   <li><b>Stress advance</b>: game days that stretch's clock has been put forward by ruptures beside it since it last
 *   broke ({@code quakes.stressTransfer}), and that as a share of its cycle.</li>
 * </ul>
 *
 * <p>What it costs: a walk through the few dozen quakes kept, and the nearest stretch, whose cells are looked up once
 * each and kept. Read on a command, a house's row, or the risk tab every two seconds at most while a player has it
 * open; never on a tick otherwise. Server thread.</p>
 */
public final class DynamicRisk {

    private DynamicRisk() {}

    /** The magnitude the aftershock rate counts from: the smallest aftershock the mod draws. */
    public static final double FROM = Aftershocks.SMALLEST;

    /**
     * What is read at a place. NaN for what is not known.
     *
     * @param minutesSince    game minutes since the ground moved in the last quake here
     * @param lastMagnitude   that quake's magnitude
     * @param aftershockRate  aftershocks of {@link #FROM} or more expected in a game day at this moment's rate
     * @param aftershockShare the sequences' rate now over their rate at their main shocks, 0 to 1
     * @param aftershocksFire whether the mod sets aftershocks off now (not in experiment mode, nor with them off)
     * @param clockFill       the nearest stretch's game days since it last broke over its mean days between breaks
     * @param clockChance     its chance to break within {@code clockDays}
     * @param clockDays       the window, game days
     * @param heldDays        game days since it last broke
     * @param meanDays        its mean game days between breaks
     * @param faultDistance   blocks from the place to that stretch's point on the boundary
     * @param stressDays      game days its clock has been put forward by ruptures beside it since it last broke
     * @param stressShare     that over its mean days between breaks
     */
    public record Reading(double minutesSince, double lastMagnitude, double aftershockRate, double aftershockShare,
                          boolean aftershocksFire, double clockFill, double clockChance, double clockDays, double heldDays,
                          double meanDays, double faultDistance, double stressDays, double stressShare) {}

    /** The time terms at a place. Server thread. */
    public static Reading read(ServerLevel level, int x, int z) {
        long now = level.getGameTime();
        double since = Double.NaN, lastM = Double.NaN;
        double span = GeyserConfig.AFTERSHOCK_DAYS.get() * TimeTerms.TICKS_PER_DAY;
        double rate = 0.0, nowRate = 0.0, startRate = 0.0;
        for (QuakeHistory.Entry e : QuakeHistory.all(level)) {
            if (!e.covers(x, z)) continue;
            // Oldest first: the last one that holds the place is the latest.
            since = Math.max(0L, now - e.at()) / TimeTerms.TICKS_PER_MINUTE;
            lastM = e.magnitude();
            int n = sequence(e);
            if (n <= 0) continue;
            double t = Math.max(0L, now - e.at() - Aftershocks.FIRST_AFTER);
            if (t > span) continue;
            double m = e.magnitude();
            double share = TimeTerms.shareAbove(FROM, Aftershocks.smallestOf(m), m - Aftershocks.LARGEST_UNDER);
            rate += TimeTerms.perDay(t, n, span, Aftershocks.P, Aftershocks.C, share);
            nowRate += TimeTerms.perTick(t, n, span, Aftershocks.P, Aftershocks.C);
            startRate += TimeTerms.perTick(0, n, span, Aftershocks.P, Aftershocks.C);
        }
        double after = startRate > 0 ? nowRate / startRate : 0.0;
        boolean fire = GeyserConfig.QUAKE_AFTERSHOCKS.get() && !Experiments.mode();

        double days = GeyserConfig.RISK_CLOCK_DAYS.get();
        FaultClocks.Nearest seg = FaultClocks.nearest(level, x, z);
        if (seg == null) {
            return new Reading(since, lastM, rate, after, fire, Double.NaN, Double.NaN, days, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, Double.NaN);
        }
        double fill = TimeTerms.fill(seg.heldDays(), seg.meanDays());
        double chance = FaultClocks.chanceWithinDays(seg.heldDays(), seg.meanDays(), days);
        double stressShare = seg.meanDays() > 0 ? seg.pushedDays() / seg.meanDays() : Double.NaN;
        return new Reading(since, lastM, rate, after, fire, fill, chance, days, seg.heldDays(), seg.meanDays(),
                seg.distance(), seg.pushedDays(), stressShare);
    }

    /**
     * How many aftershocks a quake kept has, or would have had: a main shock of 5.5 or more its sequence, an aftershock
     * of 6 or more its own few, any other none. An experiment's fixed quake is counted as a main shock, though none of
     * its aftershocks are set off.
     */
    static int sequence(QuakeHistory.Entry e) {
        double m = e.magnitude();
        double rate = GeyserConfig.AFTERSHOCK_RATE.get();
        int most = GeyserConfig.AFTERSHOCK_MAX.get();
        if (!e.aftershock() && m >= Aftershocks.MAIN_MIN) return Aftershocks.sequenceSize(m, rate, most, false);
        if (e.aftershock() && m >= Aftershocks.BREEDS) return Aftershocks.sequenceSize(m, rate, most, true);
        return 0;
    }

    /** Whether either time term has a weight in the score ({@code risk.aftershockWeight}, {@code risk.clockWeight}). */
    public static boolean weighted() {
        return GeyserConfig.RISK_AFTERSHOCK_WEIGHT.get() > 0 || GeyserConfig.RISK_CLOCK_WEIGHT.get() > 0;
    }

    /** The score with the time terms joined on by the config's weights ({@link TimeTerms#dynamicScore}). */
    public static double score(double score, Reading r) {
        return TimeTerms.dynamicScore(score, r.aftershockShare(), r.clockChance(), GeyserConfig.RISK_AFTERSHOCK_WEIGHT.get(),
                GeyserConfig.RISK_CLOCK_WEIGHT.get());
    }
}
