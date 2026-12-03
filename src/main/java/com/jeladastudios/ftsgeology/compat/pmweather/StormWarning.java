package com.jeladastudios.ftsgeology.compat.pmweather;

import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

import java.util.List;
import java.util.Locale;

/**
 * The storm warning a weather station gives where PMWeather keeps the weather: one line at the top of its terminal,
 * for the worst of what is near or on its way, in this order: a tornado, then a severe storm, then hail, then thunder.
 *
 * <p>Near is within twice PMWeather's storm size of the station, the reach its own tornado sensor warns within, or a
 * storm whose straight line brings it that near within {@link #LOOK_AHEAD} ticks. A tornado is a storm that has one
 * down now; a severe storm a supercell or a squall line from its second stage on, or a tropical cyclone. For those two
 * the line tells the storm's type and its wind on the public scale (the Enhanced Fujita scale for a tornado, the
 * Saffir-Simpson category for a cyclone), how far it is and which way, whether it is coming and in about how long its
 * middle is nearest, or moving away, and whether it is growing or dying. Only what a storm is now is read: what it will
 * grow into is not looked at. Hail is hail at the station now or carried in on a storm within the look ahead; thunder a
 * storm throwing lightning near, or PMWeather's thundercloud over the station.</p>
 *
 * <p>The station needs its barometer for it, as for the forecast. What is worked out goes to the screen as plain
 * numbers and words' keys; the screen builds the line.</p>
 */
public final class StormWarning {

    private StormWarning() {}

    /** Ticks ahead a storm's straight line is followed for a warning: two game hours. */
    public static final double LOOK_AHEAD = 2000;

    /** The thundercloud over a station from which thunder is warned of, 0 to 1. */
    private static final float THUNDER_CLOUD = 0.1f;

    public enum Kind { TORNADO, SEVERE, HAIL, THUNDER }

    /** A warning: its kind, and for a tornado or a severe storm the storm it is for (null for the others). */
    public record Pick(Kind kind, PmWeatherReadings.StormSeen storm) {}

    /** Whether a storm is near a place, or its straight line brings it within {@code reach} of it in the look ahead. */
    static boolean near(PmWeatherReadings.StormSeen s, double px, double pz, double reach) {
        if (Math.hypot(s.x() - px, s.z() - pz) <= reach) return true;
        double eta = PmWeatherMath.arrivalTicks(s.x(), s.z(), s.vx(), s.vz(), px, pz, reach);
        return !Double.isNaN(eta) && eta <= LOOK_AHEAD;
    }

    /** Whether a storm counts as severe: a supercell or a squall line from its second stage on, or a tropical cyclone. */
    static boolean severe(PmWeatherReadings.StormSeen s) {
        String t = s.type();
        return t.endsWith(":supercell") && s.stage() >= 2 || t.endsWith(":squall") && s.stage() >= 2 || t.endsWith(":cyclone");
    }

    /**
     * The warning for a place among the storms out now, or null for none: a tornado near first, the nearest of them;
     * then a severe storm near, the nearest; then {@code hail}; then a storm throwing lightning near or
     * {@code thunderCloud}.
     */
    public static Pick pick(List<PmWeatherReadings.StormSeen> storms, double px, double pz, double reach, boolean hail, boolean thunderCloud) {
        PmWeatherReadings.StormSeen tornado = null, bad = null;
        boolean thunder = thunderCloud;
        double dt = Double.MAX_VALUE, db = Double.MAX_VALUE;
        for (PmWeatherReadings.StormSeen s : storms) {
            if (!near(s, px, pz, reach)) continue;
            double d = Math.hypot(s.x() - px, s.z() - pz);
            if (s.tornadic() && d < dt) {
                tornado = s;
                dt = d;
            }
            if (severe(s) && d < db) {
                bad = s;
                db = d;
            }
            if (s.stage() >= 1) thunder = true;
        }
        if (tornado != null) return new Pick(Kind.TORNADO, tornado);
        if (bad != null) return new Pick(Kind.SEVERE, bad);
        if (hail) return new Pick(Kind.HAIL, null);
        if (thunder) return new Pick(Kind.THUNDER, null);
        return null;
    }

    /** The short name of a storm's type the screen has words for: supercell, squall, cyclone, fire_whirl or other. */
    static String typeKey(String id) {
        int colon = id.indexOf(':');
        String path = colon < 0 ? id : id.substring(colon + 1);
        return switch (path) {
            case "supercell", "squall", "cyclone", "fire_whirl" -> path;
            default -> "other";
        };
    }

    /**
     * The warning at a station whose barometer stands at {@code pos}, for its terminal's screen, or null where there is
     * none or the weather is not PMWeather's. Kind is the warning's kind; for a tornado or a severe storm, Type its
     * type's short name, Km how far its middle is at the world's own scale, Toward the bearing from the station to it
     * (0 north, 90 east), Eta the game hours until its middle is nearest (left out for a storm standing still), Leaving
     * where it is moving away instead, Dying where it is weakening, and Ef or Category its wind on the public scale
     * where it reaches one.
     */
    public static CompoundTag at(ServerLevel level, BlockPos pos) {
        if (!PmWeatherReadings.reads(level)) return null;
        double size = PmWeatherReadings.stormSize(level);
        if (Double.isNaN(size)) return null;
        double px = pos.getX() + 0.5, pz = pos.getZ() + 0.5;
        PmWeatherReadings.Air air = PmWeatherReadings.now(level, pos);
        boolean hail = air != null && air.hail() > 0;
        for (int k = 1; !hail && k <= 2; k++) {
            PmWeatherReadings.StormsAhead s = PmWeatherReadings.stormsAt(level, pos, (long) (k * LOOK_AHEAD / 2));
            hail = s != null && s.hail() > 0;
        }
        Pick p = pick(PmWeatherReadings.storms(level), px, pz, 2 * size, hail, air != null && air.thunderCloud() >= THUNDER_CLOUD);
        if (p == null) return null;
        CompoundTag t = new CompoundTag();
        t.putString("Kind", p.kind().name().toLowerCase(Locale.ROOT));
        PmWeatherReadings.StormSeen s = p.storm();
        if (s == null) return t;
        String type = typeKey(s.type());
        t.putString("Type", type);
        double dx = s.x() - px, dz = s.z() - pz;
        t.putFloat("Km", (float) (Math.hypot(dx, dz) * DepthScale.metresPerBlockHorizontal() / 1000.0));
        t.putFloat("Toward", (float) PmWeatherMath.bearingFrom(-dx, -dz));
        if (s.vx() != 0 || s.vz() != 0) {
            if (dx * s.vx() + dz * s.vz() >= 0) t.putBoolean("Leaving", true);
            else t.putFloat("Eta", (float) (PmWeatherMath.closestApproachTicks(s.x(), s.z(), s.vx(), s.vz(), px, pz) / 1000.0));
        }
        if (s.dying()) t.putBoolean("Dying", true);
        if (p.kind() == Kind.TORNADO && !"cyclone".equals(type)) {
            int ef = PmWeatherMath.efScale(s.windMph());
            if (ef >= 0) t.putInt("Ef", ef);
        } else if ("cyclone".equals(type)) {
            int c = PmWeatherMath.hurricaneCategory(s.windMph());
            if (c > 0) t.putInt("Category", c);
        }
        return t;
    }
}
