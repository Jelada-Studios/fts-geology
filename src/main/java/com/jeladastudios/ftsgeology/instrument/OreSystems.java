// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.instrument;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.registry.RockOreBlocks;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import com.jeladastudios.ftsgeology.worldgen.CoalGround;
import com.jeladastudios.ftsgeology.worldgen.OreBodyBlocks;
import com.jeladastudios.ftsgeology.worldgen.OreGenesis;
import com.jeladastudios.ftsgeology.worldgen.lithology.Lithology;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;

import java.util.Map;

/**
 * Which system a struck ore belongs to, as a prospecting line. The mod's own minerals grow only in deposits, so they
 * name one by the setting. A metal or a gem may be a deposit's or one of vanilla's scattered grains, the same block
 * either way, so it names a deposit only on what the ground round it shows: the minerals beside it, a pipe's rock, a
 * basin. Short of that the rock it sits in may have something to say (the table), and otherwise it says it is part of
 * no deposit. What this is told comes from tags and hosts, never from the pieces of a block's name, so another mod's
 * iron in its own rock reads as iron, and a metal the table does not know reads as another mod's.
 */
public final class OreSystems {

    private OreSystems() {}

    private static final String LINE = "prospect.fts_geology.system.";

    /** How far round a strike the minerals of a deposit are looked for; a porphyry's core holds them thinly. */
    private static final int COMPANION_REACH = 2;

    /** The metals and gems a deposit can share with vanilla's scatter. */
    enum Mineral { COAL, IRON, COPPER, GOLD, REDSTONE, LAPIS, DIAMOND, EMERALD }

    /** What a rock, by its block's id, says of a mineral in it when nothing else marks a deposit. */
    private static final Map<Mineral, Map<String, String>> IN_ROCK = Map.of(
            Mineral.COAL, Map.of("slate", "anthracite"),
            Mineral.IRON, Map.of("gabbro", "magnetite", "serpentinite", "magnetite", "peridotite", "magnetite",
                    "quartzite", "banded_iron", "chert", "banded_iron"),
            Mineral.COPPER, Map.of("schist", "metamorphic", "gneiss", "metamorphic", "rhyolite", "rhyolite"),
            Mineral.GOLD, Map.of("schist", "metamorphic", "gneiss", "metamorphic", "slate", "metamorphic",
                    "quartzite", "metamorphic", "rhyolite", "rhyolite"),
            Mineral.REDSTONE, Map.of("rhyolite", "rhyolite", "serpentinite", "serpentinite_red"),
            Mineral.LAPIS, Map.of("marble", "skarn"),
            Mineral.EMERALD, Map.of("marble", "skarn"));

    /** The system this mineral belongs to where it was struck, as a translation key. */
    static String of(ServerLevel level, BlockPos at, BlockState s) {
        FaultType setting = layingSetting(level, at.getX(), at.getZ());
        String own = ownMineral(s, setting);
        if (own != null) return own;
        if (s.is(Blocks.NETHER_GOLD_ORE) || s.is(Blocks.NETHER_QUARTZ_ORE) || s.is(Blocks.ANCIENT_DEBRIS)) return LINE + "nether";
        Mineral mineral = mineral(s);
        if (mineral == null) return LINE + "foreign";
        String rock = hostRock(level, at, s);
        return LINE + line(mineral, rock, companion(level, at, mineral, setting),
                (mineral == Mineral.COAL || mineral == Mineral.IRON) && basin(level, at, rock),
                mineral == Mineral.DIAMOND && ("peridotite".equals(rock) || touches(level, at, ModBlocks.PERIDOTITE.get(), ModBlocks.SERPENTINITE.get()))
                        && pipeGround(level, at.getX(), at.getZ()),
                mineral == Mineral.COPPER && onFlowTop(level, at));
    }

    /**
     * The table's answer for a mineral. {@code companion} is the line of the deposit minerals round it, or null;
     * the rest are what the ground shows: a basin, a pipe of mantle rock on old ground, the top of a lava flow in a
     * rift or over a hot spot. {@code rock} may be null.
     */
    static String line(Mineral mineral, String rock, String companion, boolean basin, boolean pipe, boolean flowTop) {
        if (companion != null) return companion;
        if (mineral == Mineral.COAL && basin) return "coal";
        if (mineral == Mineral.IRON && basin && "shale".equals(rock)) return "ironstone";
        if (mineral == Mineral.DIAMOND && pipe) return "kimberlite";
        if (mineral == Mineral.COPPER && flowTop) return "native_copper";
        Map<String, String> row = IN_ROCK.get(mineral);
        String told = row == null || rock == null ? null : row.get(rock);
        return told != null ? told : "scattered";
    }

