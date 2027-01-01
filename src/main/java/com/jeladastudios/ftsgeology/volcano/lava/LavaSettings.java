// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

/**
 * The knobs of one flow's model. The defaults are the prototype's (plan sections 3.1 and 3.2); tests turn parts off
 * to look at one law at a time.
 */
public final class LavaSettings {

    /**
     * Cell size, metres: one block column. 10 m in the tall and relief worlds ({@code DepthScale}); 25 m in the normal
     * world, where every length scales with it (server-model 2.4).
     */
    public double dx = 10.0;

    /**
     * Fixed substep, model seconds: a physics tick is 5 game ticks, 18 model seconds at the 72 clock, cut into 8
     * substeps (plan 3.1). With the limiter below no cell's lava moves faster than
     * {@code 0.25 dx / dt} = 1.1 m/s, so there is never any need for a shorter step.
     */
    public double dt = 18.0 / 8.0;

    /** Radiative cooling, crusting and the freeze by temperature. Off for the isothermal tests of the flux law. */
    public boolean cooling = true;

    /** Sleeping cells (plan 3.2). */
    public boolean sleeping = true;

    /** Ground roughness amplitude, metres; NaN takes the lava type's. 0 for the plane tests. */
    public double roughness = Double.NaN;

    /**
     * How strongly a cell's outflow is steered down its fall line (round 394, {@link FlowSteer}): 1 keeps a flow on a
     * slope to a tongue, 0 is the plain eight-neighbour law, whose flow opens into a 45 degree fan.
     */
    public double steer = 1.0;

    /**
     * How strongly lava on level ground keeps the heading it came with (round 394, round 2, {@link LavaGrid}), as a
     * share of the full steering of a slope. Off by default: at 1 a model run off a staircase onto the flat spreads
     * to about three quarters of the width it takes with none, but on a staircase of long treads the lava then ponds
     * nearly 4 m behind a riser (3 m is the limit, LavaGridTest); under 1 the share left to the plain law opens the
     * fan all the same. Kept for trials.
     */
    public double heading = 0.0;

    /**
     * Share of the outflow of a cell pouring over a step that goes to its sides (round 399, the owner's L1,
     * {@link FlowSteer#stepSpread}): a stream down a staircase widens a little, room for a crust levee beside its open
     * lava. 0 is the steered law of round 394.
     */
    public double stepSpread = LavaGrid.STEP_SPREAD;

    /**
     * Largest share of the head difference times area one neighbour gets in a substep: an eighth for lava, so a cell
     * that pours to all eight never overshoots. Mud (volcano.lahar, round 409) runs down channels at metres a second,
     * mostly to one neighbour, where an eighth held it back until it stood as a tower at its source.
     */
    public double relax = LavaGrid.RELAX_SHARE;

    /**
     * Share of what the lower cell sent on itself that a neighbour may get on top of {@link #relax}: the lower cell is
     * emptying as it fills, so that much more does not raise it over the one that pours. 0 for lava, whose speed never
     * asks for it; mud on a steep channel floor runs at its own speed only with it (round 409).
     */
    public double passOn = 0.0;

    /** Past this many live cells the vents hold back and lava ponds at them ({@code lavaMaxLiveCells}). */
    public int maxLiveCells = Integer.MAX_VALUE;
}
