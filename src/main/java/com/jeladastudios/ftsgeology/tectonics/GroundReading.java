// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.tectonics;

import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.terrain.DemLibrary;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.LandmarkSites;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainFields;
import net.minecraft.server.level.ServerLevel;

/**
 * What the compass and the plate command tell of a column. A plate sample's fault zone is a narrow band along the line;
 * what the boundaries raise reaches far past it, and most of an arc or a belt lies out there, where the sample alone
 * says plate interior. Read off the fields the ground itself was laid by, which take no ground to work out. Click by
 * click: nothing that runs every tick should ask this.
 *
 * @param here     the plate reading at the column as the ground shows its boundary ({@link ShownBoundary}: the line's
 *                 distance and direction as it lies in the world, a named mountain's fault only on the mountain's own
 *                 ground): the plate to name, as the GPS does, and the line the fault's clocks go by
 * @param boundary the boundary to name: a rift's own where the column lies in one, otherwise {@code here}. Where
 *                 boundaries meet, the column's reading can be an ocean's plate on a rift's floor
 * @param setting  what the column stands in. An arc or a belt is not always the nearest boundary's: well behind a trench
 *                 the nearest line is often another one
 */
public record GroundReading(PlateSample here, PlateSample boundary, Setting setting) {

    public enum Setting {
        NONE(null),
        RIFT(null),
        ARC("message.fts_geology.compass.in_arc"),
        BELT("message.fts_geology.compass.in_belt"),
        WORN_BELT("message.fts_geology.compass.in_worn_belt");

        private final String key;

        Setting(String key) {
            this.key = key;
        }

        /** The line that says so, or null where naming the boundary already has. */
        public String key() {
            return key;
        }
    }

    /** How far into a rift, an arc or a belt a column has to lie to be read as in it. */
    private static final double IN = 0.3;

    public static GroundReading at(ServerLevel level, int x, int z) {
        PlateSample s = ShownBoundary.sample(level, x, z);
        if (!GeologyWorld.isOwn(level)) return new GroundReading(s, s, Setting.NONE);
        if (Relief.active()) {
            if (Relief.graben(x, z) >= IN) {
                PlateSample rift = Relief.rift(x, z);
                if (rift != null) return new GroundReading(s, rift, Setting.RIFT);
            }
            double arc = Relief.arc(x, z), belt = Relief.belt(x, z), worn = Relief.wornBelt(x, z);
            double most = Math.max(arc, Math.max(belt, worn));
            if (most < IN) return new GroundReading(s, s, Setting.NONE);
            return new GroundReading(s, s, most == arc ? Setting.ARC : most == belt || named(x, z) ? Setting.BELT : Setting.WORN_BELT);
        }
        // The other worlds' arcs lie inside the fault zone; only a collision belt reaches past it.
        if (s.boundaryType() == FaultType.CONVERGENT_COLLISION && TerrainFields.belt(s, TerrainContext.params()) >= IN) {
            return new GroundReading(s, s, TerrainFields.worn(s, TerrainContext.seed()) && !named(x, z) ? Setting.WORN_BELT : Setting.BELT);
        }
        return new GroundReading(s, s, Setting.NONE);
    }

    /** On a named mountain's ground, a young range whatever the plates under its crop would have made of it. */
    private static boolean named(int x, int z) {
        return DemLibrary.landmarksReady() && LandmarkSites.near(TerrainContext.seed(), TerrainContext.params(), x, z) != null;
    }

    /**
     * Is the boundary named the line the column's own reading goes by? Two plates share one line, whichever side reads
     * it; a mountain's fault borrows the plates' ids but is no rift, so the kind has to agree too.
     */
    public boolean clocksOnBoundary() {
        if (here == boundary) return true;
        long a = here.plateId(), b = here.neighbourId();
        return here.boundaryType() == boundary.boundaryType()
                && (a == boundary.plateId() && b == boundary.neighbourId() || a == boundary.neighbourId() && b == boundary.plateId());
    }

    /** Neither in a fault zone nor in anything a boundary raised: a plate interior, as far as an instrument can tell. */
    public boolean nothingNear() {
        return setting == Setting.NONE && !boundary.onFault();
    }
}
