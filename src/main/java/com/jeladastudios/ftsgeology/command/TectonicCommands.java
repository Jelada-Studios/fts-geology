// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.command;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.magma.MagmaBody;
import com.jeladastudios.ftsgeology.magma.MagmaField;
import com.jeladastudios.ftsgeology.quake.Earthquake;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import net.minecraft.Util;
import com.jeladastudios.ftsgeology.tectonics.FaultType;
import com.jeladastudios.ftsgeology.tectonics.PlateSample;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import com.jeladastudios.ftsgeology.volcano.VolcanoBuilder;
import com.jeladastudios.ftsgeology.volcano.VolcanoSize;
import com.jeladastudios.ftsgeology.volcano.VolcanoType;
import com.jeladastudios.ftsgeology.worldgen.HotSpringShape;
import com.jeladastudios.ftsgeology.worldgen.SurfaceFeatures;
import com.jeladastudios.ftsgeology.worldgen.HotSpringSites;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import static com.jeladastudios.ftsgeology.command.InspectCommands.*;
import static com.jeladastudios.ftsgeology.command.FindCommands.*;

/**
 * The {@code /geology} command tree. Inspection and search live in {@link InspectCommands} and
 * {@link FindCommands}; quakes and placement are here.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class TectonicCommands {

    private TectonicCommands() {}

    /** Side of the chat map, in cells. Odd so the player sits exactly in the middle. */
    static final int MAP_SIZE = 25;

    /** The mod's own commands read the river network exactly, and may wait for it; see RiverNetwork.mayWait. */
    @SubscribeEvent
    public static void onCommand(net.minecraftforge.event.CommandEvent event) {
        String cmd = event.getParseResults().getReader().getString();
        // Run through /execute too: placed with "positioned", a river hash read only the squares already built.
        if (cmd.startsWith("geology") || cmd.startsWith("/geology") || cmd.contains(" run geology ")) {
            com.jeladastudios.ftsgeology.hydrology.RiverNetwork.mayWaitThisTick(
                    event.getParseResults().getContext().getSource().getServer());
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        com.jeladastudios.ftsgeology.command.CommandAccess.register(event.getDispatcher(),
                Commands.literal("geology")
                        .requires(com.jeladastudios.ftsgeology.command.CommandAccess::op)
                        .then(Commands.literal("plate").executes(InspectCommands::plate))
                        .then(com.jeladastudios.ftsgeology.volcano.preview.CalderaPreview.command())
                        .then(com.jeladastudios.ftsgeology.volcano.preview.CalderaPreview.yellowstone())
                        .then(com.jeladastudios.ftsgeology.volcano.preview.CalderaPreview.plinian())
                        .then(com.jeladastudios.ftsgeology.volcano.VolcanoCommand.command())
                        .then(com.jeladastudios.ftsgeology.util.ServerReport.command())
                        .then(com.jeladastudios.ftsgeology.volcano.VolcanoRepair.command())
                        .then(com.jeladastudios.ftsgeology.volcano.preview.BombScar.command())
                        .then(com.jeladastudios.ftsgeology.volcano.preview.BurntLand.command())
                        .then(com.jeladastudios.ftsgeology.volcano.preview.BombMarks.command())
                        .then(com.jeladastudios.ftsgeology.volcano.preview.AshVeil.command())
                        .then(com.jeladastudios.ftsgeology.volcano.preview.VolcanicWinter.command())
                        .then(com.jeladastudios.ftsgeology.compat.ToughAsNailsTemperature.command())
                        .then(com.jeladastudios.ftsgeology.heating.HeatNetwork.command())
                        .then(com.jeladastudios.ftsgeology.hydrology.FertileTicks.command())
                        .then(com.jeladastudios.ftsgeology.hydrology.Reservoirs.command())
                        .then(Commands.literal("suitability").executes(InspectCommands::suitability))
                        .then(Commands.literal("column").executes(InspectCommands::column))
                        .then(com.jeladastudios.ftsgeology.panel.GeoPanel.command())
                        .then(Commands.literal("magma")
                                .executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    return magma(ctx.getSource(), at.getX(), at.getZ());
                                })
                                .then(Commands.argument("x", IntegerArgumentType.integer(-30_000_000, 30_000_000))
                                        .then(Commands.argument("z", IntegerArgumentType.integer(-30_000_000, 30_000_000))
                                                .executes(ctx -> magma(ctx.getSource(),
                                                        IntegerArgumentType.getInteger(ctx, "x"),
                                                        IntegerArgumentType.getInteger(ctx, "z"))))))
                        .then(Commands.literal("soil").executes(InspectCommands::soil))
                        .then(BuiltCommands.node())
                        .then(ExperimentCommands.node())
                        .then(RiskCommands.node())
                        .then(Commands.literal("slope").executes(ctx -> {
                            BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                            String s = com.jeladastudios.ftsgeology.quake.SlopeSupport.describe(ctx.getSource().getLevel(),
                                    at.getX(), at.getZ());
                            ctx.getSource().sendSuccess(() -> Component.literal(s), false);
                            return 1;
                        }))
                        .then(Commands.literal("water").executes(InspectCommands::water)
                                .then(Commands.literal("weather")
                                        .then(waterWeather("dry", false))
                                        .then(waterWeather("wet", true))))
                        .then(Commands.literal("deepgen")
                                .executes(ctx -> deepgen(ctx, 0))
                                .then(Commands.argument("chunkRadius", IntegerArgumentType.integer(0, 8))
                                        .executes(ctx -> deepgen(ctx,
                                                IntegerArgumentType.getInteger(ctx, "chunkRadius")))))
                        .then(Commands.literal("map")
                                .executes(ctx -> mapItem(ctx, 0))
                                .then(Commands.literal("chat")
                                        .executes(ctx -> map(ctx, 0))
                                        .then(Commands.argument("blocksPerCell", IntegerArgumentType.integer(16, 20000))
                                                .executes(ctx -> map(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "blocksPerCell")))))
                                .then(Commands.argument("blocksPerPixel", IntegerArgumentType.integer(1, 20000))
                                        .executes(ctx -> mapItem(ctx,
                                                IntegerArgumentType.getInteger(ctx, "blocksPerPixel")))))
                        .then(Commands.literal("find")
                                // The small composite volcanoes, from their seeded slots (FindCommands.findVolcano).
                                .then(Commands.literal("volcano")
                                        .executes(ctx -> findVolcano(ctx, null, false))
                                        .then(Commands.literal("tp").requires(CommandAccess::op).executes(ctx -> findVolcano(ctx, null, true)))
                                        .then(Commands.argument("activity", StringArgumentType.word())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(VOLCANO_ACTIVITIES, b))
                                                .executes(ctx -> findVolcano(ctx,
                                                        StringArgumentType.getString(ctx, "activity"), false))
                                                .then(Commands.literal("tp").requires(CommandAccess::op).executes(ctx -> findVolcano(ctx,
                                                        StringArgumentType.getString(ctx, "activity"), true)))))
                                // Yellowstone as a word of its own, so its named places follow it with Tab.
                                .then(yellowstoneFind())
                                .then(Commands.argument("setting", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(SETTINGS, b))
                                        .executes(ctx -> find(ctx,
                                                StringArgumentType.getString(ctx, "setting"), false))
                                        // tp and seams are the operators' only; find and field themselves are open to
                                        // players where the server allows it (CommandAccess.PLAYER_FIND, PlayerFinding).
                                        .then(Commands.literal("tp").requires(CommandAccess::op).executes(ctx -> find(ctx,
                                                StringArgumentType.getString(ctx, "setting"), true)))))
                        .then(Commands.literal("field")
                                .executes(ctx -> field(ctx, null, false))
                                .then(Commands.literal("tp").requires(CommandAccess::op).executes(ctx -> field(ctx, null, true)))
                                .then(Commands.literal("seams").requires(CommandAccess::op).executes(FindCommands::fieldSeams))
                                .then(Commands.argument("type", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(VOLCANO_TYPES, b))
                                        .executes(ctx -> field(ctx,
                                                StringArgumentType.getString(ctx, "type"), false))
                                        .then(Commands.literal("tp").requires(CommandAccess::op).executes(ctx -> field(ctx,
                                                StringArgumentType.getString(ctx, "type"), true)))))
                        .then(Commands.literal("quake")
                                .executes(ctx -> quake(ctx, null, 0))
                                .then(Commands.literal("cancel").executes(ctx -> {
                                    int n = com.jeladastudios.ftsgeology.quake.Earthquake.callOff(ctx.getSource().getServer());
                                    int v = com.jeladastudios.ftsgeology.volcano.VolcanoJob.clear();
                                    ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.cancelled_s_running_earthquake_s_and_s_v", n, v)
                                            .withStyle(ChatFormatting.YELLOW), false);
                                    return 1;
                                }))
                                // The quakes of this level stopped where they are: shaking, falling walls and slides end,
                                // the broken ground stays as it is (Earthquake.stop). Operators only, whoever else may
                                // use the mod's commands.
                                .then(Commands.literal("stop").requires(src -> src.hasPermission(2)).executes(ctx -> {
                                    int n = com.jeladastudios.ftsgeology.quake.Earthquake.stop(ctx.getSource().getLevel());
                                    ctx.getSource().sendSuccess(() -> Component.translatable(n > 0
                                            ? "command.fts_geology.quake_stopped" : "command.fts_geology.quake_stopped_none",
                                            String.valueOf(n)).withStyle(ChatFormatting.YELLOW), true);
                                    return n;
                                }))
                                // A box the quakes leave alone, as an addon lays one (FtsGeologyApi.protectFromQuakes); for a test.
                                .then(Commands.literal("shelter")
                                        .then(Commands.argument("from", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                .then(Commands.argument("to", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                        .executes(ctx -> {
                                                            net.minecraft.core.BlockPos a = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "from");
                                                            net.minecraft.core.BlockPos b = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "to");
                                                            net.minecraft.world.level.levelgen.structure.BoundingBox box =
                                                                    net.minecraft.world.level.levelgen.structure.BoundingBox.fromCorners(a, b);
                                                            com.jeladastudios.ftsgeology.api.FtsGeologyApi.protectFromQuakes(ctx.getSource().getLevel(), box);
                                                            int n = com.jeladastudios.ftsgeology.quake.QuakeShelters.count(ctx.getSource().getLevel());
                                                            ctx.getSource().sendSuccess(() -> Component.literal("Quake shelter " + box + ", " + n + " in this level"), false);
                                                            return 1;
                                                        }))))
                                // A quake right here that moves no ground: felt, recorded and shaken, as the faults' small
                                // ones are; a strong one tries what is built round it.
                                // An experiment's quake: everything given, nothing rolled (FixedQuake).
                                .then(ExperimentCommands.fixed())
                                .then(Commands.literal("tremor").then(Commands.argument("magnitude", DoubleArgumentType.doubleArg(1.0, 9.5))
                                        .executes(ctx -> tremor(ctx, -1))
                                        // Broken this many kilometres down, for tests that want the same shaking each time.
                                        .then(Commands.argument("depthKm", DoubleArgumentType.doubleArg(0.5, 700.0))
                                                .executes(ctx -> tremor(ctx, DoubleArgumentType.getDouble(ctx, "depthKm"))))))
                                .then(Commands.literal("aftershocks")
                                        .executes(TectonicCommands::aftershocks)
                                        .then(Commands.literal("clear").executes(ctx -> {
                                            int n = com.jeladastudios.ftsgeology.quake.Aftershocks.clear(ctx.getSource().getLevel());
                                            ctx.getSource().sendSuccess(() -> Component.translatable(
                                                    "command.fts_geology.aftershocks_cleared", n).withStyle(ChatFormatting.YELLOW), false);
                                            return n;
                                        })))
                                .then(Commands.argument("faultType", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(FAULTS, b))
                                        .executes(ctx -> quake(ctx,
                                                StringArgumentType.getString(ctx, "faultType"), 0))
                                        .then(Commands.argument("magnitude", DoubleArgumentType.doubleArg(1.0, 9.5))
                                                .executes(ctx -> quake(ctx,
                                                        StringArgumentType.getString(ctx, "faultType"),
                                                        DoubleArgumentType.getDouble(ctx, "magnitude"))))))
                        .then(Commands.literal("place")
                                // One of the big trees here: a species, and how old (any of the three where not told).
                                .then(Commands.literal("tree").then(Commands.argument("species", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(TreeCommands.SPECIES, b))
                                        .executes(ctx -> TreeCommands.place(ctx, null))
                                        .then(Commands.argument("age", StringArgumentType.word())
                                                .suggests((c, b) -> SharedSuggestionProvider.suggest(TreeCommands.AGES, b))
                                                .executes(ctx -> TreeCommands.place(ctx, StringArgumentType.getString(ctx, "age"))))))
                                .then(Commands.argument("feature", StringArgumentType.word())
                                        .suggests((c, b) -> SharedSuggestionProvider.suggest(FEATURES, b))
                                        .executes(ctx -> place(ctx,
                                                StringArgumentType.getString(ctx, "feature"), 0))
                                        // A volcano can be asked for at medium size. Large ones only
                                        // come with new terrain; /geology field finds them.
                                        .then(Commands.literal("medium").executes(ctx -> place(ctx,
                                                StringArgumentType.getString(ctx, "feature"), 0,
                                                VolcanoSize.MEDIUM)))
                                        // A large one where it is asked for, at the table's size.
                                        .then(Commands.literal("large")
                                                .executes(ctx -> place(ctx, StringArgumentType.getString(ctx, "feature"), 0,
                                                        VolcanoSize.LARGE)))
                                        // A hot spring can be built at one stage, to compare stages side by side.
                                        .then(Commands.argument("stage",
                                                        IntegerArgumentType.integer(1, HotSpringShape.MAX_STAGE))
                                                .executes(ctx -> place(ctx,
                                                        StringArgumentType.getString(ctx, "feature"),
                                                        IntegerArgumentType.getInteger(ctx, "stage"))))))
                        // The terrain and the biomes the generator makes, measured without loading a chunk.
                        .then(Commands.literal("terrain").requires(CommandAccess::op)
                                // The generator's ground along a line from here, without loading a chunk.
                                .then(Commands.literal("here").executes(TerrainCommands::terrainHere))
                                // The season's snow line over this column (Serene Seasons), and with a half-size the snow
                                // lying in the loaded chunks round it, for a test.
                                .then(Commands.literal("snow").executes(ctx -> {
                                            var at = ctx.getSource().getPosition();
                                            String s = com.jeladastudios.ftsgeology.worldgen.SeasonLine.describe(ctx.getSource().getLevel(),
                                                    (int) Math.floor(at.x), (int) Math.floor(at.z));
                                            ctx.getSource().sendSuccess(() -> Component.literal(s), false);
                                            return 1;
                                        })
                                        .then(Commands.argument("half", IntegerArgumentType.integer(0, 1024))
                                        .executes(ctx -> {
                                            var at = ctx.getSource().getPosition();
                                            var lv = ctx.getSource().getLevel();
                                            int x = (int) Math.floor(at.x), z = (int) Math.floor(at.z);
                                            String s = com.jeladastudios.ftsgeology.worldgen.SeasonLine.describe(lv, x, z) + "; "
                                                    + com.jeladastudios.ftsgeology.worldgen.SeasonLine.survey(lv, x, z, IntegerArgumentType.getInteger(ctx, "half"));
                                            ctx.getSource().sendSuccess(() -> Component.literal(s), false);
                                            return 1;
                                        })
                                        // ... and with seconds, that many seconds of the snow pass run round here at once,
                                        // "wet" as if it rained on every chunk: for a test without a player.
                                        .then(Commands.argument("seconds", IntegerArgumentType.integer(1, 600))
                                        .executes(ctx -> snowPass(ctx, false))
                                        .then(Commands.literal("wet").executes(ctx -> snowPass(ctx, true))))))
                                // The router's density down this column: a cliff in the offset, or a lump of noise.
                                .then(Commands.literal("column").executes(TerrainCommands::terrainColumn))
                                // Where the ground jumps at a plate's edge, for a test.
                                .then(Commands.literal("seams")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(64, 8000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(4, 64))
                                                        .executes(ctx -> TerrainCommands.terrainSeams(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half"),
                                                                IntegerArgumentType.getInteger(ctx, "step"))))))
                                // The traced river nearest here: where its channel runs and what its pool holds.
                                .then(Commands.literal("trace").executes(TerrainCommands::terrainTrace)
                                        .then(Commands.argument("half", IntegerArgumentType.integer(64, 8000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(2, 64))
                                                        .executes(ctx -> TerrainCommands.terrainTraceGrid(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half"),
                                                                IntegerArgumentType.getInteger(ctx, "step"))))))
                                // Whether the river water round here would take a naturally spawned fish.
                                .then(Commands.literal("fish")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(8, 256))
                                                .executes(ctx -> TerrainCommands.terrainFish(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "half")))))
                                // The ground round here measured as a mountain range, and a shaded relief of it.
                                .then(Commands.literal("relief")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(256, 12000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(2, 64))
                                                        .executes(ctx -> TerrainCommands.terrainRelief(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half"),
                                                                IntegerArgumentType.getInteger(ctx, "step"))))))
                                // The ground's heights over a square written to a file beside the server, for tools.
                                .then(Commands.literal("dump")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(64, 200000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(1, 256))
                                                        .then(Commands.literal("exact")
                                                                .executes(ctx -> TerrainCommands.terrainDump(ctx,
                                                                        IntegerArgumentType.getInteger(ctx, "half"),
                                                                        IntegerArgumentType.getInteger(ctx, "step"), true)))
                                                        .then(Commands.literal("offset")
                                                                .executes(ctx -> TerrainCommands.terrainDump(ctx,
                                                                        IntegerArgumentType.getInteger(ctx, "half"),
                                                                        IntegerArgumentType.getInteger(ctx, "step"), false)))
                                                        // One layer of the relief world's ground, unrounded.
                                                        .then(Commands.literal("layer")
                                                                .then(Commands.argument("name", StringArgumentType.word())
                                                                        .executes(ctx -> TerrainCommands.terrainLayerDump(ctx,
                                                                                IntegerArgumentType.getInteger(ctx, "half"),
                                                                                IntegerArgumentType.getInteger(ctx, "step"),
                                                                                StringArgumentType.getString(ctx, "name"))))))))
                                .then(Commands.literal("grid")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(8, 2000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(1, 64))
                                                        .executes(ctx -> TerrainCommands.terrainGrid(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half"),
                                                                IntegerArgumentType.getInteger(ctx, "step"))))))
                                // The large ore bodies over a square, from the model: how many of each kind, and where.
                                .then(Commands.literal("orebodies")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(64, 20000))
                                                .executes(ctx -> TerrainCommands.terrainOreBodies(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "half")))))
                                // What the hammer and the core drill say at a block, without a player: for tests.
                                .then(Commands.literal("strike")
                                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                .executes(ctx -> TerrainCommands.terrainStrike(ctx,
                                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                                .then(Commands.literal("density")
                                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                .executes(ctx -> TerrainCommands.terrainDensity(ctx,
                                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                                .then(Commands.literal("pan")
                                        .then(Commands.literal("reef")
                                                .executes(ctx -> TerrainCommands.terrainPan(ctx,
                                                        BlockPos.containing(ctx.getSource().getPosition()), 1, true)))
                                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                .then(Commands.argument("times", IntegerArgumentType.integer(1, 20))
                                                        .executes(ctx -> TerrainCommands.terrainPan(ctx,
                                                                net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "pos"),
                                                                IntegerArgumentType.getInteger(ctx, "times"), false)))))
                                .then(Commands.literal("notebook").executes(TerrainCommands::terrainNotebook)
                                        .then(Commands.literal("open").executes(TerrainCommands::terrainNotebookOpen)))
                                .then(Commands.literal("core")
                                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                .executes(ctx -> TerrainCommands.terrainCore(ctx,
                                                        net.minecraft.commands.arguments.coordinates.BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                                // The alluvial plains as bodies of ground, by the old rule and today's.
                                .then(Commands.literal("plains")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(64, 16000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(4, 256))
                                                        .executes(ctx -> TerrainCommands.terrainPlains(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half"),
                                                                IntegerArgumentType.getInteger(ctx, "step"))))))
                                // Where the rock settings meet: a fold belt's grades, its front, shared ground, plutons.
                                .then(Commands.literal("rocks")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(64, 32000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(4, 2048))
                                                        .executes(ctx -> RockCommands.rocks(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half"),
                                                                IntegerArgumentType.getInteger(ctx, "step"))))))
                                // Where coal may go: the land in each rock setting and how much of it is basin.
                                .then(Commands.literal("coal")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(64, 32000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(16, 2048))
                                                        .executes(ctx -> TerrainCommands.terrainCoal(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half"),
                                                                IntegerArgumentType.getInteger(ctx, "step"))))))
                                .then(Commands.literal("biomes")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(64, 16000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(16, 1024))
                                                        .executes(ctx -> TerrainCommands.terrainBiomes(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half"),
                                                                IntegerArgumentType.getInteger(ctx, "step"), false))
                                                        // At the ground's own height (the relief world's map), not the sky's.
                                                        .then(Commands.literal("ground")
                                                                .executes(ctx -> TerrainCommands.terrainBiomes(ctx,
                                                                        IntegerArgumentType.getInteger(ctx, "half"),
                                                                        IntegerArgumentType.getInteger(ctx, "step"), true))))))
                                // The old volcanoes' necks the generator stands within a square round here, to the log.
                                .then(Commands.literal("necks")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(256, 12000))
                                                .executes(ctx -> TerrainCommands.terrainNecks(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "half")))))
                                // The lone massifs off the belts round here (relief world).
                                .then(Commands.literal("massifs")
                                        .then(Commands.argument("half", IntegerArgumentType.integer(1000, 64000))
                                                .executes(ctx -> TerrainCommands.terrainMassifs(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "half")))))
                                .then(Commands.literal("rivers")
                                        // A fingerprint of the rivers round here: the same world, the same number.
                                        .then(Commands.literal("hash")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(64, 8000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversHash(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        // A picture of the network over a region, nothing generated.
                                        .then(Commands.literal("map")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(256, 16000))
                                                        .then(Commands.argument("step", IntegerArgumentType.integer(1, 64))
                                                                .executes(ctx -> TerrainCommands.terrainRiversMap(ctx,
                                                                        IntegerArgumentType.getInteger(ctx, "half"),
                                                                        IntegerArgumentType.getInteger(ctx, "step"))))))
                                        // The rivers as lines in a file, to measure their shapes against real rivers'.
                                        .then(Commands.literal("lines")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(256, 32000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversLines(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        // The bends the rivers round here have left (OXBOWS).
                                        .then(Commands.literal("oxbows")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(16, 8000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversOxbows(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        // Every length of water laid round here, with the water at each end, to a file.
                                        .then(Commands.literal("points")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(16, 4000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversPoints(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        // The water each river and lake round here is laid at, node by node.
                                        .then(Commands.literal("levels")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(32, 2000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversLevels(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        // The lakes round here with a biome of their own, and their kinds.
                                        .then(Commands.literal("lakes")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(32, 4000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversLakes(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        // The channels against the water the world holds: dry beds, and what the floor is.
                                        .then(Commands.literal("wet")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(16, 1000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversWet(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        // What the water the world holds could carry at critical flow, section by section.
                                        .then(Commands.literal("capacity")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(16, 1000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversCapacity(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        // What the rivers carry and where it comes in, as the API gives it: a check.
                                        .then(Commands.literal("flow")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(16, 4000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversFlow(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        // Where the rivers round here reach the sea, biggest first.
                                        .then(Commands.literal("mouths")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(64, 16000))
                                                        .executes(ctx -> {
                                                            net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(ctx.getSource().getPosition());
                                                            int half = IntegerArgumentType.getInteger(ctx, "half");
                                                            java.util.List<String> m = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.mouths(at.getX(), at.getZ(), half, 12);
                                                            String line = "river mouths within " + half + ": " + (m.isEmpty() ? "none" : String.join("; ", m));
                                                            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                                                            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(line);
                                                            return m.size();
                                                        })))
                                        // The same mouths as built: bed, water and banks along each, a test command.
                                        .then(Commands.literal("mouthprofile")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(64, 16000))
                                                        .then(Commands.argument("max", IntegerArgumentType.integer(1, 64))
                                                                .executes(ctx -> TerrainCommands.terrainRiversMouthProfile(ctx,
                                                                        IntegerArgumentType.getInteger(ctx, "half"),
                                                                        IntegerArgumentType.getInteger(ctx, "max"))))))
                                        // Where the rivers start and what each runs into at its end, as drawn.
                                        .then(Commands.literal("ends")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(64, 16000))
                                                        .executes(ctx -> {
                                                            net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(ctx.getSource().getPosition());
                                                            String line = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.endSurvey(
                                                                    at.getX(), at.getZ(), IntegerArgumentType.getInteger(ctx, "half"), 8);
                                                            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                                                            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(line);
                                                            return 1;
                                                        })))
                                        // The angles the rivers meet at, as drawn.
                                        .then(Commands.literal("joins")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(64, 16000))
                                                        .executes(ctx -> {
                                                            net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(ctx.getSource().getPosition());
                                                            String line = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.joinSurvey(
                                                                    at.getX(), at.getZ(), IntegerArgumentType.getInteger(ctx, "half"), 10);
                                                            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                                                            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(line);
                                                            return 1;
                                                        })))
                                        // Rivers out of lakes that keep beside their lake but under it, as drawn.
                                        .then(Commands.literal("outlets")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(64, 16000))
                                                        .executes(ctx -> {
                                                            net.minecraft.core.BlockPos at = net.minecraft.core.BlockPos.containing(ctx.getSource().getPosition());
                                                            String line = com.jeladastudios.ftsgeology.hydrology.RiverNetwork.outletSurvey(
                                                                    at.getX(), at.getZ(), IntegerArgumentType.getInteger(ctx, "half"), 16.0, 2, 12);
                                                            ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                                                            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info(line);
                                                            return 1;
                                                        })))
                                        // Crossings, dead ends, water going uphill or standing over its bank.
                                        .then(Commands.literal("audit")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(64, 8000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversAudit(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        .then(Commands.literal("coneprobe")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(256, 16000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversConeProbe(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        .then(Commands.literal("cones")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(256, 16000))
                                                        .executes(ctx -> TerrainCommands.terrainRiversCones(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half"), false))
                                                        // The same with a picture of each cone's country written beside the world.
                                                        .then(Commands.literal("map")
                                                                .executes(ctx -> TerrainCommands.terrainRiversCones(ctx,
                                                                        IntegerArgumentType.getInteger(ctx, "half"), true)))))
                                        // The ground and the large cones' flanks and skirts on it, column by column, to a file.
                                        .then(Commands.literal("skirts")
                                                .then(Commands.argument("half", IntegerArgumentType.integer(16, 512))
                                                        .executes(ctx -> TerrainCommands.terrainSkirts(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                        .then(Commands.argument("half", IntegerArgumentType.integer(64, 4000))
                                                .then(Commands.argument("step", IntegerArgumentType.integer(4, 64))
                                                        .then(Commands.argument("minPath", IntegerArgumentType.integer(0, 10000))
                                                                .executes(ctx -> TerrainCommands.terrainRivers(ctx,
                                                                        IntegerArgumentType.getInteger(ctx, "half"),
                                                                        IntegerArgumentType.getInteger(ctx, "step"),
                                                                        IntegerArgumentType.getInteger(ctx, "minPath")))))))
                                .then(Commands.literal("ocean")
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(64, 20000))
                                                .executes(ctx -> TerrainCommands.terrainOcean(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "radius")))))
                                .then(Commands.argument("dx", IntegerArgumentType.integer(-1, 1))
                                        .then(Commands.argument("dz", IntegerArgumentType.integer(-1, 1))
                                                .then(Commands.argument("length", IntegerArgumentType.integer(16, 20000))
                                                        .executes(ctx -> TerrainCommands.terrain(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "dx"),
                                                                IntegerArgumentType.getInteger(ctx, "dz"),
                                                                IntegerArgumentType.getInteger(ctx, "length")))))))
                        // The small holes a removed mod's blocks left in the ground, closed with the rock round them.
                        .then(Commands.literal("fillvoids")
                                .executes(ctx -> fillVoids(ctx, 32))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(4, 96))
                                        .executes(ctx -> fillVoids(ctx, IntegerArgumentType.getInteger(ctx, "radius")))))
                        // The burning magma Immersive Weathering's lightning left on bare rock, turned back to rock.
                        .then(Commands.literal("fixlightning")
                                .executes(ctx -> fixLightning(ctx, 64))
                                .then(Commands.argument("radius", IntegerArgumentType.integer(8, 256))
                                        .executes(ctx -> fixLightning(ctx, IntegerArgumentType.getInteger(ctx, "radius")))))
                        // The network of stations (see instrument.StationNetwork): a station's screen opened for the
                        // operator, at it or seen from a terminal afar, and a station renamed.
                        .then(Commands.literal("station")
                                .then(Commands.literal("open").then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                        .executes(ctx -> openStation(ctx, null, 0))
                                        .then(Commands.argument("tab", IntegerArgumentType.integer(0, 5))
                                                .executes(ctx -> openStation(ctx, null, IntegerArgumentType.getInteger(ctx, "tab"))))))
                                .then(Commands.literal("view").then(Commands.argument("via", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                        .then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                                .executes(ctx -> openStation(ctx, net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "via"), 0))
                                                .then(Commands.argument("tab", IntegerArgumentType.integer(0, 5))
                                                        .executes(ctx -> openStation(ctx, net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "via"),
                                                                IntegerArgumentType.getInteger(ctx, "tab")))))))
                                // A terminal read as text, for a console: the instruments it finds and what they read now.
                                .then(Commands.literal("read").then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                        .executes(ctx -> readTerminal(ctx))))
                                .then(Commands.literal("rename").then(Commands.argument("pos", net.minecraft.commands.arguments.coordinates.BlockPosArgument.blockPos())
                                        .then(Commands.argument("name", StringArgumentType.greedyString()).executes(ctx -> {
                                            BlockPos p = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "pos");
                                            boolean ok = ctx.getSource().getPlayer() != null
                                                    ? com.jeladastudios.ftsgeology.instrument.StationNetwork.rename(ctx.getSource().getLevel(), ctx.getSource().getPlayerOrException(), p, StringArgumentType.getString(ctx, "name"))
                                                    : com.jeladastudios.ftsgeology.instrument.StationNetwork.renameAny(ctx.getSource().getLevel(), p, StringArgumentType.getString(ctx, "name"));
                                            ctx.getSource().sendSuccess(() -> Component.literal(ok ? "renamed" : "no station there").withStyle(ChatFormatting.YELLOW), false);
                                            return ok ? 1 : 0;
                                        })))))
                        // The storms round here, and the region's weather (see weather.Storms).
                        // A fissure eruption: started at the nearest rift axis or hot spot (or right here), moved on a stage, read, stopped.
                        .then(Commands.literal("fissure")
                                .then(Commands.literal("start").executes(ctx -> fissure(ctx, false, -1))
                                        .then(Commands.argument("unrest", com.mojang.brigadier.arguments.IntegerArgumentType.integer(200, 480000))
                                                .executes(ctx -> fissure(ctx, false, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "unrest")))))
                                .then(Commands.literal("here").executes(ctx -> fissure(ctx, true, -1))
                                        .then(Commands.argument("unrest", com.mojang.brigadier.arguments.IntegerArgumentType.integer(200, 480000))
                                                .executes(ctx -> fissure(ctx, true, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "unrest")))))
                                .then(Commands.literal("strike").executes(ctx -> {
                                    String m = com.jeladastudios.ftsgeology.volcano.FissureEruptions.strikeReport(ctx.getSource().getLevel(),
                                            BlockPos.containing(ctx.getSource().getPosition()));
                                    ctx.getSource().sendSuccess(() -> Component.literal(m), false);
                                    return 1;
                                }))
                                .then(Commands.literal("next").executes(ctx -> {
                                    String m = com.jeladastudios.ftsgeology.volcano.FissureEruptions.next(ctx.getSource().getLevel());
                                    ctx.getSource().sendSuccess(() -> Component.literal(m), false);
                                    return 1;
                                }))
                                .then(Commands.literal("tp").executes(ctx -> fissureWatch(ctx, 50, 30))
                                        .then(Commands.argument("across", com.mojang.brigadier.arguments.IntegerArgumentType.integer(-400, 400))
                                                .then(Commands.argument("up", com.mojang.brigadier.arguments.IntegerArgumentType.integer(-20, 200))
                                                        .executes(ctx -> fissureWatch(ctx, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "across"),
                                                                com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "up"))))))
                                .then(Commands.literal("info").executes(ctx -> {
                                    String m = com.jeladastudios.ftsgeology.volcano.FissureEruptions.info(ctx.getSource().getLevel());
                                    ctx.getSource().sendSuccess(() -> Component.literal(m), false);
                                    return 1;
                                }))
                                .then(Commands.literal("stop").executes(ctx -> {
                                    String m = com.jeladastudios.ftsgeology.volcano.FissureEruptions.stop(ctx.getSource().getLevel());
                                    ctx.getSource().sendSuccess(() -> Component.literal(m), false);
                                    return 1;
                                })))
                        // The oil field under here set to have this share of its oil taken (for trying what a spent field does).
                        .then(Commands.literal("oil").then(Commands.literal("spend").then(Commands.argument("share", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.0, 1.0))
                                .executes(ctx -> {
                                    var lv = ctx.getSource().getLevel();
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    double share = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "share");
                                    for (int y = at.getY(); y > lv.getMinBuildHeight(); y--) {
                                        var f = com.jeladastudios.ftsgeology.worldgen.PetroleumFields.at(lv, new BlockPos(at.getX(), y, at.getZ()));
                                        if (f == null) continue;
                                        com.jeladastudios.ftsgeology.worldgen.OilReserves.of(lv).spend(f.field(), share);
                                        ctx.getSource().sendSuccess(() -> Component.literal("the oil field under here: " + share + " of its oil taken"), false);
                                        return 1;
                                    }
                                    ctx.getSource().sendFailure(Component.literal("No oil field under here."));
                                    return 0;
                                }))))
                        .then(Commands.literal("storms")
                                // The air round here given this much water, a share of what its mean warmth holds (for trying the fog).
                                .then(Commands.literal("air").then(Commands.argument("humidity", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.0, 1.2))
                                        .executes(ctx -> {
                                            var at = BlockPos.containing(ctx.getSource().getPosition());
                                            double rh = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "humidity");
                                            int n = com.jeladastudios.ftsgeology.weather.Moisture.set(ctx.getSource().getLevel(), at, rh, 2);
                                            ctx.getSource().sendSuccess(() -> Component.literal("the air of " + n + " squares round here at " + rh + " of its mean saturation"), false);
                                            return n;
                                        })))
                                // The rain the land here has in a year, its regime, and this part of the year's share.
                                .then(Commands.literal("climate").executes(ctx -> {
                                    var at = ctx.getSource().getPosition();
                                    var lv = ctx.getSource().getLevel();
                                    double phase = com.jeladastudios.ftsgeology.compat.SereneSeasons.phase(lv);
                                    String line = com.jeladastudios.ftsgeology.weather.RainClimate.describe(lv, (int) at.x, (int) at.z)
                                            + String.format(Locale.ROOT, "; storms rain here x%.2f of the region's (share %.2f, the region's %.2f); storms over here %.2f, raining %.2f",
                                                    com.jeladastudios.ftsgeology.weather.RainClimate.local(lv, (int) at.x, (int) at.z),
                                                    com.jeladastudios.ftsgeology.weather.RainClimate.share(lv, (int) at.x, (int) at.z),
                                                    com.jeladastudios.ftsgeology.weather.RainClimate.regionalShare(lv, (int) at.x, (int) at.z),
                                                    com.jeladastudios.ftsgeology.weather.Storms.sky().rain(at.x, at.z),
                                                    com.jeladastudios.ftsgeology.weather.Storms.intensityAt(lv, (int) at.x, (int) at.z))
                                            + (Double.isNaN(phase) ? "" : ", rivers +" + com.jeladastudios.ftsgeology.hydrology.SeasonalRivers.stage(lv, (int) at.x, (int) at.z, phase)
                                            + "; " + com.jeladastudios.ftsgeology.worldgen.SeasonLine.describe(lv, (int) at.x, (int) at.z));
                                    ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                                    return 1;
                                }))
                                // A storm of a given strength over here, for trying the weather out.
                                .then(Commands.literal("spawn").then(Commands.argument("peak", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.0, 1.0))
                                        .executes(ctx -> spawnStorm(ctx, 800))
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(50, 4000))
                                                .executes(ctx -> spawnStorm(ctx, IntegerArgumentType.getInteger(ctx, "radius"))))))
                                // The wind over here held for a game day: blocks a second, towards a bearing (0 east, 90 south).
                                .then(Commands.literal("wind").then(Commands.argument("speed", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.0, 15.0))
                                        .then(Commands.argument("toward", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(-360.0, 360.0))
                                                .executes(ctx -> {
                                                    double speed = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "speed");
                                                    double toward = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "toward");
                                                    var at = ctx.getSource().getPosition();
                                                    com.jeladastudios.ftsgeology.weather.Atmosphere.pinWind(ctx.getSource().getLevel(), at.x, at.z, 2000, speed, toward);
                                                    ctx.getSource().sendSuccess(() -> Component.literal(speed > 0
                                                            ? "wind held at " + speed + " blocks/s toward " + toward + " degrees" : "wind freed")
                                                            .withStyle(ChatFormatting.AQUA), false);
                                                    return 1;
                                                }))))
                                .executes(ctx -> {
                            ServerLevel level = ctx.getSource().getLevel();
                            BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                            for (String line : com.jeladastudios.ftsgeology.weather.Storms.describe(level, at.getX(), at.getZ())) {
                                GeysersMod.LOGGER.info("{}", line);
                                ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.AQUA), false);
                            }
                            return 1;
                        }))
                        .then(Commands.literal("debug").requires(CommandAccess::op)
                                .then(Commands.literal("cost").executes(TectonicCommands::cost))
                                // The buried ash beds this column holds, and the volcanoes they came from (ASH_BEDS).
                                .then(Commands.literal("ashbeds").executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    for (String line : com.jeladastudios.ftsgeology.worldgen.relief.AshBeds.describe(
                                            ctx.getSource().getLevel(), at.getX(), at.getZ())) {
                                        GeysersMod.LOGGER.info("{}", line);
                                        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
                                    }
                                    return 1;
                                }))
                                // The big trees in a square of the world, by species and biome, without loading it (round 410).
                                .then(Commands.literal("trees").then(Commands.argument("half", IntegerArgumentType.integer(64, 32768))
                                        .executes(TreeCommands::census)))
                                // The big trees standing in the loaded chunks round here: whole, floating, rotting (round 410).
                                .then(Commands.literal("treecheck").then(Commands.argument("half", IntegerArgumentType.integer(0, 16))
                                        .executes(TreeCommands::check)))
                                // The relief slopes' steps and half steps in the loaded chunks round here (round 367).
                                .then(Commands.literal("slabs").then(Commands.argument("half", IntegerArgumentType.integer(0, 32)).executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    for (String line : com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs.census(
                                            ctx.getSource().getLevel(), at.getX(), at.getZ(), IntegerArgumentType.getInteger(ctx, "half"))) {
                                        GeysersMod.LOGGER.info("{}", line);
                                        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GRAY), false);
                                    }
                                    return 1;
                                })))
                                // The basins' giant pools' places round here (round 218).
                                .then(Commands.literal("giants").then(Commands.argument("half", IntegerArgumentType.integer(512, 32768)).executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    String line = com.jeladastudios.ftsgeology.worldgen.GiantPools.census(ctx.getSource().getLevel(), at.getX(), at.getZ(),
                                            IntegerArgumentType.getInteger(ctx, "half"));
                                    GeysersMod.LOGGER.info("{}", line);
                                    ctx.getSource().sendSuccess(() -> Component.literal(line), false);
                                    return 1;
                                })))
                                // Old explosion craters round here: the cells rolled, the craters, the basins (round 218).
                                .then(Commands.literal("craters").then(Commands.argument("half", IntegerArgumentType.integer(64, 16384)).executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    String line = com.jeladastudios.ftsgeology.worldgen.ExplosionCraters.census(ctx.getSource().getLevel(), at.getX(), at.getZ(),
                                            IntegerArgumentType.getInteger(ctx, "half"));
                                    GeysersMod.LOGGER.info("{}", line);
                                    ctx.getSource().sendSuccess(() -> Component.literal(line.length() > 1500 ? line.substring(0, 1500) + "..." : line), false);
                                    return 1;
                                })))
                                // The climate off the exact ground and off the coarse one, compared over a box (round 174).
                                .then(Commands.literal("climatecmp").then(Commands.argument("half", IntegerArgumentType.integer(256, 40000))
                                        .then(Commands.argument("step", IntegerArgumentType.integer(256, 8192)).executes(ctx -> {
                                            BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                            String line = com.jeladastudios.ftsgeology.weather.RainClimate.compare(ctx.getSource().getLevel(), at.getX(), at.getZ(),
                                                    IntegerArgumentType.getInteger(ctx, "half"), IntegerArgumentType.getInteger(ctx, "step"));
                                            GeysersMod.LOGGER.info("{}", line);
                                            ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
                                            return 1;
                                        }))))
                                // The ground beside a relief rift's cracks over the loaded chunks of a box (round 173).
                                .then(Commands.literal("riftsurvey").then(Commands.argument("half", IntegerArgumentType.integer(16, 4000)).executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    String line = com.jeladastudios.ftsgeology.worldgen.relief.RiftSurvey.survey(ctx.getSource().getLevel(), at.getX(), at.getZ(),
                                            IntegerArgumentType.getInteger(ctx, "half"));
                                    GeysersMod.LOGGER.info("{}", line);
                                    ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
                                    return 1;
                                })))
                                // The geothermal fit and the rocks over a box by how far into the relief world's arc
                                // each point lies, and on passive coasts (round 179).
                                .then(Commands.literal("geosurvey").then(Commands.argument("half", IntegerArgumentType.integer(64, 40000))
                                        .then(Commands.argument("step", IntegerArgumentType.integer(8, 4096)).executes(ctx -> {
                                            BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                            String line = com.jeladastudios.ftsgeology.tectonics.GeothermalSuitability.survey(ctx.getSource().getLevel(),
                                                    at.getX(), at.getZ(), IntegerArgumentType.getInteger(ctx, "half"), IntegerArgumentType.getInteger(ctx, "step"));
                                            GeysersMod.LOGGER.info("{}", line);
                                            ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
                                            return 1;
                                        }))))
                                // What makes a column's geothermal basin depth (round 173).
                                .then(Commands.literal("basinat").executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    String line = com.jeladastudios.ftsgeology.worldgen.GeothermalBasin.explain(ctx.getSource().getLevel(), at.getX(), at.getZ());
                                    GeysersMod.LOGGER.info("{}", line);
                                    ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
                                    return 1;
                                }))
                                // How white a mountain's cliffs and gentle ground are, and its summit (round 184): round
                                // a named mountain's summit, or here.
                                .then(Commands.literal("cliffsnow").then(Commands.argument("where", StringArgumentType.word())
                                        .then(Commands.argument("half", IntegerArgumentType.integer(16, 1024))
                                                .then(Commands.argument("over", IntegerArgumentType.integer(-64, 2000)).executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    int x = at.getX(), z = at.getZ();
                                    String where = StringArgumentType.getString(ctx, "where");
                                    if (!where.equals("here")) {
                                        var peak = com.jeladastudios.ftsgeology.tectonics.LandmarkFaults.nearest(ctx.getSource().getLevel(), where);
                                        if (peak == null) {
                                            ctx.getSource().sendFailure(Component.literal("no " + where + " in this world"));
                                            return 0;
                                        }
                                        x = peak.summitX();
                                        z = peak.summitZ();
                                    }
                                    String line = where + ": " + com.jeladastudios.ftsgeology.worldgen.SteepSnow.survey(ctx.getSource().getLevel(), x, z,
                                            IntegerArgumentType.getInteger(ctx, "half"), IntegerArgumentType.getInteger(ctx, "over"));
                                    GeysersMod.LOGGER.info("{}", line);
                                    ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
                                    return 1;
                                })))))
                                // The structures starting round here, and how many stand in the water (round 183).
                                .then(Commands.literal("riverstructures").then(Commands.argument("half", IntegerArgumentType.integer(1, 256)).executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    String line = com.jeladastudios.ftsgeology.worldgen.terrain.GeologyChunkGenerator.scanStructures(
                                            ctx.getSource().getLevel(), at.getX() >> 4, at.getZ() >> 4, IntegerArgumentType.getInteger(ctx, "half"));
                                    GeysersMod.LOGGER.info("{}", line);
                                    ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
                                    return 1;
                                })))
                                // The thermal biome lookups over a box asked as the server's systems ask them (round 180).
                                .then(Commands.literal("bluntthermal").then(Commands.argument("half", IntegerArgumentType.integer(16, 20000)).executes(ctx -> {
                                    BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                    BluntProbe.queue(ctx.getSource().getLevel(), at.getX(), at.getZ(), IntegerArgumentType.getInteger(ctx, "half"));
                                    ctx.getSource().sendSuccess(() -> Component.literal("queued; the answer goes to the log").withStyle(ChatFormatting.GOLD), false);
                                    return 1;
                                })))
                                // The far view's columns, as the terrain map draws them for Distant Horizons, against the
                                // chunks already loaded round here (round 333). Never loads or generates a chunk.
                                .then(Commands.literal("lodcmp").then(Commands.argument("half", IntegerArgumentType.integer(8, 4096))
                                        .then(Commands.argument("step", IntegerArgumentType.integer(1, 256)).executes(ctx ->
                                                com.jeladastudios.ftsgeology.worldgen.map.LodCompare.run(ctx.getSource(),
                                                        IntegerArgumentType.getInteger(ctx, "half"), IntegerArgumentType.getInteger(ctx, "step"))))))
                                // Where the terrain map round here draws frozen water and trees in the snow, for lodcmp's sites.
                                .then(Commands.literal("lodfind").then(Commands.argument("half", IntegerArgumentType.integer(256, 8192))
                                        .executes(ctx -> com.jeladastudios.ftsgeology.worldgen.map.LodCompare.find(ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "half")))))
                                // The server thread's light tiles against the full ones, over a box (round 174).
                                .then(Commands.literal("lightcmp").then(Commands.argument("half", IntegerArgumentType.integer(64, 40000))
                                        .then(Commands.argument("step", IntegerArgumentType.integer(4, 8192)).executes(ctx -> {
                                            BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
                                            if (!com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()) {
                                                ctx.getSource().sendFailure(Component.literal("not the relief world"));
                                                return 0;
                                            }
                                            String line = com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.compare(ctx.getSource().getLevel(), at.getX(), at.getZ(),
                                                    IntegerArgumentType.getInteger(ctx, "half"), IntegerArgumentType.getInteger(ctx, "step"));
                                            GeysersMod.LOGGER.info("{}", line);
                                            ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
                                            return 1;
                                        }))))));
    }

    /** /geology station open|view: a station's screen for the operator, at it or seen through the terminal at {@code via}. */
    static int openStation(CommandContext<CommandSourceStack> ctx, BlockPos via, int tab) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerLevel level = ctx.getSource().getLevel();
        net.minecraft.server.level.ServerPlayer player = ctx.getSource().getPlayerOrException();
        BlockPos pos = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "pos");
        net.minecraft.nbt.CompoundTag data = com.jeladastudios.ftsgeology.instrument.StationNetwork.view(level, pos);
        if (data == null) {
            ctx.getSource().sendFailure(Component.literal("no station there"));
            return 0;
        }
        if (via == null && level.getBlockEntity(pos) instanceof com.jeladastudios.ftsgeology.blockentity.WeatherTerminalBlockEntity) via = pos;
        data = com.jeladastudios.ftsgeology.instrument.StationNetwork.decorate(level, player, via, pos, data);
        data.putInt("Tab", tab);
        com.jeladastudios.ftsgeology.network.ModNetwork.CHANNEL.send(net.minecraftforge.network.PacketDistributor.PLAYER.with(() -> player),
                new com.jeladastudios.ftsgeology.network.TerminalPacket(pos, data, true));
        return 1;
    }

    /** /geology station read &lt;pos&gt;: a terminal's instruments (kind and place) and their readings now, as a line. */
    static int readTerminal(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos pos = net.minecraft.commands.arguments.coordinates.BlockPosArgument.getBlockPos(ctx, "pos");
        if (!(level.getBlockEntity(pos) instanceof com.jeladastudios.ftsgeology.blockentity.WeatherTerminalBlockEntity be)) {
            ctx.getSource().sendFailure(Component.literal("no terminal there"));
            return 0;
        }
        StringBuilder sb = new StringBuilder("terminal " + pos.toShortString() + ":");
        for (var e : be.instruments(level).entrySet()) {
            sb.append(' ').append(e.getKey().key()).append('@').append(e.getValue().toShortString().replace(" ", ""))
                    .append('(').append(net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(level.getBlockState(e.getValue()).getBlock()).getPath()).append(')');
        }
        net.minecraft.nbt.CompoundTag shown = be.data(level);
        sb.append(" now=").append(shown.getCompound("Now"));
        // The volcano page's readings and alert, where an observatory instrument is within reach.
        if (!shown.getCompound("Volcano").isEmpty()) sb.append(" volcano=").append(shown.getCompound("Volcano"));
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()).withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    /** /geology storms spawn &lt;peak&gt; [radius]: a storm of that strength standing over here for a game day, or none at 0. */
    static int spawnStorm(CommandContext<CommandSourceStack> ctx, int radius) {
        double peak = com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(ctx, "peak");
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        int n = com.jeladastudios.ftsgeology.weather.Storms.spawnHere(ctx.getSource().getLevel(), at.getX(), at.getZ(), peak, radius);
        ctx.getSource().sendSuccess(() -> Component.literal(peak > 0 ? "storm over " + at.toShortString() + ", peak " + peak + ", radius " + radius
                : "storms over " + at.toShortString() + " cleared: " + n).withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    /** /geology water weather dry|wet &lt;days&gt; [chunkRadius]: what a drought or a wet spell does to the ground round here. */
    /** A quake too small to break the ground, here, at a depth in kilometres or (below 0) its own. */
    /** Like the volcano search, resolve cold map cells on the existing worker pool. */
    private static int magma(CommandSourceStack source, int x, int z) {
        ServerLevel level = source.getLevel();
        CompletableFuture.supplyAsync(() -> MagmaField.under(level, x, z), Util.backgroundExecutor())
                .whenCompleteAsync((reading, failure) -> {
                    if (failure != null) {
                        GeysersMod.LOGGER.warn("Magma reading failed at {}, {}", x, z, failure);
                        source.sendFailure(Component.translatable("command.fts_geology.magma.failed", x, z));
                        return;
                    }
                    if (reading.isEmpty()) {
                        source.sendSuccess(() -> Component.translatable("command.fts_geology.magma.none", x, z), false);
                        return;
                    }
                    MagmaBody body = reading.get();
                    Component kind = Component.translatable("command.fts_geology.magma.kind."
                            + body.kind().name().toLowerCase(Locale.ROOT));
                    double distance = Math.hypot((double) body.centreX() - x, (double) body.centreZ() - z);
                    source.sendSuccess(() -> Component.translatable("command.fts_geology.magma.body", kind,
                            body.centreX(), body.centreZ(), DepthScale.format(body.topM()), DepthScale.format(body.bottomM()),
                            dec(body.meltFraction() * 100, 1), dec(body.temperatureC(), 0), dec(body.volumeKm3(), 2),
                            dec(body.overpressureMPa(), 2), dec(distance, 0),
                            DepthScale.format(distance * DepthScale.metresPerBlockHorizontal())), false);
                    // VolcanoUnrest and FissureEruptions start their swarm depth rolls at 1-6 km.
                    // Compare the old offset before it is rounded and clamped to the world's bottom.
                    double oldScale = DepthScale.metresPerBlock();
                    double readingScale = MagmaField.depthMetres(1, 0);
                    source.sendSuccess(() -> Component.translatable("command.fts_geology.magma.swarm",
                            dec(oldScale, 1), dec(1_000 / oldScale, 1), dec(6_000 / oldScale, 1),
                            dec(readingScale, 1), dec(1_000 / readingScale, 1), dec(6_000 / readingScale, 1))
                            .withStyle(ChatFormatting.GRAY), false);
                }, level.getServer());
        return 1;
    }

    private static int tremor(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, double depthKm) {
        ServerLevel level = ctx.getSource().getLevel();
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        if (!Earthquake.hasPlates(level)) {
            ctx.getSource().sendFailure(Component.translatable("command.fts_geology.no_plates_in_this_dimension"));
            return 0;
        }
        PlateSample s = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.sample(level, at.getX(), at.getZ());
        FaultType type = s.faultType() == FaultType.INTERIOR ? FaultType.TRANSFORM : s.faultType();
        double m = DoubleArgumentType.getDouble(ctx, "magnitude");
        double sx = s.onFault() ? s.faultStrikeX() : 1.0, sz = s.onFault() ? s.faultStrikeZ() : 0.0;
        if (depthKm > 0) Earthquake.tremor(level, at, type, m, sx, sz, false, depthKm * 1000.0);
        else Earthquake.tremor(level, at, type, m, sx, sz, false);
        ctx.getSource().sendSuccess(() -> Component.literal("tremor M" + m + " at " + at.toShortString())
                .withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    /** Puts the player where they can watch the fissure eruption under way. */
    private static int fissureWatch(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, int across, int up)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String m = com.jeladastudios.ftsgeology.volcano.FissureEruptions.watch(ctx.getSource().getLevel(), ctx.getSource().getPlayerOrException(), across, up);
        ctx.getSource().sendSuccess(() -> Component.literal(m), false);
        return 1;
    }

    /** Starts a fissure eruption near the source (or right where it is), its unrest this many ticks or the configured. */
    private static int fissure(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, boolean here, int unrest) {
        var lv = ctx.getSource().getLevel();
        long ticks = unrest > 0 ? unrest : GeyserConfig.FISSURE_UNREST_TICKS.get();
        String m = com.jeladastudios.ftsgeology.volcano.FissureEruptions.start(lv, BlockPos.containing(ctx.getSource().getPosition()), here, ticks);
        ctx.getSource().sendSuccess(() -> Component.literal(m), false);
        return 1;
    }

    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> waterWeather(String name, boolean wet) {
        return Commands.literal(name).then(Commands.argument("days", IntegerArgumentType.integer(1, 60))
                .executes(ctx -> waterWeather(ctx, wet, 2))
                .then(Commands.argument("chunkRadius", IntegerArgumentType.integer(0, 8))
                        .executes(ctx -> waterWeather(ctx, wet, IntegerArgumentType.getInteger(ctx, "chunkRadius")))));
    }

    static int waterWeather(CommandContext<CommandSourceStack> ctx, boolean wet, int radius) {
        BlockPos at = BlockPos.containing(ctx.getSource().getPosition());
        int days = IntegerArgumentType.getInteger(ctx, "days");
        int n = com.jeladastudios.ftsgeology.hydrology.SoilWater.fastForward(ctx.getSource().getLevel(), at.getX(), at.getZ(),
                radius, days, wet);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.water.weather." + (wet ? "wet" : "dry"),
                days, n).withStyle(ChatFormatting.YELLOW), false);
        return n;
    }

    /** /geology fillvoids [radius]: closes the small holes a removed mod's blocks left in the ground round here. */
    static int fillVoids(CommandContext<CommandSourceStack> ctx, int radius) {
        com.jeladastudios.ftsgeology.compat.RemovedModBlocks.Filled f = com.jeladastudios.ftsgeology.compat.RemovedModBlocks
                .fillVoids(ctx.getSource().getLevel(), BlockPos.containing(ctx.getSource().getPosition()), radius);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.fillvoids", f.pockets(), f.niches(),
                f.blocks(), radius).withStyle(ChatFormatting.YELLOW), false);
        return f.blocks();
    }

    /** /geology fixlightning [radius]: the magma lightning left on bare rock round here, turned back to rock. */
    static int fixLightning(CommandContext<CommandSourceStack> ctx, int radius) {
        com.jeladastudios.ftsgeology.compat.LightningMagma.Cleaned c = com.jeladastudios.ftsgeology.compat.LightningMagma
                .clean(ctx.getSource().getLevel(), BlockPos.containing(ctx.getSource().getPosition()), radius);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.fixlightning", c.blocks(), c.fires(),
                radius, c.kept()).withStyle(ChatFormatting.YELLOW), false);
        return c.blocks();
    }

    /** /geology debug cost: what world generation has cost the mod since the last time it was asked; then starts again. */
    static int cost(CommandContext<CommandSourceStack> ctx) {
        String line = com.jeladastudios.ftsgeology.worldgen.GenCost.summary();
        com.jeladastudios.ftsgeology.worldgen.GenCost.reset();
        GeysersMod.LOGGER.info("{}", line);
        ctx.getSource().sendSuccess(() -> Component.literal(line).withStyle(ChatFormatting.GOLD), false);
        // What the runtime systems asked the ground for (round 174): where the relief world's tick went.
        String run = String.format(java.util.Locale.ROOT, "%s; %s; %s; %s",
                com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                        ? com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.runtimeSummary() : "not the relief world",
                com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.relief.StepClear.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.SnowBelt.summary()
                + "; " + com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps.summary() + "; " + com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.HotspotSigns.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.GeothermalBasin.riftSummary() + "; " + com.jeladastudios.ftsgeology.worldgen.HotSpringSites.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.SpringForm.summary() + "; " + com.jeladastudios.ftsgeology.eruption.GeyserCone.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.BlockGeysers.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.TravertineTerraces.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.DeadTrees.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.GeothermalBasin.acidSummary() + "; " + com.jeladastudios.ftsgeology.worldgen.ExplosionCraters.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.GiantPools.summary() + "; " + com.jeladastudios.ftsgeology.worldgen.relief.AshBeds.summary() + "; geyser heartbeats " + com.jeladastudios.ftsgeology.network.ModNetwork.GEYSER_BEATS.sum(),
                com.jeladastudios.ftsgeology.weather.RainClimate.summary(), com.jeladastudios.ftsgeology.weather.Moisture.summary());
        GeysersMod.LOGGER.info("{}", run);
        ctx.getSource().sendSuccess(() -> Component.literal(run).withStyle(ChatFormatting.GOLD), false);
        // The lakes given a biome of their own so far (LAKE_BIOMES), and each of them in the log alone.
        String lakes = com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.lakeSummary();
        GeysersMod.LOGGER.info("{}", lakes);
        for (String l : com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.lakeList()) GeysersMod.LOGGER.info("lake {}", l);
        ctx.getSource().sendSuccess(() -> Component.literal(lakes).withStyle(ChatFormatting.GOLD), false);
        // And the relief world's own chunks since the last asking: the fill, the surface, the carvers.
        if (com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()) {
            String fill = com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator.summaryAndReset();
            GeysersMod.LOGGER.info("{}", fill);
            ctx.getSource().sendSuccess(() -> Component.literal(fill).withStyle(ChatFormatting.GOLD), false);
        }
        return 1;
    }

    /** The shocks still to come here: how many, and the next few with their size, distance and time. */
    static int aftershocks(com.mojang.brigadier.context.CommandContext<net.minecraft.commands.CommandSourceStack> ctx) {
        net.minecraft.server.level.ServerLevel level = ctx.getSource().getLevel();
        java.util.List<com.jeladastudios.ftsgeology.quake.Aftershocks.Shock> due =
                com.jeladastudios.ftsgeology.quake.Aftershocks.pending(level);
        ctx.getSource().sendSuccess(() -> Component.translatable("command.fts_geology.aftershocks_due", due.size())
                .withStyle(ChatFormatting.GOLD), false);
        net.minecraft.world.phys.Vec3 at = ctx.getSource().getPosition();
        long now = level.getGameTime();
        for (int i = 0; i < Math.min(8, due.size()); i++) {
            var s = due.get(i);
            String m = String.format(java.util.Locale.ROOT, "%.1f", s.magnitude());
            long secs = Math.max(0, (s.at() - now) / 20);
            int dist = (int) Math.round(Math.hypot(s.x() - at.x, s.z() - at.z));
            ctx.getSource().sendSuccess(() -> Component.translatable(s.main()
                            ? "command.fts_geology.aftershocks_main" : "command.fts_geology.aftershocks_line",
                    m, s.x(), s.z(), dist, secs), false);
        }
        return due.size();
    }

    /**
     * {@code /geology find yellowstone [place] [tp]}: the caldera's middle as before, or one of its named places
     * ({@link com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone#PLACES}). Brigadier takes a literal word over
     * the setting argument beside it, so plain {@code yellowstone} comes here and runs as it always did.
     */
    private static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> yellowstoneFind() {
        var node = Commands.literal("yellowstone")
                .executes(ctx -> find(ctx, "yellowstone", false))
                .then(Commands.literal("tp").requires(CommandAccess::op).executes(ctx -> find(ctx, "yellowstone", true)));
        for (String place : com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.PLACES) {
            node.then(Commands.literal(place)
                    .executes(ctx -> FindCommands.find(ctx, "yellowstone", place, false))
                    .then(Commands.literal("tp").requires(CommandAccess::op)
                            .executes(ctx -> FindCommands.find(ctx, "yellowstone", place, true))));
        }
        return node;
    }

    static final String[] SETTINGS = {"subduction", "rift", "collision", "transform", "hotspot", "tube", "valley",
            "everest", "k2", "matterhorn", "yellowstone", "hotcrust", "sinkhole", "swallowhole", "oil", "fossils", "hydrogen", "porphyry", "reef", "neck", "dike"};
    static final String[] FAULTS = {"subduction", "rift", "collision", "transform"};
    static final String[] VOLCANO_ACTIVITIES = {"active", "dormant", "extinct", "any"};
    static final String[] VOLCANO_TYPES = {"strato", "shield", "fissure", "caldera", "island", "flooded", "eroded", "atoll",
            "guyot", "active", "dormant", "extinct"};
    static final String[] FEATURES = {"geyser", "hotspring", "giantpool", "terraces", "crater", "volcano",
            "shield", "strato", "fissure", "caldera"};

    // === /geology quake =====================================================

    /**
     * Triggers an earthquake. With no type it uses the real local fault; with an explicit type it
     * forces that style anywhere, which is how you compare all three deformations side by side on
     * flat ground - and how you demonstrate them in a classroom.
     */
    static int quake(CommandContext<CommandSourceStack> ctx, String forcedType, double magnitude) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());

        // Said to whoever gave the command -- a command block, the console, RCON -- and not only to the players the
        // shaking reaches, who may be none.
        if (!com.jeladastudios.ftsgeology.config.GeyserConfig.QUAKES_ENABLED.get()) {
            source.sendFailure(Component.translatable("command.fts_geology.quakes_off"));
            return 0;
        }
        if (!Earthquake.hasPlates(level)) {
            source.sendFailure(Component.translatable("command.fts_geology.no_plates_in_this_dimension"));
            return 0;
        }
        if (forcedType == null) {
            FaultType here = Earthquake.faultHere(level, at);
            double rolled = Earthquake.triggerHereMagnitude(level, at, magnitude);
            if (Double.isNaN(rolled)) {
                source.sendFailure(Component.translatable("command.fts_geology.no_fault_here_plate_interiors_do_not_rup"));
                return 0;
            }
            source.sendSuccess(() -> Component.translatable("command.fts_geology.quake_started",
                    String.format(java.util.Locale.ROOT, "%.1f", rolled), here.name().toLowerCase(java.util.Locale.ROOT),
                    at.getX(), at.getZ()), false);
            return 1;
        }

        FaultType type = switch (forcedType) {
            case "subduction" -> FaultType.CONVERGENT_SUBDUCTION;
            case "collision" -> FaultType.CONVERGENT_COLLISION;
            case "rift" -> FaultType.DIVERGENT;
            case "transform" -> FaultType.TRANSFORM;
            default -> null;
        };
        if (type == null) {
            source.sendFailure(Component.translatable("command.fts_geology.unknown_fault_type_s", forcedType));
            return 0;
        }
        // Use the real local strike when there is one, as the line lies in the world (ShownBoundary), so a forced quake
        // still lines up with the landscape; otherwise fall back to a fixed direction.
        PlateSample s = com.jeladastudios.ftsgeology.tectonics.ShownBoundary.sample(level, at.getX(), at.getZ());
        double sx = s.onFault() ? s.faultStrikeX() : 1.0;
        double sz = s.onFault() ? s.faultStrikeZ() : 0.0;
        double mag = magnitude > 0 ? magnitude
                : Earthquake.rollMagnitude(type, Math.max(0.6, s.stress()), level.random);
        // Say plainly that the type was forced, so a rift appearing on a collision boundary does not
        // read as a bug. Plain /geology quake with no type uses the real local fault.
        final FaultType real = s.faultType();
        if (real != type) {
            source.sendSuccess(() -> Component.translatable("command.fts_geology.forcing_a_s_rupture_here_the_real_bounda", forcedType, real).withStyle(ChatFormatting.YELLOW), false);
        }
        Earthquake.trigger(level, at, type, mag, sx, sz, true);   // command picked the type
        source.sendSuccess(() -> Component.translatable("command.fts_geology.quake_started",
                String.format(java.util.Locale.ROOT, "%.1f", mag), forcedType, at.getX(), at.getZ()), false);
        return 1;
    }

    // === /geology place =====================================================

    /** Force-places a feature here, bypassing the suitability gate, to test the structure alone. */
    static int place(CommandContext<CommandSourceStack> ctx, String what, int stage) {
        return place(ctx, what, stage, VolcanoSize.SMALL);
    }

    static int place(CommandContext<CommandSourceStack> ctx, String what, int stage,
                             VolcanoSize size) {
        CommandSourceStack source = ctx.getSource();
        ServerLevel level = source.getLevel();
        BlockPos at = BlockPos.containing(source.getPosition());
        boolean ok;
        // Why a volcano could not stand here, told after the line that it could not (the igniter's messages).
        Component why = null;
        switch (what) {
            // With a stage, one spring at that stage, plumbing and all; with none, a whole system as
            // world generation would build it.
            case "hotspring" -> ok = stage > 0
                    ? HotSpringSites.placeSingleSpringAt(level, at.getX(), at.getZ(), stage)
                    : HotSpringSites.placeHotSpringAt(level, at.getX(), at.getZ(),
                            HotSpringShape.MAX_STAGE);
            // A warm spring and its stair of travertine pools down the slope, on any rock.
            case "terraces" -> ok = com.jeladastudios.ftsgeology.worldgen.TravertineTerraces.placeAt(level, at.getX(), at.getZ());
            // A basin's giant pool here, on any flat dry ground, without the rule for where they go.
            case "giantpool" -> ok = HotSpringSites.placeGiantAt(level, at.getX(), at.getZ(), true);
            // An old explosion crater on any flat ground here, its radius by the stage: 7, 10, 12 or 15 blocks (11 without).
            case "crater" -> ok = com.jeladastudios.ftsgeology.worldgen.ExplosionCraters.placeAt(level, at.getX(), at.getZ(),
                    stage >= 1 && stage <= 4 ? new int[] {7, 10, 12, 15}[stage - 1] : 11);
            case "volcano", "shield", "strato", "fissure", "caldera" -> {
                // Ground, not canopy - see TerrainProbe.
                int y = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, at.getX(), at.getZ());
                if (y == Integer.MIN_VALUE) {
                    ok = false;
                    com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Place {} at {},{}: no ground under it", what, at.getX(), at.getZ());
                    why = Component.translatable("message.fts_geology.volcano_failed.hollow");
                    break;
                }
                BlockPos base = new BlockPos(at.getX(), y, at.getZ());
                int mag = size == VolcanoSize.SMALL
                        ? 8 + level.random.nextInt(12) : size.magnitude(level.random.nextDouble());
                // Naming a shape forces it, so all four can be compared side by side.
                VolcanoType forced = switch (what) {
                    case "shield" -> VolcanoType.SHIELD;
                    case "strato" -> VolcanoType.STRATOVOLCANO;
                    case "fissure" -> VolcanoType.FISSURE;
                    case "caldera" -> VolcanoType.CALDERA;
                    default -> null;
                };
                ok = forced == null
                        ? VolcanoBuilder.build(level, base, mag, size)
                        : VolcanoBuilder.build(level, base, mag, forced, size);
                // Low ground is refused here wherever the sea is: only the igniter looks for it, so its line, which
                // sends the player away from the shore, would be no help.
                if (!ok) why = Component.translatable(com.jeladastudios.ftsgeology.volcano.VolcanoPlan.refusal()
                                == com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Refusal.SEA
                                ? "message.fts_geology.volcano_failed.low"
                                : com.jeladastudios.ftsgeology.volcano.VolcanoPlan.refusalKey(),
                        com.jeladastudios.ftsgeology.volcano.VolcanoPlan.refusalFigure());
            }
            case "geyser" -> {
                int deepest = level.getMinBuildHeight() + 2;
                int highest = GeyserConfig.RETROGEN_MAX_Y.get()
                        - GeyserConfig.CHAMBER_TARGET_HEIGHT.get() - 3;
                int coreY = net.minecraft.util.Mth.clamp(
                        GeyserConfig.RETROGEN_MIN_Y.get() + 1, deepest, highest);
                ok = SurfaceFeatures.forcePlace(level,
                        new BlockPos(at.getX(), coreY, at.getZ()), 15, level.random, true);
            }
            default -> ok = false;
        }
        final boolean done = ok;
        final String named = size == VolcanoSize.SMALL
                ? what : what + " (" + size.name().toLowerCase(Locale.ROOT) + ")";
        // Two keys, one placeholder each.
        source.sendSuccess(() -> Component.translatable(
                done ? "command.fts_geology.placed_here" : "command.fts_geology.cannot_place_here",
                named), false);
        if (!done && why != null) {
            final Component reason = why.copy().withStyle(ChatFormatting.YELLOW);
            source.sendSuccess(() -> reason, false);
        }
        return done ? 1 : 0;
    }

    /** The season's snow pass run for some seconds round the command's position, for a test (see SeasonLine). */
    private static int snowPass(CommandContext<CommandSourceStack> ctx, boolean wet) {
        var at = ctx.getSource().getPosition();
        var lv = ctx.getSource().getLevel();
        int x = (int) Math.floor(at.x), z = (int) Math.floor(at.z);
        String s = com.jeladastudios.ftsgeology.worldgen.SeasonLine.passFor(lv, x, z, IntegerArgumentType.getInteger(ctx, "seconds"), wet)
                + "; " + com.jeladastudios.ftsgeology.worldgen.SeasonLine.describe(lv, x, z);
        ctx.getSource().sendSuccess(() -> Component.literal(s), false);
        return 1;
    }
}
