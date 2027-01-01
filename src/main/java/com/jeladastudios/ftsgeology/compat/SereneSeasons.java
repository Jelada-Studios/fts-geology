// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraft.core.Holder;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraftforge.fml.ModList;

import java.lang.reflect.Method;

/**
 * The season, where Serene Seasons is installed: read through its public API by name (the user allowed it, 2026-10-01;
 * Serene Seasons is all rights reserved, so nothing of it is copied or bound to at build time). Without it there are no
 * seasons and nothing here is ever asked for.
 *
 * <p>The year is read as a phase, 0 to 1 from the start of early spring, from its cycle's ticks; the tropical biomes'
 * wet and dry halves as their own.</p>
 */
public final class SereneSeasons {

    private SereneSeasons() {}

    private static final Api API = Api.find();

    private record Api(Method state, Method tropical, Method cycleTicks, Method cycleDuration, Method tropicalSeason) {
        static Api find() {
            if (!ModList.get().isLoaded("sereneseasons")) return null;
            try {
                Class<?> helper = Class.forName("sereneseasons.api.season.SeasonHelper");
                Class<?> state = Class.forName("sereneseasons.api.season.ISeasonState");
                Api api = new Api(helper.getMethod("getSeasonState", Level.class), helper.getMethod("usesTropicalSeasons", Holder.class),
                        state.getMethod("getSeasonCycleTicks"), state.getMethod("getCycleDuration"), state.getMethod("getTropicalSeason"));
                GeysersMod.LOGGER.info("Serene Seasons: the rain follows its seasons");
                return api;
            } catch (ReflectiveOperationException | LinkageError e) {
                GeysersMod.LOGGER.warn("Serene Seasons is installed but its seasons were not found as expected; the rain keeps no seasons: {}", e.toString());
                return null;
            }
        }
    }

    /** Whether the seasons can be read. */
    public static boolean active() {
        return API != null;
    }

    /** The phase of the year in a level, 0 to 1 from the start of early spring; NaN without the seasons. */
    public static double phase(Level level) {
        if (API == null) return Double.NaN;
        try {
            Object s = API.state().invoke(null, level);
            if (s == null) return Double.NaN;
            int ticks = (Integer) API.cycleTicks().invoke(s), length = (Integer) API.cycleDuration().invoke(s);
            if (length <= 0) return Double.NaN;
            double p = (ticks % length) / (double) length;
            return p < 0 ? p + 1 : p;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return Double.NaN;
        }
    }

    /** The length of the year in a level, ticks; -1 without the seasons or where they are not kept. */
    public static long yearTicks(Level level) {
        if (API == null) return -1;
        try {
            Object s = API.state().invoke(null, level);
            if (s == null) return -1;
            int length = (Integer) API.cycleDuration().invoke(s);
            return length > 0 ? length : -1;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }

    /**
     * Serene Seasons' own settings, read out of its config (not part of its API; the owner allowed reading the mod's
     * inside on 2026-11-12, nothing of it copied): whether it lays snow and ice by its seasons at all, which dimensions it
     * keeps seasons in, and whether any part of its year melts them. Found once; null where they are not as expected.
     */
    private record Settings(java.lang.reflect.Field seasons, java.lang.reflect.Field snowAndIce, Method whitelisted,
                            Method properties, Method meltChance, Method meltRolls, Object[] subSeasons) {
        static final Settings FOUND = find();

        static Settings find() {
            if (API == null) return null;
            try {
                Class<?> config = Class.forName("sereneseasons.init.ModConfig");
                Class<?> seasons = Class.forName("sereneseasons.config.SeasonsConfig");
                Class<?> sub = Class.forName("sereneseasons.api.season.Season$SubSeason");
                Method properties = seasons.getMethod("getSeasonProperties", sub);
                Class<?> props = properties.getReturnType();
                return new Settings(config.getField("seasons"), seasons.getField("generateSnowAndIce"),
                        seasons.getMethod("isDimensionWhitelisted", net.minecraft.resources.ResourceKey.class), properties,
                        props.getMethod("meltChance"), props.getMethod("meltRolls"), sub.getEnumConstants());
            } catch (ReflectiveOperationException | LinkageError e) {
                GeysersMod.LOGGER.warn("Serene Seasons' snow settings were not found as expected; taken as its defaults: {}", e.toString());
                return null;
            }
        }
    }

    /**
     * Whether Serene Seasons both lays snow and ice by its seasons in this level and melts them again in some part of its
     * year: only then may something else's cold (a volcanic winter) leave snow and ice for it to clear. False where its
     * snow and ice are switched off, the level is not one it keeps seasons in, or every season's melting is set to
     * nothing; true where its settings cannot be read (its defaults), and false without it.
     */
    public static boolean keepsSnow(Level level) {
        if (API == null) return false;
        Settings s = Settings.FOUND;
        if (s == null) return true;
        try {
            Object config = s.seasons().get(null);
            // Not read in yet: its defaults.
            if (config == null) return true;
            if (!s.snowAndIce().getBoolean(config) || !(Boolean) s.whitelisted().invoke(config, level.dimension())) return false;
            for (Object sub : s.subSeasons()) {
                Object p = s.properties().invoke(config, sub);
                if (p == null) continue;
                if (((Number) s.meltChance().invoke(p)).floatValue() > 0 && ((Number) s.meltRolls().invoke(p)).intValue() > 0) return true;
            }
            return false;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return true;
        }
    }

    /**
     * What falls on a place when it rains there, as Serene Seasons draws it: snow in a winter where the biome alone would
     * have rain, nothing in a tropical dry season. Not part of its API either; the biome's own answer without it, or
     * where it is not as expected.
     */
    private static final Method FALLS = findFalls();

    private static Method findFalls() {
        if (API == null) return null;
        try {
            return Class.forName("sereneseasons.season.SeasonHooks").getMethod("getPrecipitationAtSeasonal", Level.class, Holder.class,
                    net.minecraft.core.BlockPos.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            GeysersMod.LOGGER.warn("Serene Seasons' rain and snow were not found as expected; the biome's own are taken: {}", e.toString());
            return null;
        }
    }

    public static Biome.Precipitation falls(Level level, Holder<Biome> biome, net.minecraft.core.BlockPos pos) {
        if (FALLS != null) {
            try {
                return (Biome.Precipitation) FALLS.invoke(null, level, biome, pos);
            } catch (ReflectiveOperationException | RuntimeException e) {
                // The biome's own.
            }
        }
        return biome.value().getPrecipitationAt(pos);
    }

    /** Whether a biome keeps the tropics' wet and dry seasons rather than the four. */
    public static boolean tropical(Holder<Biome> biome) {
        if (API == null) return false;
        try {
            return (Boolean) API.tropical().invoke(null, biome);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /** The tropical season now, 0 to 5 (early, mid and late dry, then early, mid and late wet); -1 without it. */
    public static int tropicalSeason(Level level) {
        if (API == null) return -1;
        try {
            Object s = API.state().invoke(null, level);
            Object t = s == null ? null : API.tropicalSeason().invoke(s);
            return t instanceof Enum<?> e ? e.ordinal() : -1;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return -1;
        }
    }
}
