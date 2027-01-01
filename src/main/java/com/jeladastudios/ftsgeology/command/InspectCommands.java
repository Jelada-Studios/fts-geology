// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.mojang.brigadier.context.CommandContext;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.tectonics.PlateKind;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import com.jeladastudios.ftsgeology.tectonics.TectonicMap;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import java.util.ArrayList;
import java.util.Locale;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static com.jeladastudios.ftsgeology.command.TectonicCommands.*;

/** /geology plate, map, column, deepgen and suitability: read-only views of the model. */
public final class InspectCommands {

    private InspectCommands() {}

    static int plate(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        if (!GeyserConfig.TECTONICS_ENABLED.get()) {
            source.sendFailure(Component.translatable("command.fts_geology.tectonics_are_disabled_in_the_config"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        var reading = com.jeladastudios.ftsgeology.tectonics.GroundReading.at(level, at.getX(), at.getZ());
        PlateSample s = reading.boundary();

        source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics_s_s", at.getX(), at.getZ())
                .withStyle(ChatFormatting.GOLD), false);
        PlateSample here = reading.here();
        source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.plate", TectonicMap.plateCode(here.plateId()), here.plateKind(), dec(here.plateBearing(), 0), dec(here.plateSpeed() * PlateSample.CM_PER_YEAR, 2)), false);
        // In a rift, an arc or a belt the boundary's kind, however far past its fault zone the column lies.
        FaultType shown = reading.nothingNear() ? s.faultType() : s.boundaryType();
        source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.boundary", shown, dec(s.faultDistance(), 0))
                .withStyle(colorOf(shown)), false);
        // A rift lent across a junction parts two other plates: "against" would read as against the plate named above.
        if (s.plateId() == here.plateId()) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.neighbour", TectonicMap.plateCode(s.neighbourId()), s.neighbourKind(), String.format(Locale.ROOT, "%+.2f", s.convergence() * PlateSample.CM_PER_YEAR), dec(s.shear() * PlateSample.CM_PER_YEAR, 2)), false);
        } else {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.between", TectonicMap.plateCode(s.plateId()), s.plateKind(), TectonicMap.plateCode(s.neighbourId()), s.neighbourKind(), String.format(Locale.ROOT, "%+.2f", s.convergence() * PlateSample.CM_PER_YEAR), dec(s.shear() * PlateSample.CM_PER_YEAR, 2)), false);
        }
        if (s.faultType() == com.jeladastudios.ftsgeology.tectonics.FaultType.CONVERGENT_SUBDUCTION
                || s.faultType() == com.jeladastudios.ftsgeology.tectonics.FaultType.CONVERGENT_COLLISION) {
            source.sendSuccess(() -> Component.translatable(s.downGoing()
                    ? "command.fts_geology.tectonics.side_under" : "command.fts_geology.tectonics.side_over",
                    String.format(Locale.ROOT, "%.2f", s.faultNormalX()), String.format(Locale.ROOT, "%.2f", s.faultNormalZ())), false);
        }
        source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.stress", dec(s.stress(), 2), bar(s.stress())), false);
        if (s.onFault() || reading.nothingNear()) {
            source.sendSuccess(() -> Component.translatable(describeKey(s)).withStyle(ChatFormatting.GRAY), false);
        }
        if (reading.setting().key() != null) {
            source.sendSuccess(() -> Component.literal("  ").append(Component.translatable(reading.setting().key())).withStyle(ChatFormatting.GRAY), false);
        }

        // Hotspot state: the intraplate story a boundary map alone cannot tell.
        // Yellowstone counted as the hotspot it stands on, and named where it is the one here (YellowstoneHotspot).
        HotspotMap.Hotspot hot = com.jeladastudios.ftsgeology.tectonics.YellowstoneHotspot.sample(level, at.getX(), at.getZ());
        if (hot.strength() > 0) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.hotspot", dec(hot.strength(), 2), bar(hot.strength())).withStyle(ChatFormatting.LIGHT_PURPLE), false);
            if (com.jeladastudios.ftsgeology.tectonics.YellowstoneHotspot.named(level, at.getX(), at.getZ())) {
                source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.hotspot_yellowstone")
                        .withStyle(ChatFormatting.LIGHT_PURPLE), false);
            }
        } else if (hot.onTrail()) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.hotspot_trail", dec(hot.trailAge() * 100, 0)).withStyle(ChatFormatting.LIGHT_PURPLE), false);
        }

        if (s.faultType() != FaultType.INTERIOR) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.typical_focus",
                            DepthScale.format(s.faultType().typicalQuakeDepth() * 1000.0))
                    .withStyle(ChatFormatting.DARK_AQUA), false);
        }

        GeothermalSuitability.Suitability fit = GeothermalSuitability.at(level, at.getX(), at.getZ());
        source.sendSuccess(() -> Component.translatable("command.fts_geology.tectonics.suitability", dec(fit.volcano(), 2), dec(fit.geyser(), 2), dec(fit.hotSpring(), 2)), false);
        return 1;
    }

    static int map(CommandContext<CommandSourceStack> ctx, int requestedStep) {
        CommandSourceStack source = ctx.getSource();
        if (!GeyserConfig.TECTONICS_ENABLED.get()) {
            source.sendFailure(Component.translatable("command.fts_geology.tectonics_are_disabled_in_the_config"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        // Default zoom shows roughly two plate widths across, so at least one boundary is in view.
        int step = requestedStep > 0
                ? requestedStep
                : Math.max(16, (int) (com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().plateScale() * 2.0 / MAP_SIZE));
        int half = MAP_SIZE / 2;

        source.sendSuccess(() -> Component.translatable("command.fts_geology.plate_map_s_blocks_per_cell", step).withStyle(ChatFormatting.GOLD), false);

        // 625 columns of pure maths: computed on a worker thread, printed on the server thread.
        final int fstep = step, fhalf = half;
        CompletableFuture
                .supplyAsync(() -> renderGrid(level, at, fstep, fhalf), Util.backgroundExecutor())
                .thenAcceptAsync(rows -> {
                    for (MutableComponent row : rows) {
                        source.sendSuccess(() -> row, false);
                    }
                    source.sendSuccess(() -> Component.translatable("command.fts_geology.collision_v_subduction_rift_transform_ho")
                            .withStyle(ChatFormatting.GRAY), false);
                }, level.getServer())
                .exceptionally(t -> {
                    source.sendFailure(Component.translatable("command.fts_geology.map_failed_s", t));
                    return null;
                });
        return 1;
    }

    /** Builds the map rows. Pure computation over the seed - safe to run off the server thread. */
    static List<MutableComponent> renderGrid(ServerLevel level, BlockPos at, int step, int half) {
        List<MutableComponent> rows = new ArrayList<>();
        for (int row = -half; row <= half; row++) {
            // Literal glyphs, not translation keys: one character wide and matched to the legend.
            MutableComponent line = Component.literal("");
            for (int col = -half; col <= half; col++) {
                int wx = at.getX() + col * step;
                int wz = at.getZ() + row * step;
                if (row == 0 && col == 0) {
                    line.append(Component.literal("@").withStyle(ChatFormatting.WHITE, ChatFormatting.BOLD));
                    continue;
                }
                if (com.jeladastudios.ftsgeology.tectonics.YellowstoneHotspot.sample(level, wx, wz).strength() > 0.25) {
                    line.append(Component.literal("*").withStyle(ChatFormatting.LIGHT_PURPLE));
                    continue;
                }
                PlateSample s = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.platesCached(level, wx, wz);
                line.append(Component.literal(String.valueOf(glyph(s))).withStyle(colorOf(s.faultType())));
            }
            rows.add(line);
        }
        return rows;
    }
    /** One character for a sampled column: fault symbol on a boundary, plain ground inside a plate. */
    static char glyph(PlateSample s) {
        return switch (s.faultType()) {
            case CONVERGENT_COLLISION -> '^';
            case CONVERGENT_SUBDUCTION -> 'V';
            case DIVERGENT -> '~';
            case TRANSFORM -> '=';
            case INTERIOR -> s.plateKind() == PlateKind.OCEANIC ? ',' : '.';
        };
    }

    static ChatFormatting colorOf(FaultType type) {
        return switch (type) {
            case CONVERGENT_COLLISION -> ChatFormatting.GOLD;
            case CONVERGENT_SUBDUCTION -> ChatFormatting.RED;
            case DIVERGENT -> ChatFormatting.AQUA;
            case TRANSFORM -> ChatFormatting.YELLOW;
            case INTERIOR -> ChatFormatting.DARK_GRAY;
        };
    }

    /** Plain-language note on what this boundary would build in the real world. */
    static String describeKey(PlateSample s) {
        return switch (s.faultType()) {
            case CONVERGENT_COLLISION  -> "command.fts_geology.tectonics.setting.collision";
            case CONVERGENT_SUBDUCTION -> "command.fts_geology.tectonics.setting.subduction";
            case DIVERGENT             -> "command.fts_geology.tectonics.setting.rift";
            case TRANSFORM             -> "command.fts_geology.tectonics.setting.transform";
            case INTERIOR              -> "command.fts_geology.tectonics.setting.interior";
        };
    }

    /** What the boundary should have left in the column here, for reading a section against. */
    static String expectedKey(FaultType type) {
        return switch (type) {
            case CONVERGENT_COLLISION  -> "command.fts_geology.column.expected.collision";
            case CONVERGENT_SUBDUCTION -> "command.fts_geology.column.expected.subduction";
            case DIVERGENT             -> "command.fts_geology.column.expected.rift";
            case TRANSFORM             -> "command.fts_geology.column.expected.transform";
            case INTERIOR              -> "command.fts_geology.column.expected.interior";
        };
    }

    /**
     * Renders a decimal for display: the translation formatter throws on {@code %.2f}, and
     * {@link Locale#ROOT} keeps the separator a dot.
     */
    public static String dec(double v, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", v);
    }

    public static String bar(double v) {
        int filled = (int) Math.round(Math.max(0.0, Math.min(1.0, v)) * 10);
        return "[" + "#".repeat(filled) + "-".repeat(10 - filled) + "]";
    }

    // === /geology water =====================================================

    /** The water in the ground here: the soil's layers, water standing on it, and the groundwater. */
    static int water(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        com.jeladastudios.ftsgeology.hydrology.SoilWater.Reading r =
                com.jeladastudios.ftsgeology.hydrology.SoilWater.at(level, at.getX(), at.getZ());
        if (r == null) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.water.none").withStyle(ChatFormatting.GRAY), false);
            return 0;
        }
        Component soil = Component.translatable("command.fts_geology.water.soil." + r.soil().name().toLowerCase(Locale.ROOT));
        source.sendSuccess(() -> Component.translatable("command.fts_geology.water.header", at.getX(), at.getZ(), soil)
                .withStyle(ChatFormatting.GOLD), false);
        if (r.soil() == com.jeladastudios.ftsgeology.hydrology.SoilWater.Soil.WATER) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.water.open").withStyle(ChatFormatting.AQUA), false);
            return 1;
        }
        if (!r.soil().ground()) return 1;
        source.sendSuccess(() -> Component.translatable("command.fts_geology.water.layers",
                pct(r.topSat()), dec(r.top(), 1), pct(r.rootSat()), dec(r.root(), 0),
                pct(r.deepSat()), dec(r.deep(), 0)).withStyle(ChatFormatting.AQUA), false);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.water.usable",
                pct(r.rootAvailable()), bar(r.rootAvailable())).withStyle(ChatFormatting.AQUA), false);
        float salt = com.jeladastudios.ftsgeology.hydrology.SoilWater.saltAt(level, at.getX(), at.getZ());
        if (salt >= 0.01f) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.water.salt", pct(salt))
                    .withStyle(ChatFormatting.AQUA), false);
        }
        double lowered = com.jeladastudios.ftsgeology.hydrology.Aquifer.drawdown(level, at.getX() + 0.5, at.getZ() + 0.5);
        String table = r.depth() < 0 ? "?" : dec(Math.max(0, r.depth() - r.table() + lowered), 1);
        String usual = r.depth() < 0 ? "?" : String.valueOf(r.depth());
        source.sendSuccess(() -> Component.translatable("command.fts_geology.water.ground", dec(r.pond(), 1), table, usual,
                (r.table() >= 0 ? "+" : "") + dec(r.table(), 2)).withStyle(ChatFormatting.AQUA), false);
        if (lowered >= 0.05) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.water.wells", dec(lowered, 2),
                    com.jeladastudios.ftsgeology.hydrology.Aquifer.count(level)).withStyle(ChatFormatting.AQUA), false);
        }
        double[] settled = com.jeladastudios.ftsgeology.hydrology.SoilWater.settling(level, at.getX(), at.getZ());
        if (settled != null && settled[2] >= 0.05) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.water.subsidence", dec(settled[0], 2),
                    (int) settled[1], dec(settled[2], 2)).withStyle(ChatFormatting.AQUA), false);
        }
        source.sendSuccess(() -> Component.translatable("command.fts_geology.water.looked", dec(r.hoursSinceLook(), 1),
                r.grassDryness(), dec(r.droughtHours() / 168.0, 1)).withStyle(ChatFormatting.DARK_GRAY), false);
        return 1;
    }

    public static String pct(double v) {
        return String.valueOf((int) Math.round(100 * v));
    }

    // === /geology map (item) ================================================

    /**
     * Hands the player a real filled map painted with the fault network. This is the only way to see
     * how boundaries actually run - where they curve, and where three of them meet at a junction.
     */
    static int mapItem(CommandContext<CommandSourceStack> ctx, int requestedPixel) {
        CommandSourceStack source = ctx.getSource();
        if (!GeyserConfig.TECTONICS_ENABLED.get()) {
            source.sendFailure(Component.translatable("command.fts_geology.tectonics_are_disabled_in_the_config"));
            return 0;
        }
        if (!(source.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)) {
            source.sendFailure(Component.translatable("command.fts_geology.only_a_player_can_be_handed_a_map"));
            return 0;
        }
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        // Default zoom fits roughly two plate widths across the 128-pixel image.
        int perPixel = requestedPixel > 0
                ? requestedPixel
                : Math.max(1, (int) (com.jeladastudios.ftsgeology.tectonics.GeologyParams.current().plateScale() * 2.0 / 128));
        final int fx = at.getX(), fz = at.getZ(), fpp = perPixel;

        source.sendSuccess(() -> Component.translatable("command.fts_geology.surveying_the_plates")
                .withStyle(ChatFormatting.GRAY), false);

        // 16384 pixels of Voronoi maths is far too much for a tick, and none of it touches the
        // world, so it is rendered on a worker thread and only the finished array comes back.
        CompletableFuture
                .supplyAsync(() -> FaultMap.render(level, fx, fz, fpp), Util.backgroundExecutor())
                .thenAcceptAsync(colours -> {
                    var stack = FaultMap.toItem(level, fx, fz, colours, fpp);
                    if (!player.getInventory().add(stack)) {
                        player.drop(stack, false);
                    }
                    source.sendSuccess(() -> Component.translatable("command.fts_geology.fault_map_drawn_at_s_blocks_per_pixel_s_", fpp, (fpp * 128)).withStyle(ChatFormatting.GREEN), false);
                }, level.getServer())
                .exceptionally(t -> {
                    source.sendFailure(Component.translatable("command.fts_geology.map_failed_s", t));
                    return null;
                });
        return 1;
    }

    /** One run of the same deposit in a column, for the deposits part of /geology column. */
    record OreRun(int topY, int bottomY, String blockName, String genesisKey) {}

    /** The process that left this block where it is, as a translation key, or null where that cannot be known. */
    public static String oreGenesisKey(net.minecraft.world.level.block.state.BlockState st) {
        if (st.is(ModBlocks.COOLING_LAVA_CRUST.get())) return "command.fts_geology.column.horizon.magma_sill";
        if (st.is(ModBlocks.CHALCOPYRITE.get())) return "command.fts_geology.column.ore.chalcopyrite";
        if (st.is(ModBlocks.MALACHITE.get())) return "command.fts_geology.column.ore.malachite";
        if (st.is(ModBlocks.AZURITE.get())) return "command.fts_geology.column.ore.azurite";
        if (st.is(ModBlocks.QUARTZ_VEIN.get())) return "command.fts_geology.column.ore.quartz_vein";
        if (st.is(ModBlocks.PYRITE.get())) return "command.fts_geology.column.ore.pyrite";
        if (st.is(ModBlocks.CINNABAR.get())) return "command.fts_geology.column.ore.cinnabar";
        if (st.is(ModBlocks.GALENA.get())) return "command.fts_geology.column.ore.galena";
        if (com.jeladastudios.ftsgeology.worldgen.OreBodyBlocks.kind(st) == com.jeladastudios.ftsgeology.worldgen.OreBodyBlocks.Kind.PORPHYRY)
            return "command.fts_geology.column.ore.porphyry_body";
        if (com.jeladastudios.ftsgeology.worldgen.OreBodyBlocks.kind(st) == com.jeladastudios.ftsgeology.worldgen.OreBodyBlocks.Kind.REEF)
            return "command.fts_geology.column.ore.reef_body";
        // Vanilla ores get no story: a column cannot tell a vein this laid from one vanilla scattered.
        return null;
    }

    /** What a setting should hold, said when a column happens to miss every deposit in it. */
    static String orePotentialKey(FaultType type) {
        return switch (type) {
            case CONVERGENT_SUBDUCTION -> "command.fts_geology.column.potential.subduction";
            case CONVERGENT_COLLISION -> "command.fts_geology.column.potential.collision";
            case DIVERGENT -> "command.fts_geology.column.potential.rift";
            case TRANSFORM -> "command.fts_geology.column.potential.transform";
            case INTERIOR -> "command.fts_geology.column.potential.interior";
        };
    }

    // === /geology column ====================================================

    /**
     * Prints the vertical section under the player, bedrock to surface, so generation can be checked
     * without digging.
     */
    /** A soil sample of the ground under the source, as the hammer takes it: for checking without a player. */
    static int soil(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        int top = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, at.getX(), at.getZ());
        if (top == Integer.MIN_VALUE) top = level.getHeight(
                net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, at.getX(), at.getZ()) - 1;
        BlockPos ground = new BlockPos(at.getX(), top, at.getZ());
        net.minecraft.world.level.block.state.BlockState st = level.getBlockState(ground);
        String head = "soil sample at " + ground.getX() + " " + ground.getY() + " " + ground.getZ() + " ("
                + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()) + ")";
        source.sendSuccess(() -> Component.literal(head), false);
        for (Component line : com.jeladastudios.ftsgeology.instrument.SoilSampling.read(level, ground)) {
            source.sendSuccess(() -> line, false);
        }
        return 1;
    }

    static int column(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        PlateSample s = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.plates(level, at.getX(), at.getZ());

        int top = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, at.getX(), at.getZ());
        if (top == Integer.MIN_VALUE) top = level.getHeight(
                net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, at.getX(), at.getZ());
        int bottom = level.getMinBuildHeight();

        source.sendSuccess(() -> Component.translatable("command.fts_geology.column.header", at.getX(), at.getZ(), s.faultType(), dec(s.stress(), 2)).withStyle(ChatFormatting.GOLD), false);

        // Walk down, collapsing runs of the same block so a 380-block column reads as a dozen lines.
        List<String> lines = new ArrayList<>();
        String runName = null;
        int runTop = top;
        int shown = 0;
        // Deposits are gathered in the same walk, including below the 26-line cut-off.
        List<OreRun> ores = new ArrayList<>();
        String oreName = null, oreKey = null;
        int oreTop = 0, oreBottom = 0;
        for (int y = top; y >= bottom; y--) {
            net.minecraft.world.level.block.state.BlockState st =
                    level.getBlockState(new BlockPos(at.getX(), y, at.getZ()));
            String name = st.isAir() ? "air"
                    : net.minecraft.core.registries.BuiltInRegistries.BLOCK
                            .getKey(st.getBlock()).getPath();
            if (shown < 26) {
                if (runName == null) {
                    runName = name;
                    runTop = y;
                } else if (!runName.equals(name)) {
                    lines.add(String.format("  Y %4d..%4d  %s", y + 1, runTop, runName));
                    shown++;
                    runName = name;
                    runTop = y;
                }
            }
            boolean deposit = com.jeladastudios.ftsgeology.instrument.RockTypes.classify(st)
                    == com.jeladastudios.ftsgeology.instrument.RockTypes.Rock.ORE
                    || st.is(ModBlocks.COOLING_LAVA_CRUST.get());
            if (deposit && name.equals(oreName)) {
                oreBottom = y;
            } else {
                if (oreName != null) ores.add(new OreRun(oreTop, oreBottom, oreName, oreKey));
                oreName = deposit ? name : null;
                oreKey = deposit ? oreGenesisKey(st) : null;
                oreTop = y;
                oreBottom = y;
            }
        }
        if (oreName != null) ores.add(new OreRun(oreTop, oreBottom, oreName, oreKey));
        if (runName != null && shown < 26) {
            lines.add(String.format("  Y %4d..%4d  %s", bottom, runTop, runName));
        }
        // Literal: each line is a column-aligned "Y  64.. 71  Stone" row built by String.format, and
        // the block name inside it is already localised by Minecraft.
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
        }

        // And the deposits in it, named for the process. The Y range is formatted here, since
        // translations take a plain %s.
        source.sendSuccess(() -> Component.translatable("command.fts_geology.column.ores_header")
                .withStyle(ChatFormatting.GOLD), false);
        if (ores.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.column.no_ores_here",
                    Component.translatable(orePotentialKey(s.faultType()))).withStyle(ChatFormatting.DARK_GRAY), false);
        }
        for (OreRun r : ores) {
            String range = String.format(Locale.ROOT, "%4d..%4d", r.bottomY(), r.topY());
            MutableComponent line = r.genesisKey() == null
                    ? Component.translatable("command.fts_geology.column.ore_entry_plain", range, r.blockName())
                    : Component.translatable("command.fts_geology.column.ore_entry",
                            range, r.blockName(), Component.translatable(r.genesisKey()));
            source.sendSuccess(() -> line.withStyle(ChatFormatting.YELLOW), false);
        }

        // Name what the boundary should have left here, so the section can be read against it.
        source.sendSuccess(() -> Component.translatable("command.fts_geology.expected_here_s",
                        Component.translatable(expectedKey(s.faultType())))
                .withStyle(ChatFormatting.DARK_AQUA), false);

        // Groundwater. Printed here rather than in its own command because the question it answers
        // - why is there a spring on this ledge and not that one - is a question about the section.
        var w = com.jeladastudios.ftsgeology.hydrology.WaterTable.sample(level, at.getX(), at.getZ());

        // Depth to the ground actually here, not the generator's: they differ wherever the mod built
        // something, and on a volcano the difference is the whole cone.
        final int ground = top;
        int depth = Math.max(0, ground - w.tableY());
        if (w.head() >= ground && ground > level.getSeaLevel()) {
            source.sendSuccess(() -> Component.translatable(
                    "command.fts_geology.column.spring_line", w.tableY(), w.head() - ground)
                    .withStyle(ChatFormatting.AQUA), false);
        } else {
            final int d = depth;
            source.sendSuccess(() -> Component.translatable(
                    "command.fts_geology.column.water_table", w.tableY(), d)
                    .withStyle(ChatFormatting.AQUA), false);
        }
        source.sendSuccess(() -> Component.translatable(
                "command.fts_geology.column.water_detail", w.base(), w.regional(), w.unsaturated())
                .withStyle(ChatFormatting.DARK_GRAY), false);
        // Say so when the ground here is not the ground the generator made, so a reading taken on a
        // volcano or in a quake scar can be understood rather than reported as a wrong number.
        if (Math.abs(ground - w.localSurface()) >= 3) {
            source.sendSuccess(() -> Component.translatable(
                    "command.fts_geology.column.ground_moved",
                    ground - w.localSurface(), w.localSurface())
                    .withStyle(ChatFormatting.DARK_GRAY), false);
        }
        if (s.stress() < 0.25 && s.faultType() != FaultType.INTERIOR) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.stress_is_below_0_25_so_this_column_is_o")
                    .withStyle(ChatFormatting.YELLOW), false);
        }
        return 1;
    }

    // === /geology deepgen ===================================================

    /**
     * Rebuilds the deep boundary geology around the player now, rather than waiting for visited
     * chunks to regenerate as you travel.
     *
     * @param chunkRadius 0 for the chunk you are in, up to 8 for a 17x17 chunk block
     */
    static int deepgen(CommandContext<CommandSourceStack> ctx, int chunkRadius) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        net.minecraft.world.level.ChunkPos centre = new net.minecraft.world.level.ChunkPos(at);
        PlateSample s = com.jeladastudios.ftsgeology.tectonics.LandmarkFaults.sample(level, at.getX(), at.getZ());

        int done = 0, blocks = 0;
        String note = null;
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                net.minecraft.world.level.ChunkPos cp =
                        new net.minecraft.world.level.ChunkPos(centre.x + dx, centre.z + dz);
                // Never force a load: a chunk that is not here simply gets its geology when it is.
                if (level.getChunkSource().getChunkNow(cp.x, cp.z) == null) continue;
                net.minecraft.util.RandomSource rng = net.minecraft.util.RandomSource.create(
                        level.getSeed() ^ (((long) cp.x) << 32 | (cp.z & 0xFFFFFFFFL)));
                com.jeladastudios.ftsgeology.worldgen.DeepStructure.Report r =
                        new com.jeladastudios.ftsgeology.worldgen.DeepStructure.Report();
                com.jeladastudios.ftsgeology.worldgen.DeepStructure.generate(level, cp, r);
                blocks += r.blocks;
                if (r.note != null) note = r.note;
                com.jeladastudios.ftsgeology.worldgen.OceanicRidge.generate(level, cp, rng);
                blocks += com.jeladastudios.ftsgeology.worldgen.OreGenesis.generate(level, cp);
                done++;
            }
        }

        final int count = done;
        final int placed = blocks;
        final String why = note;
        source.sendSuccess(() -> Component.translatable("command.fts_geology.deepgen.done", count, cp0(centre), cp1(centre), s.faultType(), dec(s.stress(), 2), placed).withStyle(ChatFormatting.GREEN), false);
        if (placed == 0 && why != null) {
            final String w = why;
            source.sendSuccess(() -> Component.translatable("command.fts_geology.nothing_placed_s", w)
                    .withStyle(ChatFormatting.YELLOW), false);
        }
        if (s.stress() < 0.25) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.note_stress_here_is_too_low_for_deep_str")
                    .withStyle(ChatFormatting.GRAY), false);
        }
        return 1;
    }

    static int cp0(net.minecraft.world.level.ChunkPos cp) { return cp.x; }

    static int cp1(net.minecraft.world.level.ChunkPos cp) { return cp.z; }

    // === /geology suitability ===============================================

    /** Explains, for this exact column, why a geyser or volcano can or cannot form here. */
    static int suitability(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        GeothermalSuitability.Suitability fit = GeothermalSuitability.at(level, at.getX(), at.getZ());

        source.sendSuccess(() -> Component.translatable("command.fts_geology.geothermal_suitability_here")
                .withStyle(ChatFormatting.GOLD), false);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.suitability.volcano", dec(fit.volcano(), 2), bar(fit.volcano())), false);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.suitability.geyser", dec(fit.geyser(), 2), bar(fit.geyser())), false);
        source.sendSuccess(() -> Component.translatable("command.fts_geology.suitability.springs", dec(fit.hotSpring(), 2), bar(fit.hotSpring())), false);
        String painted = com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.label(level, at.getX(), at.getZ());
        if (!painted.isEmpty()) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.the_world_generator_already_put_s_here_s", painted).withStyle(ChatFormatting.LIGHT_PURPLE), false);
        }
        HotspotMap.Hotspot spot = HotspotMap.sample(level, at.getX(), at.getZ());
        if (spot.strength() > 0) {
            double basin = HotspotMap.basinStrength(level, at.getX(), at.getZ());
            source.sendSuccess(() -> Component.translatable("command.fts_geology.suitability.basin", dec(basin, 2), bar(basin),
                    Component.translatable(basin > 0.15
                            ? "command.fts_geology.suitability.basin_dense"
                            : "command.fts_geology.suitability.basin_quiet"))
                    .withStyle(ChatFormatting.LIGHT_PURPLE), false);
        }
        String reason = GeothermalSuitability.reason(level, at.getX(), at.getZ(), fit);
        source.sendSuccess(() -> Component.translatable(reason)
                .withStyle(ChatFormatting.GRAY), false);
        return 1;
    }
}