    /**
     * The setting as the deposits were laid by it: the plates' own reading, the named mountains' faults not among it, and
     * the relief world's arcs, which stand well behind the trench and hold their porphyries in what the plates call interior.
     * Plates move only in the overworld.
     */
    private static FaultType layingSetting(ServerLevel level, int x, int z) {
        if (!Level.OVERWORLD.equals(level.dimension())) return FaultType.INTERIOR;
        PlateSample plate = TectonicMap.sampleCached(level, x, z);
        return laying(plate.faultType(), plate.faultDistance(), setting(level, x, z));
    }

    /** The plates' reading against the rock model's: an arc stands over it, except on a transform's lenses, which go by the fault alone. */
    static FaultType laying(FaultType plate, double faultDistance, Lithology.Setting rock) {
        if (plate == FaultType.TRANSFORM && faultDistance <= OreGenesis.LENS_REACH) return plate;
        return rock == Lithology.Setting.ARC ? FaultType.CONVERGENT_SUBDUCTION : plate;
    }

    /** The line of a block only deposits lay, by the setting; null for anything else. */
    private static String ownMineral(BlockState s, FaultType setting) {
        // The large bodies: what part of one this is.
        if (OreBodyBlocks.is(s)) {
            if (s.is(ModBlocks.COPPER_FLOAT.get()) || s.is(ModBlocks.GOLD_FLOAT.get())) return LINE + "float";
            if (s.is(ModBlocks.GOLD_GRAVEL.get())) return LINE + "placer";
            if (s.is(ModBlocks.GOSSAN_BROWN.get()) || s.is(ModBlocks.GOSSAN_ORANGE.get()) || s.is(ModBlocks.GOSSAN_YELLOW.get()))
                return LINE + "gossan";
            if (s.is(ModBlocks.MALACHITE_ROCK.get()) || s.is(ModBlocks.AZURITE_ROCK.get())) return LINE + "oxide_cap";
            if (s.is(ModBlocks.PYRITE_ROCK.get())) return LINE + "porphyry_halo";
            if (s.is(ModBlocks.COPPER_PORPHYRY.get())) return LINE + "porphyry_core";
            return LINE + "orogenic_gold";
        }
        if (s.is(ModBlocks.MALACHITE.get()) || s.is(ModBlocks.AZURITE.get())) return LINE + "oxide_cap";
        if (s.is(ModBlocks.CINNABAR.get())) return LINE + "epithermal";
        if (s.is(ModBlocks.GALENA.get())) return LINE + (setting == FaultType.TRANSFORM ? "fault_lens" : "vein");
        if (s.is(ModBlocks.QUARTZ_VEIN.get())) {
            return LINE + (setting == FaultType.CONVERGENT_COLLISION ? "orogenic_gold"
                    : setting == FaultType.CONVERGENT_SUBDUCTION ? "porphyry_stockwork"
                    : "vein");
        }
        if (s.is(ModBlocks.PYRITE.get()) || s.is(ModBlocks.CHALCOPYRITE.get())) {
            return LINE + switch (setting) {
                case CONVERGENT_SUBDUCTION -> s.is(ModBlocks.PYRITE.get()) ? "porphyry_halo" : "porphyry_core";
                case DIVERGENT -> "massive_sulfide";
                case TRANSFORM -> "fault_lens";
                default -> "vein";
            };
        }
        return null;
    }

    /** Which of the shared minerals a block is, by the tags every mod's ore of it carries; null where it is none of them. */
    private static Mineral mineral(BlockState s) {
        if (s.is(BlockTags.COAL_ORES) || s.is(Tags.Blocks.ORES_COAL)) return Mineral.COAL;
        if (s.is(BlockTags.IRON_ORES) || s.is(Tags.Blocks.ORES_IRON)) return Mineral.IRON;
        if (s.is(BlockTags.COPPER_ORES) || s.is(Tags.Blocks.ORES_COPPER)) return Mineral.COPPER;
        if (s.is(BlockTags.GOLD_ORES) || s.is(Tags.Blocks.ORES_GOLD)) return Mineral.GOLD;
        if (s.is(BlockTags.REDSTONE_ORES) || s.is(Tags.Blocks.ORES_REDSTONE)) return Mineral.REDSTONE;
        if (s.is(BlockTags.LAPIS_ORES) || s.is(Tags.Blocks.ORES_LAPIS)) return Mineral.LAPIS;
        if (s.is(BlockTags.DIAMOND_ORES) || s.is(Tags.Blocks.ORES_DIAMOND)) return Mineral.DIAMOND;
        if (s.is(BlockTags.EMERALD_ORES) || s.is(Tags.Blocks.ORES_EMERALD)) return Mineral.EMERALD;
        return null;
    }

