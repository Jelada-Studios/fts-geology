// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.relief;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.io.File;
import java.util.Locale;

/**
 * A relief world's own climate settings (round 352): how big its biome patches are and how much colder or warmer its
 * climate runs ({@link ClimatePatches}). Chosen before the world is made -- on the world creation screen in single player
 * (ClimateButtons), else from the server config (reliefBiomeSize, reliefTemperatureOffset; a pack's defaultconfigs reach
 * every new world) -- and kept in the world's own data from the moment it is made, so a later change to the config
 * cannot draw a seam of other biomes through the chunks already generated. A world made before the settings existed
 * has no record and keeps today's patches, which is what it was made with.
 *
 * <p>The share of the cells that try for a lone massif (ReliefMassifs; loneMassifs and loneMassifChance in the server
 * config, round 386) is kept the same way, from the config alone: a massif half laid before a change and half after
 * would end on a chunk's edge in a wall.</p>
 *
 * <p>Read before any level is made (TerrainContext, as the worldgen revision is), from the world's file, and written
 * into it once the overworld is loaded.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class ReliefClimate {

    private ReliefClimate() {}

    private static final String DATA = "fts_geology_climate";

    private static volatile double size = ClimatePatches.SIZE_DEFAULT;
    private static volatile double offset = ClimatePatches.OFFSET_DEFAULT;
    /**
     * The share of the cells that try for a lone massif (ReliefMassifs, LONE_MASSIFS), 0 for none: from the server config
     * (loneMassifs, loneMassifChance) when the world is made, and kept in it from then on, as the climate's settings are.
     * A world with no record of it has the mod's own share, which is what it was made with.
     */
    private static volatile double massifChance = ReliefMassifs.CHANCE;
    /** What the world creation screen chose for the next world this game makes; NaN when it did not ask. */
    private static volatile double chosenSize = Double.NaN, chosenOffset = Double.NaN;
    /** Whether the world's record was there and could not be read: then it is not written over. */
    private static boolean unread;

    /** The running world's biome size: 1 in any world but a relief one, and in a relief world made before round 352. */
    public static double size() {
        return size;
    }

    /** The running world's temperature offset, in the climate's units; 0 likewise. */
    public static double offset() {
        return offset;
    }

    /** The running world's share of cells that try for a lone massif; 0 where it lays none. */
    public static double massifChance() {
        return massifChance;
    }

    /** From the world creation screen: the settings the next world made in this game gets. */
    public static void choose(double biomeSize, double temperatureOffset) {
        chosenSize = biomeSize;
        chosenOffset = temperatureOffset;
    }

    /** For the unit tests: a world with these settings. */
    static void setForTests(double biomeSize, double temperatureOffset) {
        size = biomeSize;
        offset = temperatureOffset;
    }

    /** For the unit tests and the other world types: today's patches. */
    public static void reset() {
        size = ClimatePatches.SIZE_DEFAULT;
        offset = ClimatePatches.OFFSET_DEFAULT;
        massifChance = ReliefMassifs.CHANCE;
    }

    /** For the unit tests: a world with this share of cells trying for a lone massif. */
    static void setMassifChanceForTests(double chance) {
        massifChance = chance;
    }

    /** The map of a world not made yet (TerrainContext.openPreview): the screen's settings, looked at and not taken. */
    public static void openPreview(double biomeSize, double temperatureOffset) {
        size = ClimatePatches.size(biomeSize);
        offset = ClimatePatches.offset(temperatureOffset);
        massifChance = Math.max(0.0, Math.min(1.0, configMassifChance()));
    }

    /**
     * Before the levels are made, a relief world only: a new world takes the screen's choice or the config's values, an
     * existing one what it was made with (today's patches if it has no record).
     */
    public static void open(MinecraftServer server) {
        unread = false;
        double s, o, m;
        String from;
        File file = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATA + ".dat").toFile();
        // The record first, whatever the world says of itself: a game that ended before the world was first saved whole
        // left chunks made with the chosen settings and a world that still called itself new.
        if (!server.getWorldData().overworldData().isInitialized() && !file.isFile()) {
            boolean screen = !Double.isNaN(chosenSize);
            s = screen ? chosenSize : GeyserConfig.RELIEF_BIOME_SIZE.get();
            o = screen ? chosenOffset : GeyserConfig.RELIEF_TEMPERATURE_OFFSET.get();
            m = configMassifChance();
            from = screen ? "chosen on the world creation screen" : "from the server config";
        } else {
            s = ClimatePatches.SIZE_DEFAULT;
            o = ClimatePatches.OFFSET_DEFAULT;
            m = ReliefMassifs.CHANCE;
            from = "made before the setting, as it was";
            if (file.isFile()) {
                try {
                    CompoundTag data = NbtIo.readCompressed(file).getCompound("data");
                    s = read(data, "biomeSize", ClimatePatches.SIZE_DEFAULT);
                    o = read(data, "temperatureOffset", ClimatePatches.OFFSET_DEFAULT);
                    m = read(data, "loneMassifChance", ReliefMassifs.CHANCE);
                    from = "kept since the world was made";
                } catch (Exception e) {
                    unread = true;
                    from = "its record unreadable, today's for this session";
                    GeysersMod.LOGGER.error("Could not read {} ({}): this session draws the biomes at today's size and "
                            + "temperature, which may seam with the world's own; the file is left as it was.", file, e.toString());
                }
            }
        }
        chosenSize = Double.NaN;
        chosenOffset = Double.NaN;
        size = ClimatePatches.size(s);
        offset = ClimatePatches.offset(o);
        massifChance = Math.max(0.0, Math.min(1.0, m));
        GeysersMod.LOGGER.info("Relief climate: biome size {}, temperature offset {}, lone massif share {} ({})", fmt(size),
                fmt(offset), fmt(massifChance), from);
        double cs = GeyserConfig.RELIEF_BIOME_SIZE.get(), co = GeyserConfig.RELIEF_TEMPERATURE_OFFSET.get();
        if (server.getWorldData().overworldData().isInitialized() && configMassifChance() != massifChance) {
            GeysersMod.LOGGER.info("Relief climate: the config's lone massifs ({}) are for new worlds; this world keeps its own",
                    fmt(configMassifChance()));
        }
        if (server.getWorldData().overworldData().isInitialized() && (cs != size || co != offset)) {
            GeysersMod.LOGGER.info("Relief climate: the config's biome size {} and temperature offset {} are for new worlds; "
                    + "this world keeps its own", fmt(cs), fmt(co));
        }
    }

    /** The settings as a line for a command: "biome size 1.00, temperature offset +0.00". */
    public static String describe() {
        return String.format(Locale.ROOT, "biome size %.2f, temperature offset %+.2f", size, offset);
    }

    /** The share of cells trying for a lone massif the server config gives a new world: 0 with them turned off. */
    private static double configMassifChance() {
        return GeyserConfig.LONE_MASSIFS.get() ? GeyserConfig.LONE_MASSIF_CHANCE.get() : 0.0;
    }

    /** A value of the record, or today's where it has none. */
    private static double read(CompoundTag tag, String key, double today) {
        return tag.contains(key, net.minecraft.nbt.Tag.TAG_DOUBLE) ? tag.getDouble(key) : today;
    }

    private static String fmt(double v) {
        return String.format(Locale.ROOT, "%.2f", v);
    }

    static final class Stamp extends SavedData {
        double size = ClimatePatches.SIZE_DEFAULT, offset = ClimatePatches.OFFSET_DEFAULT, massifs = ReliefMassifs.CHANCE;

        static Stamp load(CompoundTag tag) {
            Stamp s = new Stamp();
            s.size = read(tag, "biomeSize", ClimatePatches.SIZE_DEFAULT);
            s.offset = read(tag, "temperatureOffset", ClimatePatches.OFFSET_DEFAULT);
            s.massifs = read(tag, "loneMassifChance", ReliefMassifs.CHANCE);
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putDouble("biomeSize", size);
            tag.putDouble("temperatureOffset", offset);
            tag.putDouble("loneMassifChance", massifs);
            return tag;
        }
    }

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD || !Relief.active()) return;
        boolean[] made = new boolean[1];
        level.getDataStorage().computeIfAbsent(Stamp::load, () -> {
            made[0] = !unread;
            Stamp s = new Stamp();
            s.size = size;
            s.offset = offset;
            s.massifs = massifChance;
            if (!unread) s.setDirty();
            return s;
        }, DATA);
        // On disk at once, before the first chunk is: see open.
        if (made[0]) level.getDataStorage().save();
    }
}
