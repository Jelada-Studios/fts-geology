// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Event;

import java.util.List;

/**
 * An earthquake has broken: posted on the server thread as the mod plans it, before its waves leave, for every quake
 * whether it breaks the ground or only shakes it (a tremor). Only information. Since API 5; the fault, its strike and the
 * rupture since API 6, and {@link FtsGeologyApi#arrivals} reads when its waves reach a place.
 */
public class QuakeEvent extends Event {

    /** A point of a rupture's trace, a block column. */
    public record Point(int x, int z) {}

    private final ServerLevel level;
    private final BlockPos epicentre;
    private final double magnitude, depthMetres;
    private final long startTick;
    private final boolean breaksGround, aftershock;
    private final String fault;
    private final double strikeX, strikeZ;
    private final List<Point> rupture;

    public QuakeEvent(ServerLevel level, BlockPos epicentre, double magnitude, double depthMetres, long startTick,
                      boolean breaksGround, boolean aftershock) {
        this(level, epicentre, magnitude, depthMetres, startTick, breaksGround, aftershock, "unknown", 1.0, 0.0,
                List.of(new Point(epicentre.getX(), epicentre.getZ())));
    }

    /** Since API 6. */
    public QuakeEvent(ServerLevel level, BlockPos epicentre, double magnitude, double depthMetres, long startTick,
                      boolean breaksGround, boolean aftershock, String fault, double strikeX, double strikeZ,
                      List<Point> rupture) {
        this.level = level;
        this.epicentre = epicentre;
        this.magnitude = magnitude;
        this.depthMetres = depthMetres;
        this.startTick = startTick;
        this.breaksGround = breaksGround;
        this.aftershock = aftershock;
        this.fault = fault;
        this.strikeX = strikeX;
        this.strikeZ = strikeZ;
        this.rupture = List.copyOf(rupture);
    }

    public ServerLevel level() {
        return level;
    }

    /** Where the rupture starts, on the fault (y is the surface the quake was asked for at, not the focus). */
    public BlockPos epicentre() {
        return epicentre;
    }

    /** Moment magnitude. */
    public double magnitude() {
        return magnitude;
    }

    /** How deep the focus lies under the surface, in metres. */
    public double depthMetres() {
        return depthMetres;
    }

    /** The level's game time at which the rupture starts and the waves leave (after the mod's warning window). */
    public long startTick() {
        return startTick;
    }

    /** True for a quake that may move the ground along its fault; false for a tremor, which only shakes. */
    public boolean breaksGround() {
        return breaksGround;
    }

    /** True for one of another quake's aftershocks. */
    public boolean aftershock() {
        return aftershock;
    }

    /**
     * The fault that broke (API 6): {@code subduction}, {@code collision}, {@code rift}, {@code transform}, or
     * {@code unknown} from an addon's own event.
     */
    public String fault() {
        return fault;
    }

    /** Which way the fault runs at the epicentre, a unit vector across the ground (API 6). */
    public double strikeX() {
        return strikeX;
    }

    public double strikeZ() {
        return strikeZ;
    }

    /**
     * The rupture the waves come from (API 6): the trace along the fault, carried on as far as a rupture of this
     * magnitude runs, every 32 blocks or closer; a single point for a small tremor. The rupture front starts at the
     * epicentre and runs both ways along it at 2.8 km a second, each point sending its waves as the front passes.
     */
    public List<Point> rupture() {
        return rupture;
    }
}
