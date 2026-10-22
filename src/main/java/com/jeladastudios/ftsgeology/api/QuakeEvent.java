package com.jeladastudios.ftsgeology.api;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.eventbus.api.Event;

/**
 * An earthquake has broken: posted on the server thread as the mod plans it, before its waves leave, for every quake
 * whether it breaks the ground or only shakes it (a tremor). Only information. Since API 5.
 */
public class QuakeEvent extends Event {

    private final ServerLevel level;
    private final BlockPos epicentre;
    private final double magnitude, depthMetres;
    private final long startTick;
    private final boolean breaksGround, aftershock;

    public QuakeEvent(ServerLevel level, BlockPos epicentre, double magnitude, double depthMetres, long startTick,
                      boolean breaksGround, boolean aftershock) {
        this.level = level;
        this.epicentre = epicentre;
        this.magnitude = magnitude;
        this.depthMetres = depthMetres;
        this.startTick = startTick;
        this.breaksGround = breaksGround;
        this.aftershock = aftershock;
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
}
