// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat;

import net.minecraft.core.Direction;

/**
 * A machine a crankshaft ({@code compat.create}, Create's) can take work from: a gas engine at either end of its
 * flywheel's axle, a geothermal turbine at its top. The crankshaft offers the network what the machine makes at full
 * load, and draws from its store as the shaft's load asks.
 *
 * <p>Nothing here stands on Create, so the gas engine and the turbine implement it whether Create is installed or not;
 * only the crankshaft, which is, ever calls it.</p>
 */
public interface CrankDrive {

    /** FE a tick it makes at full load now; 0 when it cannot run. */
    double fullLoadFe();

    /** Takes up to {@code fe} from its store, for a shaft it turns; what it got. */
    int driveShaft(int fe);

    /** Whether a crankshaft set against this face of it couples. */
    boolean couplesOn(Direction side);

    /** The lang key of the crankshaft's goggle line for it, with two %s: what it drew, what it offers. */
    default String crankLineKey() {
        return "block.fts_geology.crankshaft.goggles";
    }
}