    /** The mod's rock an ore sits in, by id: its own if it is a rock ore, otherwise one touching it; null for none. */
    private static String hostRock(ServerLevel level, BlockPos at, BlockState s) {
        Block own = RockOreBlocks.rockOf(s.getBlock());
        if (own != null) return BuiltInRegistries.BLOCK.getKey(own).getPath();
        for (Direction d : Direction.values()) {
            BlockPos n = at.relative(d);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) continue;
            BlockState t = level.getBlockState(n);
            if (RockOreBlocks.holdsOres(t)) return BuiltInRegistries.BLOCK.getKey(t.getBlock()).getPath();
        }
        return null;
    }

    /**
     * The line of the deposit whose minerals lie round this ore, or null. Only gold and copper share their deposits with
     * those minerals: veins and reefs for the one, a porphyry's core and cap for the other.
     */
    private static String companion(ServerLevel level, BlockPos at, Mineral mineral, FaultType setting) {
        if (mineral != Mineral.GOLD && mineral != Mineral.COPPER) return null;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -COMPANION_REACH; dx <= COMPANION_REACH; dx++) {
            for (int dy = -COMPANION_REACH; dy <= COMPANION_REACH; dy++) {
                for (int dz = -COMPANION_REACH; dz <= COMPANION_REACH; dz++) {
                    m.setWithOffset(at, dx, dy, dz);
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) continue;
                    BlockState t = level.getBlockState(m);
                    if (OreBodyBlocks.carried(t)) continue;
                    if (mineral == Mineral.GOLD) {
                        if (t.is(ModBlocks.QUARTZ_VEIN.get()) || t.is(ModBlocks.PYRITE.get()) || t.is(ModBlocks.CHALCOPYRITE.get())
                                || OreBodyBlocks.kind(t) == OreBodyBlocks.Kind.REEF) {
                            return setting == FaultType.CONVERGENT_COLLISION || OreBodyBlocks.is(t) ? "orogenic_gold" : "vein";
                        }
                    } else if (t.is(ModBlocks.CHALCOPYRITE.get()) || t.is(ModBlocks.MALACHITE.get()) || t.is(ModBlocks.AZURITE.get())
                            || OreBodyBlocks.kind(t) == OreBodyBlocks.Kind.PORPHYRY) {
                        return ownMineral(t, setting).substring(LINE.length());
                    }
                }
            }
        }
        return null;
    }

    /**
     * Whether the ground here is a basin's, where a seam lies, as far as the coal rule tells. Where the rule does not hold,
     * vanilla's coal is scattered through a basin as anywhere, and only the shale of a seam's roof marks one.
     */
    private static boolean basin(ServerLevel level, BlockPos at, String rock) {
        CoalGround.Room room = CoalGround.roomFor(level, level.getChunkSource().getGenerator(), at);
        if (room != null) return room == CoalGround.Room.BASIN;
        return Level.OVERWORLD.equals(level.dimension()) && ("shale".equals(rock) || touches(level, at, ModBlocks.SHALE.get()))
                && CoalGround.basin(level, at.getX(), at.getZ());
    }

    /** Whether this ground holds kimberlite pipes: old platform, far from any boundary, on the own world types. */
    static boolean pipeGround(ServerLevel level, int x, int z) {
        return setting(level, x, z) == Lithology.Setting.PLATFORM
                && TectonicMap.sampleCached(level, x, z).faultType() == FaultType.INTERIOR;
    }

    /** Whether an ore touches the basalt of a rift or a hot spot, where copper filled the flows' gas holes. */
    private static boolean onFlowTop(ServerLevel level, BlockPos at) {
        Lithology.Setting setting = setting(level, at.getX(), at.getZ());
        if (setting != Lithology.Setting.RIFT && setting != Lithology.Setting.HOTSPOT) return false;
        return touches(level, at, Blocks.BASALT, Blocks.SMOOTH_BASALT);
    }

    /** Whether any face of a block touches one of these. */
    private static boolean touches(ServerLevel level, BlockPos at, Block... rocks) {
        for (Direction d : Direction.values()) {
            BlockPos n = at.relative(d);
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, n)) continue;
            BlockState t = level.getBlockState(n);
            for (Block rock : rocks) if (t.is(rock)) return true;
        }
        return false;
    }

    /** The rock model's setting of a column, or null off the own world types. */
    private static Lithology.Setting setting(ServerLevel level, int x, int z) {
        if (!GeologyWorld.isOwn(level)) return null;
        return Lithology.column(TerrainContext.seed(), TerrainContext.params(), x, z).setting();
    }
}
