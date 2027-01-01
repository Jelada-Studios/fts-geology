// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen.terrain;

import com.jeladastudios.ftsgeology.GeysersMod;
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

/**
 * Which of the terrain's later changes a world is made with. A change to what the generator makes shows as a seam
 * where the new chunks meet the old ones, so some are kept for the worlds made after them, and a world made before
 * goes on as it always was.
 *
 * <p>It has to be known before the first biome is asked for, and a new world's spawn is looked for, and its
 * strongholds laid out, before a level has loaded its data. So a new world is told by its level data not being set
 * up yet, and an old one by its own small file in its data folder, read straight off the disk; the file is written
 * through the overworld's data once it loads.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class WorldgenRevision {

    private WorldgenRevision() {}

    /** Coasts the ground stands dry over are land, not the sea the climate called them (round 118). */
    public static final int LAND_COASTS = 1;
    /** A rift's axis sunk in its floor, deeper where it opens fast (round 118). */
    public static final int DEEP_RIFTS = 2;
    /** The mountains belted by height from the climate round them, forest to snow (round 128). */
    public static final int CLIMATE_BELTS = 3;
    /** No alluvial plain where only the ragging of its border put one, away from the body of a plain (round 129). */
    public static final int PLAIN_BODIES = 4;
    /** A river cut through a deposit another mod laid under its bed, as through any ground (round 129). */
    public static final int RIVER_DEPOSITS = 5;
    /**
     * Ground left green where the climate keeps it so: soil coloured under its grass rather than over it, steep slopes
     * and talus under the tree line clothed in a wet climate, volcanic and rift country grassed (Feel the Nature round).
     */
    public static final int GREENER_GROUND = 6;
    /** A volcanic arc belted by height as a fold belt is, forest at its foot to snow on its summits (FtN round). */
    public static final int VOLCANIC_BELTS = 7;
    /**
     * A large volcano's own ground (round 132): its crater, young lava and the fresh ash downwind of a live one the bare
     * volcanic highland, the rest of its body belted by height wherever it stands, a shield in a wet arc grassed.
     */
    public static final int VOLCANO_GROUND = 8;
    /** The ledges of a wet cliff under the tree line green, a shelf level with the ground beside it (round 132). */
    public static final int GREEN_LEDGES = 9;
    /** A beach only at the water: ground the climate called beach well over the sea is the land beside it (round 135). */
    public static final int HIGH_BEACHES = 10;
    /** A river ending on the shore short of the sea cut on through the strip of sand to the water (round 135). */
    public static final int MOUTH_BERMS = 11;
    /** A river's bed dug to where it was drawn where the noise left it standing higher under the water (round 136). */
    public static final int DRAWN_BEDS = 12;
    /** Terralith's basalt cliffs only on a coast whose rock is basalt; elsewhere the shore round it (round 137). */
    public static final int BASALT_COASTS = 13;
    /** A named mountain the near ring has no room for looked for on from ten kilometres, the tall world too (round 138). */
    public static final int NEAR_LANDMARKS = 14;
    /** Above the snow line no cave is carved: no shaft in a summit, no cavern in a peak (round 142). */
    public static final int SOLID_SUMMITS = 15;
    /** The deep rock of an arc, a prism and the mantle in rounded bodies, not in eight-block cubes (round 142). */
    public static final int ROUND_BODIES = 15;
    /** A summit kept under the top of the world's ground, a named mountain laid a little smaller, not cut flat (round 142). */
    public static final int SOFT_SUMMITS = 15;
    /** A rift between a continent and an ocean plate sinks inland from the line, the ocean side quiet up to it, not a wall
     * on the line with another biome on top (round 142). */
    public static final int MARGIN_RIFTS = 15;
    /** Dry ground the climate calls sea takes the climate's own land there, however far from a coast (round 144). */
    public static final int INLAND_CLIMATE = 16;
    /** The ocean side of a rift against a continent rugged away from the line as the rift is, not quiet throughout (round 144). */
    public static final int RUGGED_MARGINS = 16;
    /** A named mountain kept off a rift between continents: no graben under its crop or round it (round 146). */
    public static final int CLEAR_LANDMARKS = 17;
    /** A river's mouth dug to its drawn floor as the rest of it is: no ridges standing a block under the water (round 151). */
    public static final int MOUTH_BEDS = 18;
    /** The biomes of mods that add theirs through TerraBlender, Biomes O' Plenty's among them (round 151). */
    public static final int REGION_BIOMES = 18;
    /** A hole on a big cone's flank cut down with the ground round it and roofed under the profile, not at its rim, and a
     * hollow half seen at a chunk's edge not taken for a hole (round 151). */
    public static final int CUT_ROOFS = 18;
    /** Large ore bodies that crop out on bare rock, their float and placer down the streams (round 159). */
    public static final int ORE_BODIES = 19;
    /** A boundary lent by a plate across a junction read from the side of its line the column stands on, so a range
     * running past a rift does not end in a wall where the nearer plate changes; and a roof kept over the caverns
     * (round 160). */
    public static final int LENT_SIDES = 20;
    public static final int CAVE_ROOFS = 20;
    /** A fold belt's layers folded into upright folds along its boundary and laid by metamorphic grade, and a
     * foreland's beds folding as they near the range (round 161). */
    public static final int FOLDED_BELTS = 21;
    /** A river's bed brought up to the sea's floor over its last stretch to the shore: no trench and pit at the mouth
     * (round 162). */
    public static final int MOUTH_RAMPS = 22;
    /** Mountain rivers floored with gravel, sand and their own bedrock, not cobblestone, and the sea's floor by a mouth
     * with what a river brings down (round 162). */
    public static final int RIVER_BEDS = 22;
    /** Rivers shallower (a grown river four blocks deep in the tall world, three in the normal one) and of a steadier
     * width; a mouth's bed brought up to a shallow shore (round 165). */
    public static final int RIVER_SHAPES = 23;
    /** In a world whose streams are Streams Reflowing's, channels cut in the terrain only down to their water's top, the
     * rest dug as the water is laid, so its streams meet the rivers at their water (round 165). */
    public static final int RIVER_LEVELS = 24;
    /** A river's edge column made bank where its water stood upright over the column beside it, another mod's stream
     * cut down beside it or a drop too deep to build up (round 166). */
    public static final int RIVER_WALLS = 25;
    /** The strongholds' ring search asks the biomes with no river in them: tracing the rivers for it made a new world
     * take most of a minute (round 167). */
    public static final int RIVERLESS_RINGS = 26;
    /** A river held up at its end only by water held up itself, a lake or the sea below, not by the next river's ground:
     * no water climbing up into a confluence (round 168). */
    public static final int JOIN_BACKWATER = 27;
    /** A volcanic arc clothed by height in any climate; the bare volcanic highland only where a volcano paints it (round 168). */
    public static final int ARC_CLOTHED = 28;
    /** Two parts of a lake a ridge keeps apart joined by a tunnel at the water's level under it (round 168). */
    public static final int LAKE_TUNNELS = 29;
    /** A river swung round at its end to come into the river it joins at an angle, not alongside it (round 168). */
    public static final int ENTRY_ANGLES = 30;
    /** A river's way through a cell drawn as one smooth curve from crossing to crossing, no corner at a cell's edge (round 169). */
    public static final int SMOOTH_WAYS = 31;
    /** A continental rift's axis in stretches: a lake-floored trough, or a narrow deep fissure walled with basalt (round 169). */
    public static final int RIFT_FISSURES = 32;
    /**
     * Two parts of a lake a ridge keeps apart: the upper one at its own level under the ridge's lowest point, spilling
     * over it in a cascade to the lower, or in karst through a swallow hole and a cave to a spring; no tunnel (round 169).
     */
    public static final int LAKE_CASCADES = 33;
    /**
     * A mouth's bed past the shore at the sea's own floor, and at the shore as deep as the sea is there: no groove a
     * block under the shallows out from the mouth, ending in a step up where the fill stopped (round 169).
     */
    public static final int SEA_BEDS = 34;
    /**
     * A river's turn from one cell's heading to the next taken over both cells: the way crosses between two cells
     * along the chord from the crossing before to the crossing after, not along the lattice's own step (round 170).
     * With it the rift's basalt strip along its fissures, no lava in them, the springs along the axis and a sharper
     * inner graben; the fold belt's beds with ragged edges at the surface and fewer red beds.
     */
    public static final int SMOOTH_BENDS = 35;
    /**
     * A continental rift's fissure in overlapping segments that run side by side through the overlap, the water
     * standing to each crack's end, the basalt strip flanking every crack that is there; and the rift's heat on the
     * crack's own line in geothermal fields a kilometre or so apart, the springs, the fumaroles and the sinter floor
     * all drawn from it (round 171).
     */
    public static final int RIFT_ECHELON = 36;
    /**
     * A wide river drawn as one curve along its length, through one crossing in a few and only near the rest, each cell
     * drawing its piece of it over the valley's floor (round 171). Drawn through every crossing, a river sixty wide
     * turned a right angle of the lattice inside one cell of eighty blocks, on a radius of a width and a half, whatever
     * heading it was given there.
     */
    public static final int WIDE_BENDS = 37;
    /**
     * A continental rift's heat along every fissure stretch (round 172): the basin's floor and biome in a band beside
     * each crack, its geothermal fields oftener and longer, fumaroles on the crack's lip. With it a live volcano's fresh
     * tephra thick only up its cone, thinning to a scatter at its foot under the forest, and laid in patches of one
     * stuff rather than a speckle of three.
     */
    public static final int RIFT_FIELDS = 38;
    public static final int ASH_FANS = 38;
    /**
     * Hot springs and the volcanoes the ground raises built with dice of their own, from the world's seed and their
     * place (round 179, {@code util.SiteDice}): thrown off the level's random, a world made twice had them differ. And
     * a spring decided only on what is sure to be there: the relief ground's own tile under its water table, a chain
     * of terraces ending at the ground held for it.
     */
    public static final int SEEDED_SITES = 39;
    /**
     * The relief world's geothermal ground, rocks and porphyry copper laid by its own arcs and rifts (round 179): the
     * arc's volcanoes stood two and a half thousand blocks back from the trench, but the springs, geysers, small cones,
     * the arc's rocks and its copper still followed the tall world's narrow fault zone, on the cold fore-arc in front.
     * A boundary pulling a continent off an ocean has no rift to stand on there, and no geysers along its coast.
     */
    public static final int RELIEF_ARCS = 39;
    /**
     * No ruin, temple or hut built on the surface stands in a river (round 183): vanilla lets a ruined portal start in
     * the river biome, and the channels are cut there, so portals and another mod's small huts stood in the water.
     * Only the villages were kept out of it before.
     */
    public static final int RIVER_STRUCTURES = 40;
    /**
     * The named mountains from thirty metre ground (Copernicus GLO-30, round 184) in the frames of the ninety metre
     * crops, their steep faces in their own dark rock; and on every mountain the thick snow let go off faces of single
     * steps as the layer of snow is (SteepSnow), so it lies in streaks down them.
     */
    public static final int SHARP_LANDMARKS = 41;
    /**
     * A wide river's curve spaced by the distance between its control points (round 189): spaced evenly, it overshot
     * where the controls stood close on one side and far on the other and looped back on itself, a dead-end pocket of
     * water by the river every fifteen kilometres of big river.
     */
    public static final int ROUND_BENDS = 41;
    /**
     * The thick snow, the named mountains' glaciers and the snow line's animals from the belts' own snow line, the
     * climate's, wherever the mountains are belted (round 189): from one height for the whole world, a cold country's
     * snowfields lay under a thin layer for hundreds of blocks under it and a hot one's had none under its snow.
     */
    public static final int CLIMATE_SNOW = 41;
    /**
     * The terrain map, the far view's, with the large volcanoes' cones, the named mountains' dark faces and the steep
     * faces' bare rock under the snow line's snow (round 189). The blocks of the world are not touched; the map only
     * draws them as the chunks will be.
     */
    public static final int FAR_VIEW = 41;
    /**
     * The relief world's climate biome under its ground asked at each step of depth's top (round 189), not at whichever
     * quart of the step was asked first: the underground biomes, and with them some structures' starts, came out by the
     * order the chunks were made in.
     */
    public static final int ORDER_FREE = 41;
    /**
     * The relief world's snow, glacier ice and named mountains' dark faces judged from the terrain's own heights
     * across a chunk's edge (round 190), not from the neighbouring chunk as it stood: in a world made in single player
     * the edge rows came out lines of bare rock through the snow, the chunks' edges picked out in stairs for hundreds
     * of blocks along where the generated land had ended at one time.
     */
    public static final int EDGE_FREE = 41;
    /**
     * Over the tree line a slope of forty-five degrees sheds its soil (round 190): grass, podzol and coarse earth held
     * on high faces up to fifty-six, brown patches high on the Matterhorn's flanks.
     */
    public static final int ALPINE_FACES = 41;
    /**
     * The named mountains only off the volcanic arcs, and no volcano within reach of one (round 190): the Alps, the
     * Himalaya and the Karakoram are collision ranges with no arc in them, and the Matterhorn stood in an arc, a
     * stratovolcano taller than itself four kilometres off. In new worlds the mountains stand in other ranges.
     */
    public static final int NAMED_QUIET = 41;
    /**
     * A rift's crack holds its water at one level across it, a water table under the ground at the crack's line, and
     * the carvers keep out from under it; no hot spring's pool is laid over a crack (round 194). Each column stood its
     * water a few blocks over its own floor: the crack's shallower sides held theirs up to fifteen blocks over the
     * middle's with nothing between, and caves cut under the water left it hanging over air (the long world's seed:
     * 3 to 16 block steps of still water along every wet crack, none anywhere else).
     */
    public static final int FISSURE_LEVELS = 42;
    /**
     * In the tall world a named mountain only where the whole of its crop stands on a continent (round 195): only the
     * crop's middle was asked, and the Matterhorn of 1524132292291228941 stood with its summit on an oceanic plate,
     * its faces basalt.
     */
    public static final int LANDMARKS_ASHORE = 42;
    /**
     * A part of a lake is raised over a ridge only where no lower part lies beside it (round 195): the river's bed ran
     * on through the ridge into the raised part, its points the main part's, and a trench four blocks down ran through
     * the raised water along the river, its sides walls of standing water (seed -55175622416382388, -1630,4199).
     */
    public static final int LAKE_WALLS = 42;
    /**
     * A hot spring that spills into standing water runs into it (round 195): the terraces of a chain stood a few blocks
     * apart, each held at its own level, with only a dry streak of crust from one down to the next. The overflow now
     * runs in a thin stream of still water over its streak and falls into the pool below.
     */
    public static final int SPRING_RILLS = 42;
    /**
     * The relief world's mountains clothed by their own climate all the way up (round 197): the tall world's rule that
     * every column over y 330 and not under snow is bare rock stood in its surface rules, and in a warm country, where
     * the tree line is over three hundred and fifty and the meadow goes on to four hundred and thirty, a whole range's
     * forest edge and meadow came out as bare stone.
     */
    public static final int BELT_GROUND = 43;
    /**
     * The relief world's collision belts in folded rock across the whole belt it raises (round 197), not only in the
     * tall world's fault zone a few kilometres wide down the middle, and their cores banded with less plain stone:
     * gneiss, schist, pale granite sills, marble and quartzite. A range's high country was gneiss bodies in stone.
     */
    public static final int BELT_ROCKS = 43;
    /**
     * Glaciers on every high range of the relief world wet enough for them (round 197), not only on the three named
     * mountains: ice under the snow of its cirques and valley heads, tongues down the valley floors under the snow
     * line, their lower reaches under the rubble they carry, with moraines along their sides.
     */
    public static final int ALL_GLACIERS = 43;
    /**
     * The relief world's streams from half the catchment (round 197): its ranges had a quarter fewer rivers of twenty
     * square kilometres and over than real ones (HydroRIVERS), and the streams of ten to twenty were not drawn at all,
     * so the parallel streams down a range's flank stood apart like the teeth of a comb.
     */
    public static final int SMALL_STREAMS = 43;
    /**
     * A river column that lies in a neck of a lake gets the river's water when the lake's is refused (round 202): the
     * neck's fill wants every side under the lake's water to be lake, and a channel beside it is not, so the column was
     * left with neither -- a dry line of grass, a block wide and tens long, between a lake and the river running out of
     * it, and single dry columns in a wide river along a chunk's edge.
     */
    public static final int GAP_RIVERS = 44;
    /**
     * The relief world's volcanic arcs and plumes lifted by an amount that goes over smoothly from the sea's to the
     * land's across the coast's band (round 202): it switched half way across, and where a coast wandered through an
     * arc the ground stood as a wall up to a kilometre high along that line, straight for kilometres.
     */
    public static final int COAST_ARCS = 45;
    /**
     * The relief world's height over a valley's floor counts a valley only as far as it cuts (round 204): taken whole up
     * to the edge of its reach, and from the first block of depth, it jumped by tens of metres where a valley came into
     * the count, and the ground's texture, faded on a valley's floor by that height, stood up in short straight cliffs of
     * ten to twenty blocks on the high ground between valleys.
     */
    public static final int FLOOR_REACH = 46;
    /**
     * The faults across a relief rift's floor die out at the floor's edge (round 204): they were cut off there at
     * whatever throw the last had, and the floor stood a straight step of up to thirty metres along the wall's foot.
     */
    public static final int FLOOR_EDGE = 46;
    /**
     * A relief basin's fill takes up its texture's hollows no faster than three times its own depth (round 204): kept in
     * proportion alone, a hollow a hundred metres deep came back within the last few metres of fill at the basin's rim,
     * and the ground stood up in a wall along the rim's lattice cells, straight and up to eighteen blocks high.
     */
    public static final int BASIN_RIMS = 46;
    /**
     * The relief world's steep tests -- the lithology rule's and vanilla's own -- read a neighbour past the chunk's edge
     * off the terrain (round 207): the edge column, unable to see it, judged its slope from one side alone, the
     * lithology rule doubling the rise and vanilla's taking it as it was, and from afar a slope's bare rock stood in a
     * grid of lines sixteen blocks apart (two thirds of the edge rows bare where the rest of the chunk was half).
     */
    public static final int EDGE_STEEP = 47;
    /**
     * A lake's edge over a river running well below it is a fall or a shore (round 207): where the river runs out of
     * the lake, falling water from the lake down into it; elsewhere the lake's edge column is ground up to the water.
     * Before, no falling water was hung from a lake over a lower river at all, and where the river's valley was cut up
     * to the lake on its shelf, the lake stood at the lip as an upright sheet of water five to twenty-three blocks over
     * the river leaving it, or all round a lake the river ran past.
     */
    public static final int LAKE_EDGES = 47;
    /**
     * A river out of a lake keeps the lake's level for as long as it runs beside the lake's water, and comes down only
     * once it has left the lake behind (round 208); a step in a river may hang a fall as high as a lake's. Before, the
     * river kept the lake's level for its first two points only: one that ran on along the shore stood five to twenty
     * blocks under the lake beside it, leaving the lake a table over the valley, and the gorge it cut through the lake's
     * own rim left thin fins of rock between its channel and the lake.
     */
    public static final int LAKE_OUTLETS = 48;
    /**
     * Only short narrows between a lake's parts (round 208). A lake the lattice floods over a plain stands in the
     * plain's dips, and the narrows joining them, laid four ways along the grid, ran on for hundreds of blocks: straight
     * canals of still water turning at right angles, taken for streams. Parts further apart stay apart, ponds at the
     * lake's level.
     */
    public static final int SHORT_STRAITS = 48;
    /**
     * Rivers run on through a lake that is not drawn (round 209). The lattice floods every hollow, and only a lake a
     * river big enough leaves is drawn; since the smaller streams came in, a stream ran into such a dimple and stopped
     * dead on dry ground, and the river below it rose from nothing at its full width.
     */
    public static final int CROSSED_DIMPLES = 48;
    /**
     * A rift valley's floor has its sediment (round 214). The fill lay only along the axis on the tall world's ruler, so
     * under most of the relief world's valley floor the basement came up to the soil and the coal measures, in the cover
     * alone, had nowhere to go: a basin by the deposits' own rule, among the poorest ground in coal.
     */
    public static final int RIFT_BASINS = 49;
    /**
     * A volcano's skirt came down on the country whole, but for a strip along each river: the river ran in a slot with
     * walls twenty blocks high (ApronEdifice). Its height is now held to a bank's beside the water.
     */
    public static final int APRON_BANKS = 50;
    /**
     * A cone laid over a river kept the channel's dent on its flank, a dry course going nowhere, and holes down to the
     * buried water where the ground probe saw none. It is laid from the ground as it was before the channel was cut.
     */
    public static final int CONE_OVER_RIVERS = 50;
    /**
     * A foothill stopped dead at the sea, a wall up to twenty blocks high, and the skirt's skin under the water ended on
     * one long arc of a step across the sea floor. Foothills die away towards the shore, and the skin with the depth.
     */
    public static final int SHORE_FOOTHILLS = 50;
    /** A dormant stratovolcano's crater is cold, not a live one without its lake: {@code volcano.DormantCrater}. */
    public static final int DORMANT_CRATERS = 50;
    /**
     * A river that came to a dry part of a lake stopped there at its full width, its end as blunt as if cut off: the lake
     * drawn a block under a flat plain stood hundreds of blocks away in parts. It runs on across the lake's dry cells to
     * water that can take it ({@code RiverPieces.lake}).
     */
    public static final int DRY_LAKE_WAYS = 51;
    /**
     * A rift's crack stopped either side of a stream and left a span of ground a dozen blocks long across it, the stream
     * running over the top: it read as a bridge. A thin stream now falls into the crack and starts again on its far side
     * ({@code ReliefGround.crackHole}); a river keeps the crack off, as a river crossing does.
     */
    public static final int CRACK_FALLS = 51;
    /**
     * A hot spring's pool sat a block under the ground round it, one block deep all over, soil showing at its water line
     * and its colours in rings the wrong way out. It is full to the brim now, a big one on a low mound of its own crust,
     * a shallow shelf round a funnel deepening to its middle, lined against caves, the colours out along its overflow
     * ({@code SpringForm}); and a system comes out at stage two, three or four rather than always four.
     */
    public static final int SPRING_FORM = 53;
    /** A geothermal basin's white flat is one deposit in patches: travertine over limestone or marble, silica sinter elsewhere. */
    public static final int BASIN_DEPOSIT = 53;
    /** A natural geyser shows before it first erupts: a flat of sinter round its mouth, by its size. */
    public static final int GEYSER_PLATFORM = 53;
    /**
     * A natural geyser comes with its cone, on that flat: a short one for a small geyser, three or four blocks for a
     * middling one, a wide low hill with a cone in its middle for an Old Faithful (GeyserCone), the vent opening at the top
     * of its throat. Before, it had none until its eruptions laid one, and they laid it in the rock under the ground.
     */
    public static final int GEYSER_CONE = 53;
    /**
     * Small block geysers (geyser_nozzle) near the hot springs on silica ground, at least sixteen blocks apart: a few
     * blocks of sinter cone playing on a clock of their own (BlockGeysers).
     */
    public static final int BLOCK_GEYSERS = 53;
    /**
     * Travertine terraces: a warm spring on a limestone or marble slope and the white stair of one-block pools its water
     * built down the fall line (TravertineTerraces), laid once with the land.
     */
    public static final int TRAVERTINE_TERRACES = 53;
    /**
     * Bobby-sock trees: a tree whose trunk stands on a basin's white flat, a pool's apron or its colours is dead, its
     * leaves gone, its logs bare or stripped, a collar of the deposit round its foot (DeadTrees).
     */
    public static final int DEAD_TREES = 53;
    /**
     * Acid ground (Norris type): in part of a silica basin's floor, picked by a slow noise, the ground is bleached to clay,
     * calcite and white terracotta, native sulfur crusts round its steam vents, its mud pots stand closer, and neither grass
     * nor trees grow on it (GeothermalBasin, DeadTrees).
     */
    public static final int ACID_GROUND = 53;
    /**
     * Old hydrothermal explosion craters (Pocket Basin, Mary Bay): now and then in a geothermal basin a round pit fifteen
     * to thirty blocks across, full of water, its rim the rubble the blast threw out (ExplosionCraters).
     */
    public static final int EXPLOSION_CRATERS = 53;
    /**
     * A giant hot pool, at most one to a geothermal basin (Grand Prismatic): a spring built at a stage of its own, some thirty
     * blocks across, its funnel eight deep, its apron and colours wider (GiantPools).
     */
    public static final int GIANT_POOLS = 53;
    /** Now and then a big pool in a basin has a twin beside it, as Doublet Pool (HotSpringSites). */
    public static final int TWIN_POOLS = 53;
    /**
     * A hot spring's pipe comes all the way up to its pool: the water column from the reservoir stands to the block under
     * the pool's floor at the vent, with no choke of calcite and no rock between, and the reservoir under it is full of
     * water, so Flowing Fluids has no air below to run the pipe out into. The warm bed's magma over the pipe sits off to a
     * corner of it, and every rebuild of the pool (a new stage, a quake) bores the pipe back up to the floor
     * (HotSpringSites.joinConduit). Before, the pipe stopped eight blocks short, under a plug and a block of magma.
     */
    public static final int SPRING_PIPES = 54;
    /**
     * A pool of its own kind, ringed in colour (Grand Prismatic, Morning Glory): about one big silica pool in three, and
     * four in five on a geothermal basin's floor, and every giant, has its colours all the way round, a thin bare lip
     * then yellow, orange and brown rings, long and ending in green down its overflow, short on its far side, the rings'
     * widths wobbling, and fingers of colour running out from the edge; under its water an orange film on the shelf by
     * the edge and yellow a block in (SpringForm.paintRinged). The rest stay as they were, the colours along the overflow
     * only; travertine pools are never ringed.
     */
    public static final int RINGED_POOLS = 54;
    /**
     * A small block geyser has a pipe under it, for the look of it: a closed column of water twelve to twenty blocks
     * down from under its mouth, a small pocket at its foot, skinned in sinter (BlockGeysers.pipe). Before, its mouth sat
     * on the ground with nothing under it.
     */
    public static final int BLOCK_GEYSER_PIPES = 54;
    /**
     * A natural geyser is not sited where more than a fifth of the ground its flat and cone cover tops out in blocks the
     * land did not lay (a build, a mod's packed mud): a few other places in its chunk are tried, then none
     * (SurfaceFeatures.geyserSite). Its flat and cone stepped round such blocks and left a ragged hole in the middle.
     */
    public static final int GEYSER_SITING = 54;
    /**
     * A stream that came across a rift's crack fell into it (CRACK_FALLS), and its fall ended on a ledge six blocks over
     * the crack's water, the crack dry for seventeen blocks under it; a river kept the crack off and left a sheer end
     * either side of a span of ground. Where a channel comes across a crack now, the crack is choked with fallen rubble
     * up to the channel's bed and its banks, the rubble sloping down along the crack either side to its floor or its
     * water (ReliefGround.plugLimit); the stream runs over it on its own bed. The rubble is the crack's own basalt,
     * broken deepslate and blackstone (RiftFissureRule).
     */
    public static final int CRACK_PLUGS = 55;
    /**
     * A natural geyser's flat and cone stepped round packed mud a mod had laid as ground, taking it for a build, and left
     * a ragged ring with holes in it. Packed mud on top of its column, on natural ground and with no build beside it now
     * takes them as any ground does (EruptionHandler.isGeyserGroundProtected); placed geysers and growing cones have
     * done so in every world since round 220.
     */
    public static final int GEYSER_MUD = 55;
    /**
     * A small block geyser stood by two springs in five, wherever the spring was: on a lone spring high on a mountain its
     * flat sat on a ledge of a steep meadow. Now it stands only on a geothermal field's floor, its odds falling with the
     * floor's depth, and not where the land within eight blocks rises or falls more than three
     * (BlockGeysers.inField); a cored geyser is not sited on such a slope either (SurfaceFeatures).
     */
    public static final int GEYSER_FIELDS = 56;
    /**
     * A cored geyser's pipe was bored up through the rock a few blocks an eruption, so a new geyser played into caves for
     * its first plays; a block geyser's and a hot spring's pipe went dead straight down. Now a cored geyser's pipe is laid
     * whole with it, from its chamber to its mouth, and the three wander a block or two off their column and back, a long
     * one with a side chamber or two (NaturalPipe).
     */
    public static final int NATURAL_PIPES = 56;
    /**
     * A geyser's cone and its flat of sinter were round, and the flat ended on a line in the grass. Now they are drawn out
     * down the slope the water runs off, their edge in a few lobes, and past it crust comes and goes and runs on downhill
     * in a strip (GeyserShape); cones grown later keep the plan.
     */
    public static final int CONE_SHAPES = 56;
    /**
     * A hot pool on a slope was walled down to the ground below it, up to six blocks of bare sinter, and its apron stood
     * on six more: a white plinth on the hillside. Now a pool is only as big as the slope under it allows
     * (HotSpringSites.fittingStage: the land's rise or fall across its reach), and the ground falling away round its rim
     * is made up first with a grassed bank, a block down a block out under its apron and past it, before the crust is
     * laid; the rim and the apron are walled at most three blocks (SpringForm).
     */
    public static final int SPRING_FOOTING = 57;
    /**
     * A hot spring's water body sat fifty blocks under its pool, or twenty under the water table; a cored geyser's at the
     * world's floor. Now a spring's sits as deep as a geyser's, eight to twenty blocks over the floor, its pipe running up
     * from there (HotSpringSites.place; a line a quake seeds keeps the old depth, as it bores up on its own).
     */
    public static final int DEEP_SPRINGS = 57;
    /**
     * The water body under a spring or a geyser was a box: square layers, square walls. Now it is a hollow grown out from
     * the column over its heat bed, lobed and leaning, as many cells a layer as the box had so a geyser builds the same
     * pressure (NaturalChamber).
     */
    public static final int NATURAL_CHAMBERS = 57;
    /**
     * The bed of a river's last stretch is ramped up to meet the shore, and stood a block over the water drawn for it
     * near the sea; the fill took a column whose floor stood over the drawn water as the bank, so over a low beach a
     * river stopped five to eight blocks short of the sea with a strip of grass between. At a mouth the floor is now
     * held against the water the fill lays there, the sea's (RiverWater).
     */
    public static final int MOUTH_FILL = 57;
    /**
     * Every tree standing on a basin's deposit was left as a bleached trunk, so a basin under forest became a field of
     * snags. Now three in five of them are gone whole, trunk and all, as the hot ground's dead trees fall and rot away;
     * the rest stand with their white collars (DeadTrees.column).
     */
    public static final int FEWER_SNAGS = 58;
    /**
     * Each relief world has its Yellowstone: a great caldera on the hot spot's swell, its lake, domes, canyon and
     * geyser basins laid out as on the real map at about a third of its size (ReliefYellowstone).
     */
    public static final int YELLOWSTONE = 59;
    /**
     * A river whose way runs through a ridge deeper than the gorge allowance was left dammed: the channel uncut across
     * it, the water ending at a face of rock and going on behind it. Its way is a crossing the drainage chose, as an
     * antecedent river keeps its course through a rising range, so now it cuts its gorge all the way down (up to three
     * times the old allowance); its walls step up as before and stand as a cliff where they leave the reach
     * (RiverPieces.gorge).
     */
    public static final int THROUGH_GORGES = 59;
    /**
     * Where a river came into another, the width there was the mean of the lengths round it, weighted by nearness: the
     * narrow river's last length, reaching into the wide one, took the wide one's width down at the junction, and its
     * channel narrowed there to a waist, a belt pulled in across it. Now a column inside any length's own width is in
     * a channel at least that wide (RiverNetwork.at).
     */
    public static final int WIDE_JOINS = 59;
    /**
     * A river's bed was cut flat across under its water and up two blocks a block at the sides: a box, the same at every
     * bend. Now it is shaped across (relief world): a wide U on a gentle river, a V over rock on a torrent, and at a bend
     * the deepest line swung to the outer bank, cut steep there, with a point bar of sand sloping up on the inner side
     * (BedProfile). Only the floor under the water changes; the water, the width and the network are as they were.
     */
    public static final int BED_PROFILES = 61;
    /**
     * A river out of a lake came down sharply where it left it. A river leaving its lake early jumped half way down
     * to the next node at once; and a fall of over four blocks from the held level was taken back to the lake's own
     * edge, the lake left standing as a wall of water over the river in a gorge. Now (relief world) the river leaves
     * its lake at the lake's level and comes down evenly from there, and such a fall is cut as a ramp through the
     * shelf the lake stands on, from the lake's edge down to where its banks give out: a cascade in a notch, the way
     * an outlet cuts back into its lake's rim (RiverPieces.lay). Only a lake brimming at the very lip of a drop still
     * falls at its edge.
     */
    public static final int LAKE_LIPS = 63;
    /**
     * A sleeping stratovolcano's crater floor was its lava lake crusted over, level from wall to wall, under a funnel of
     * even rings. Its floor lies in low rises and flats with talus in fans at the foot of the wall, the wall comes down
     * as a broken slope, and its fumaroles stand in a field of bleached, sulphur-crusted ground. A volcano finished
     * before keeps its crater.
     */
    public static final int CRATER_DOMES = 62;
    /**
     * A river's shaped bed met the flat bed of water laid out by design (Yellowstone's canyon) in a step across the
     * channel; it eases to flat along the river toward it.
     *
     * <p>(The same number held a dam at a lake's outlet, LAKE_BRIMS, in the test jars of rounds 245 and 246 (S69): the
     * owner found the dam worse than the wall it replaced and it was taken out whole, not kept for those jars' worlds.
     * A world made with one of them, stamped 64 to 66, lays no dam in the land it makes from here on, and a lake's
     * outlet cut by a chunk made before and one made after may show a step there. No released world has the number.)</p>
     */
    public static final int BED_EASE = 64;
    /**
     * Hot ground on Yellowstone's caldera floor (HotCrust): pockets of scalding water and boiling mud under a thin
     * sinter crust that breaks underfoot, each with its patch of bleached ground and a steaming chimney.
     */
    public static final int HOT_CRUST = 65;
    /**
     * The caves under Yellowstone's caldera are hydrothermal (CalderaCaves): sinter and travertine on their floors where
     * it is warm, bleached rock, sulphur and boiling mud where it is hot, steam chimneys and cooling crust over the lens.
     * And the rock itself (CalderaRock): over the lens its chilled crust, rock baked dark and rock bleached, where cold
     * deepslate lay two blocks over the magma; and under the hot fields and the geyser basins the rock altered and
     * veined all the way up from the lens, a cave in it hot at any depth.
     *
     * <p>(The rock came a few commits after the caves under the one number: no jar with the caves and without the rock
     * was ever given out, so no world stands between the two.)</p>
     */
    public static final int CALDERA_CAVES = 66;
    /**
     * The mod's biome source is found inside another mod's wrapping one (Blueprint's biome slices): a volcano's ground
     * biomes and TerraBlender's regions then reach such a world. A world made before, whose chunks have neither, keeps
     * going without them, or its new chunks would meet the old at a seam.
     */
    public static final int WRAPPED_SOURCES = 66;
    /**
     * A river's deep line is held shallow (BedProfile): at a bend it lay up to eight blocks under the reach's own
     * depth, a trench a swimmer lost the light in on a river thirty blocks wide. It lies half as far under it as it
     * did, three blocks at the most, and never deeper than a third of the river's width.
     */
    public static final int SHALLOW_BEDS = 67;
    /**
     * A river carried on into the river it joins leaves the crossing between their cells on the heading its own channel
     * reached it with. It set out along the lattice's step instead, and turned a corner on the crossing itself.
     */
    public static final int EASY_ENTRIES = 68;
    /**
     * A lake's shore shelves under its water (LakeShelf, relief world): a block deep at the water's edge, three by
     * twelve blocks out, and deeper by half a block a block from there, wherever its hollow lay deeper than that. Every
     * lake's ground fell two blocks at the waterline, and a lake in a narrow valley stood six to nineteen blocks deep
     * a few blocks from its bank. The water's level and the columns it covers are unchanged.
     */
    public static final int LAKE_SHELVES = 69;
    /**
     * No geyser on the upper half of a large volcano's body. One was laid there now and then before the mountain's
     * summit was finished: the crater was then cut through its pipe, and the geyser went on playing from where its
     * mouth had been, a column of steam and water in the air over the crater.
     */
    public static final int BARE_SUMMITS = 69;
    /**
     * A volcano's apron runs on under a lake as a skin on its bed. The cone's flank comes down to a seam some four
     * blocks thick at its foot, and the apron takes that down to nothing over the ground beyond; a lake's columns the
     * apron left alone, as it leaves a river's channel, and where a cone's foot stood in a lake the seam ended there
     * as a wall of rock across the lake's floor.
     */
    public static final int LAKE_APRONS = 70;
    /**
     * A lake's way out to the river that takes its water on stands at the lake's level where it leaves the lake
     * (RiverPieces, the lake's own cell). The banks that hold a way's water up are read beside it, and beside the first of a lake's way
     * out lies the lake itself: read as its bed, blocks under its water, the "bank" let the way's water down to the bed
     * at the lake's very edge, and it ran on that low to the river, which starts at the lake's level: the water stepped
     * down out of the lake and climbed again some fifty blocks on, by as much as nine blocks. A bank's place in the
     * lake's own water holds the lake's level now, as it does for the river that runs on beside a lake (LAKE_OUTLETS).
     */
    public static final int LAKE_WAYS_HELD = 71;
    /**
     * A river comes into the river it joins leaning downstream (RiverPieces.slant). Its way in was laid to the nearest
     * of that river's water, across the bank, and where the river's length in the cell starts beside the crossing it
     * came by, that was the length's very start: a river that had run beside the one it joins, the same way, turned
     * square across to it sixty blocks back from where the two would have met. Half of all joins came in at ninety
     * degrees or more. The way in now goes to a place further down the river it joins, to meet it at forty-five
     * degrees or as near that as its course gives: in the cell, or, where the river's course in the cell ends at the
     * corner the lesser river comes in by, on its course in the node after.
     */
    public static final int SLANT_JOINS = 72;
    /**
     * A lake whose river leaves over a drop stands at its own sill (RiverPieces.buildMask, relief world). A lake's level
     * is the lattice's, read off ground coarser than the relief world's: where the real ground's lip lay a few blocks
     * under that level the water ran on past it, down the valley its river leaves by, out to the end of the lake's
     * reach, and stopped there with nothing to hold it. The river began at the foot of that edge, in a gorge cut back
     * to it, and the lake fell into it down a flat wall of rock as wide as the gorge and as high as the valley had
     * fallen: twenty blocks at 3324,1714 on seed 12345. Such a lake is now filled only to the highest ground on the
     * lowest way out of it, and its river, laid on points a quarter as far apart, keeps the lake's level to that lip
     * and comes down the ground beyond as the ground falls.
     */
    public static final int OUTLET_SEATS = 73;
    /**
     * Two cells that both leave a wide river's curve meet at their crossing (RiverPieces.widePath). A wide river is
     * drawn as one curve through some of its crossings and only near the others; a cell where that curve leaves the
     * valley's floor draws the old way instead, between the curve's own points for its two crossings, so that it still
     * meets a neighbour that kept the curve. Where the neighbour had left the curve too, both ran out of the valley to
     * the curve's point and back: at -749,-219 on seed 12345 a river eleven blocks wide turned square, thirty blocks
     * up the valley's side from the crossing both ways had been laid through. Where the curve's point stands near the
     * crossing and blocks over it, such a pair now meets at the crossing itself, on the line the two cells share there.
     */
    public static final int VALLEY_MEETS = 74;
    /**
     * A cored geyser's chamber under any of the land's own rock (SurfaceFeatures.columnIsCarvable). The chamber wants a
     * cap of rock over it and took only stone and deepslate for one. Since the caldera's column was given its own rock
     * (CALDERA_ROCK: altered rhyolite from the magma's lens up to the hot ground) every chamber under Yellowstone's
     * basins stood under altered rhyolite and was refused: Old Faithful was not built in any world made since, nor one
     * cored geyser of the four basins. The same held under any volcano's basalt and tuff. A full block of the land's
     * own that holds no fluid and does not fall is a cap now.
     */
    public static final int GEYSER_CAPS = 75;
    /**
     * Yellowstone's plateau clothed by the belts whatever biome another mod brings there (GeologyBiomeSource.foreignOnSite).
     * Terralith's and TerraBlender mods' biomes come into the relief world with the climate's, and one of them (a
     * desert, a canyon, a coloured hot-spring biome of its own) fell over the caldera and its basins, with its own
     * ground and plants over the mod's hot springs. On the plateau a biome of another mod is the belt the ground stands
     * in; vanilla's and the mod's own biomes are kept, and away from the plateau every mod's biome stays.
     */
    public static final int FOREIGN_SITES = 76;
    /**
     * One climate over Yellowstone's swell (ReliefYellowstone.siteTemperature, read by ColumnClimate and the biome
     * source's belt readers): the plateau was picked by the land's shape alone and the climate noise changed across its
     * six kilometres, so one half came out vanilla's warm swamp and the other the snowy belts. Now the whole plateau is
     * conifer forest at a summer of some twelve degrees on its floor, every surface biome there the belt it stands in
     * (vanilla's too), the four thermal basins bare geothermal ground and the wide valley floors meadow, as in the real
     * park. Ground, rivers and lakes are untouched.
     */
    public static final int YELLOWSTONE_CLIMATE = 77;
    /**
     * Hot springs spaced: the springs of neighbouring chunks never looked for each other, and in the crowded basins a
     * later pool was built on an earlier one's crust a block higher, half of each cut into the other. A chunk's spring
     * site, chance and precedence come from the seed now, so of two that would touch only one is built whatever order
     * the chunks come in, and a pool is not laid over one already standing.
     */
    public static final int SPRING_SPACING = 78;
    /**
     * Natural crater lakes on extinct volcanoes: shallows round the shore, rock islets, now and then a small cone of its
     * own in the water, a beach of gravel and black sand, and above the snow line ice and drifted snow rather than one
     * flat white disc. A sleeping shield or caldera gets a shaped crater of its own as the stratovolcano does.
     */
    public static final int CRATER_LAKES = 79;
    /**
     * Grand Prismatic's fan of mats starts where the pool's own coloured rings end, all round: it began at a fixed
     * distance, and where the pool is narrower a band of bare basin floor cut its rings off from the fan.
     */
    public static final int FAN_CLOSES = 80;
    /**
     * A river a large cone was built over runs on through its flank in a gorge (VolcanoGorge): it ran up to the foot and
     * stopped, and came out again on the far side. The gorge follows the river's course and water, with a low bank, a
     * wall steep at its foot and gentler above, a rounded brink, the cone's beds in its walls and gravel on its floor;
     * where the flank stands more than 128 blocks over the water it runs under the cone in a tunnel instead.
     */
    public static final int GORGES = 81;
    /**
     * A river's channel is cut down to its bed however little its gorge allowance is (RiverNetwork.shaveAt), up to
     * forty-eight blocks: where a side river met the main one their allowances were blended, and a ridge of raw ground
     * stood in the channel between their waters with the side river held back behind it.
     */
    public static final int CHANNEL_FLOORS = 82;
    /**
     * Grand Prismatic's fan in the colours of its runoff: orange and brown streaks over white sinter, and the gap round
     * the pool brown, carrying on its outermost ring. The gap was laid yellow and the fan began yellow again past it, so
     * the pool's colours ran from yellow to brown twice, a second ring round the first.
     */
    public static final int FAN_COLOURS = 83;
    /**
     * Cinder cones on a large stratocone's or shield's flanks and a medium shield's (FlankCones): none to four, steep
     * scoria cones with a crater, many breached downhill, the youngest of a live volcano with a short lava tongue.
     */
    public static final int FLANK_CONES = 84;
    /**
     * Stratovolcanoes beside rifts (VolcanoField.riftStrato), as Kilimanjaro, Mount Kenya and Hekla stand: on a rift's
     * shoulder, clear of its floor's crack, lakes and springs, broad at the base with a steeper summit cone, many with a
     * second summit and a line of cinder cones along the rift. A small volcano in a rift's valley follows the rift too.
     */
    public static final int RIFT_STRATO = 85;
    /**
     * Now and then a large stratovolcano on land has lost a flank (SectorCollapse), as Mount St Helens did in 1980: a
     * horseshoe crater open down one side, a young lava dome in it on a live one, and the hummocky deposit of its debris
     * avalanche spread out beyond its foot.
     */
    public static final int SECTOR_COLLAPSE = 86;
    /**
     * A river through a large cone runs in a V valley (VolcanoGorge.valley): its sides rise at some forty degrees all the
     * way to the flank, however deep, read from the river's course over the whole cone, not only the sixty blocks the
     * network is asked over. The gorge's steep walls rose to the flank within those sixty blocks, and deeper than 128 the
     * river ran under the mountain in a tunnel, coming out of a sheer wall; there is no tunnel any more.
     */
    public static final int GORGE_VALLEYS = 87;
    /**
     * A large cone meets the country round it without walls. A river's valley through it takes off only what the cone
     * laid, never the country under it, and runs on to the cone's own top wherever its side stands near it: it ended
     * where its side passed the cone's smooth profile reckoned from the river's water, which on a cone built over high
     * ground lay tens of blocks under its real flank, and stood a step of six blocks along that line. The hills a cone
     * cuts down inside its foot are cut less and less towards the foot, rising back to their own height instead of
     * standing as a cliff round it. And the apron and a lost flank's debris keep a bank down to a lake's shore as they do
     * down to a river's: the lake's own columns were left as they lay, and the deposit beside them stood as a wall.
     */
    public static final int VALLEY_EDGES = 88;
    /**
     * A creek too narrow for a valley of its own (VolcanoGorge.CREEK_HALF) cuts a gully into a large cone's flank instead
     * of running under it: a V some eight blocks deep following the flank's own top, open down to the water near the foot
     * where the flank stands low over it, a dry gully above, the creek rising at its spring where the gully reaches its
     * water. It ran into the foot and came out of it again further down, the flank a wall over its end. And the river's
     * course over the cone is read on a finer grid and between its points along a smooth curve: on the straight lines of
     * the old grid the valley's sides creased into straight seams and small steps.
     */
    public static final int CREEK_GULLIES = 89;
    /**
     * A named mountain's own rock ends in a ragged edge (LandmarkFaces): its steep faces took the mountain's dark rock
     * from one share of its height up, which is one height all round it, and from a kilometre off the dark rock stopped
     * along a ruled line across the faces, the belt's pale beds under it. The edge wanders some thirty blocks up and down
     * now and the rock thins out across it in patches over some sixty, so it comes down a face in tongues and ends in
     * scraps. The far view draws the same edge (LandmarkFaces.mapRock).
     */
    public static final int FACE_EDGES = 90;
    /**
     * The tree, meadow, scree and snow lines follow the ground's own faces (BeltShift): a face turned to the sun (south
     * and south-west) holds its trees, its meadow and its bare ground some twenty-five blocks higher than the line over
     * the country, a shaded face its snow and scree as much lower, an east or west face a little either way; a chute
     * down a face carries the snow lower and a rib between two lets the meadow climb, by up to a dozen blocks; and the
     * lines wander up and down over a few hundred blocks and in patches a couple of dozen across, as real lines do.
     * The faces are read off the ground's broad shape at the chunks' corners (ReliefGround.coarseAt, the same on every
     * thread), so the biomes, the ground rules, the snow, the seasons' line and the far view all draw the one line.
     * Yellowstone's swell keeps its own floor. The lines stood at one height over the climate before, wavering a few
     * blocks: across a mountain's face the scree began along a ruled line. The relief world only.
     */
    public static final int BELT_FACES = 91;
    /**
     * A river's valley floor slopes down to its water over a few blocks (BankProfile): it stood two or three blocks over
     * the water about two blocks out, and the channel's wall, cut only to two blocks over the water, left that height
     * standing as a step all along the river, a trench with a lip a block wide at the water. Past the water's edge the
     * ground now lies back from a lip a block over the water to the valley floor, wider on a broad river; on a bend's
     * inner side wider still, flat and low, a point bar of gravel or sand level with the water, and on its outer side
     * narrow, the cut bank steep as it was. Only dry ground is lowered, never under the water's top block, and never
     * under the highest water of any river or pond within a few blocks of it: the water and every wet column are as
     * they were. Not beside a lake, at the sea, in a gorge, where the water is laid out by design, over a crack's fall,
     * nor in a world whose streams are Streams Reflowing's. The relief world only.
     */
    public static final int RIVER_BANKS = 92;
    /**
     * A river's width varies along its course (ReachWidth): the network lays a river's width once a length and holds
     * the change from one length to the next down hard, so a river ran between two ruled lines for hundreds of blocks.
     * Its edges now swing in and out over a few dozen blocks, a narrower stretch a little deeper and a wider one a
     * little shallower, never under the river's own narrowest and never more than three blocks a side; a stream under
     * a block and a half either side keeps its width, and near another river, a join, a lake's way or a pond, at the
     * sea, over a crack's fall and toward water laid out by design the width is as it was. The bank's lip stands level
     * with the water on some stretches and a block over it on others, and the bank rises from it at once and is wider
     * or narrower along the river, where every straight reach had the same kerb a block high. A bank no longer stands
     * two blocks over the lower pool just under a water step: the river's own length above the step holds it up only
     * near its own water. The water levels, the lakes and every river's course stay as they were. The relief world only.
     */
    public static final int RIVER_REACHES = 93;
    /**
     * A river no longer climbs out of a shallow hollow it runs through (RiverPieces.course and join). Where the lattice
     * floods a hollow too shallow to be drawn as a lake, the river runs on through it, and the water it is held up at
     * from a lake or the sea a few rivers down was held under the hollow's floor for the river running into it, while
     * the river in the hollow itself was held up to the lake: the water went down into the hollow and a couple of
     * blocks up again at the next node, by as much as two. The river into such a hollow is now
     * held up as far as the hollow's own water would stand, so the backwater reaches up past the hollow as it does
     * anywhere else. And a river's way into a lake is held at the lake's level by the lake's own water beside it, as a
     * lake's way out has been since LAKE_WAYS_HELD: the banks of its last points lie in the lake, and read as the lake's
     * bed they let the way down under the lake's water before it came up to it. The lakes, their levels and their
     * masks, the rivers' courses and widths stay as they were. The relief world only.
     */
    public static final int RIVER_HOLDS = 94;
    /**
     * A lake's second way out, laid where another of its members' ways out made the river it joins, is held at the lake's
     * level by the lake's own water beside it, as the lake's own way out has been since LAKE_WAYS_HELD: the banks of its
     * first points lay in the lake and, read as its bed, let the way down a block or two under the lake before the river
     * it joins held it up again. Where that river stands over the lake, the way stands at the river's water end to end.
     * And where one river joins another the banks round the junction no longer fade out: the faded share is laid as one
     * bank both rivers share, from the nearest water's edge up to the valley floor, never under the highest water near,
     * where the channel's cut wall stood, two blocks for every block out, a step of two beside the water. The lakes, their
     * levels and their masks, the rivers' courses and widths, and which columns beside a junction are wet stay as they
     * were. The relief world only.
     */
    public static final int RIVER_JOINS = 95;
    /**
     * A river's steep reach comes down as a waterfall at its top (RiverPieces, FallPlan). Where a stream comes into a deep
     * valley its banks fell with the valley's side and took the water down with them, three quarters of a block for every
     * block: a stair of one-block steps, a curtain of falling water on every second column and nowhere a fall. A run of
     * steep lengths dropping six blocks or more now comes down as a mountain stream's does: a fall at the run's head, more
     * down it at uneven spacing, one to four of the stream's widths apart, of uneven heights (a few high, most low, none
     * over sixteen blocks where the run allows), rather where hard rock crosses the stream, with rapids between them and
     * a lip now narrow, now wide; under each fall a plunge pool is dug. The step stays sharp in the water beside each lip,
     * and the banks beside a lip stand at the upper water, shoulders of rock either side of the fall. The water is only
     * ever lowered. The lakes and their levels, the water at every node, the
     * rivers' courses, and their widths away from the falls stay as they were. The relief world only.
     */
    public static final int RIVER_FALLS = 96;
    /**
     * A river's bank lip is held up by water near it only where that water can reach the bank. The river's own lengths
     * met end to end hold it within a couple of blocks of their own water however steeply they fall (a fall's lip piece
     * still holds it far), and another river's water lying on or past the middle of the bank's own river, a tributary
     * standing over the main at the junction, holds it no more once the column is clear of that water's widest edge.
     * Held at the water of a reach a few blocks upstream, a bank stood two to four blocks over the river beside it, a
     * wall of ground at the water's edge. The water, the rivers' courses and widths, the lakes and the falls stay as they
     * were; only the ground beside the rivers changes. The relief world only.
     */
    public static final int RIVER_LIPS = 97;
    /**
     * A hot spring's pipe is laid together with the pipes of the springs round it (HotSpringSites, NaturalPipe): the next
     * spring's chamber, sealed round with rock, and its pipe's skin no longer close a neighbour's pipe where they cross it,
     * and a neighbour's pipe closed so is laid whole again. In a terrace chain or a pair the sources sit a few blocks apart
     * at about the same depth, and a small spring's pipe ended in rock half way up. The relief world only.
     */
    public static final int SHARED_PIPES = 97;
    /**
     * A river's steep reach comes down as a fall only where the ground under it breaks (RiverPieces, FallBreaks). Since
     * RIVER_FALLS a run of steep lengths dropping six blocks or more came down as falls wherever its water fell fast,
     * whether the ground broke there or ran on down as one even slope: half the tall falls round spawn hung on a plain
     * hillside, the rapids between them slower than the ground, the drop they left gathered into the next fall and the
     * stream cut into a slot of a gorge a dozen to two dozen blocks under the ground. Now the ground the river is laid
     * over is read along the run: a fall is laid only where it drops far over eight blocks and far more steeply than the
     * slope round it, no higher than that drop allows, at the steepest place of the run (in a run that ends at another
     * river, within its last stretch, at the valley's side). A steep run with no break comes down as a cascade, a step of
     * two to two and a half blocks in about every other steep length, with a small pool under it and the river no wider
     * there, never far under the water it had; where it ends at a join, the drop the cascade cannot take stays as a step
     * at the join. A fall's curtain is as wide as the river over it and its plunge pool wider than the curtain. The water is only ever lowered. The lakes and their levels, the water at every
     * node, the rivers' courses, and their widths away from the falls stay as they were. The relief world only.
     */
    public static final int FALL_BREAKS = 98;
    /**
     * Ash beds of past eruptions buried in the country rock (AshBeds): round the relief world's Yellowstone one bed for
     * each of its three caldera eruptions, the oldest deepest, thick by the caldera and thinning out over thousands of
     * blocks, farther downwind; round a large stratovolcano or caldera two or three thinner ones of its own, a few
     * hundred blocks out. Ash bed and welded tuff, laid under the broad lie of the land, so a valley or a cave cuts
     * through them. Only rock is turned: ore, caves, water and soil stay as they were. The relief world only. (99 and 100
     * are held for other branches' changes.)
     */
    public static final int ASH_BEDS = 101;
    /**
     * A data pack's own overworld ground (OverworldSurfaceRule) is laid only on the biomes that are neither vanilla's nor
     * the mod's: the pack's own. Handed every column the mod's own rules left, it painted vanilla's biomes too, and under
     * William Wythers' Expanded Ecosphere it emptied a river's dry banks down to the rock, two and three dozen blocks,
     * the water standing between two walls. Vanilla's biomes and the mod's take the mod's copy of vanilla's rule again;
     * a world without such a pack is as it was. The relief and tall worlds (round 340).
     */
    public static final int FOREIGN_GROUND_OWN = 102;
    /**
     * The open sea's continentalness stops a little short of vanilla's border with the mushroom fields (ReliefGround):
     * the abyss read exactly -1.05, the border itself, a tie between the deep oceans and the mushroom fields that vanilla's
     * climate table gave to the mushroom fields wherever the water is lukewarm or warm, two fifths of the open sea with
     * no kelp, no seagrass, no coral and no fish. It now reads -1.02, as the tall world's deep sea has long done, and the
     * slope lerps up from there: the warm abyss is a deep lukewarm or a warm ocean. Only the sea's biomes change, not its
     * ground. The relief world only (round 351; 99 and 100 stay held for the other branches).
     */
    public static final int SEA_BIOMES = 103;
    /**
     * A structure that belongs under the ground ({@code fts_geology:kept_under_ground}: the trial chambers) is not built
     * where any of its pieces reaches up to the sea's floor (GeologyChunkGenerator): it starts at a fixed depth, and the
     * relief world's open sea is deeper than that, so its corridors stood bare in the water on the sea floor. The start is
     * taken away whole, read off the ground's own function alone. The mod's world types (round 351).
     */
    public static final int SEA_STRUCTURES = 104;
    /**
     * Alex's Caves' own cave biomes (the magnetic caves, the primordial caves, the toxic caves, the abyssal chasm, the
     * forlorn hollows, the candy cavity) under the mod's world types, where that mod is installed (AlexsCavesBiomes): it
     * lays them through the climate's source, which the mod's source wraps, and only told the world's seed and its biomes
     * does that source answer with them. Left untold it answered nothing at all where one would lie, and a hole in the
     * biomes was filled from round it. They lie under the ground only, by Alex's Caves' own depth; a world without that
     * mod is as it was (round 352).
     */
    public static final int MOD_CAVE_BIOMES = 105;
    /**
     * Half steps on the relief world's slopes (SurfaceSlabs): where a column's ground lies exactly one block under a
     * four-neighbour's, a bottom slab of its own surface (rock, the sand slab over sand, the grass slab over grass and dirt,
     * half a block of snow where it lies), so a slope that climbed in whole blocks can be walked without a jump. Laid in
     * the top layer step, after the trees and plants, the heights read off the terrain's function, never out of another
     * chunk; not in a chunk a structure reaches into, nor under water. With them, the scree at the cliffs' feet and the
     * mountains' boulders, laid in the fill (Scree) (round 367).
     */
    public static final int SURFACE_SLABS = 106;
    /**
     * A river channel takes the climate's own river biome where the climate's source offers a river biome of another mod
     * (Climate Rivers' cold, lukewarm and warm rivers, with vanilla's frozen river among them): the climate is asked at
     * the channel as at a valley, its temperature cooled for the height of the river's water as the belts are. Every
     * channel was vanilla's one river before, and the other rivers never showed. A world without such a mod is as it was.
     * The relief world only (round 370).
     */
    public static final int CLIMATE_RIVERS = 107;
    /**
     * A big lake of the relief world takes a lake biome of its own, over its water and the quart columns round it on its
     * shore, one for the whole lake (LakeBiomes): frozen, cold, temperate or warm by the climate at its middle cooled for
     * the height of its water, a salt lake where it is held under its brim in an arid basin, a volcanic lake in hot
     * ground, and a dead volcano's crater lake the volcanic or the frozen lake (VolcanoGround). Small lakes and ponds keep
     * the land's biome; every lake took it before (round 375).
     */
    public static final int LAKE_BIOMES = 108;
    /**
     * Volcanic necks and their dikes on the dry plains (VolcanicNecks, NeckShape): where an old volcano's cone has worn
     * away, the columnar basalt that set in its pipe stands on as a tower with scree round its foot, and the dikes run out
     * from it: three long ones and a few short, a few hundred blocks long, each a line of segments stepping a little
     * aside and bowing gently, a worn wall over a talus or a low rounded ridge, standing, fallen to rubble or buried
     * in turn, and cut through by the valleys and the rivers. Sited from the seed in dry, low, level country clear of the water, the rifts and the large
     * volcanoes, asked of the generator's functions alone; a structure is not started on a neck. The relief world only
     * (round 378).
     */
    public static final int DIKES = 109;
    /**
     * Small composite volcanoes stand in seeded slots (CompositeSlots): one slot point in each cell 1536 blocks across,
     * used on a die that grows with the ground's heat, and no more than three kept within one basin 2500 blocks across;
     * the hot chunk's own die no longer builds one. An arc or a rift then has a few cones kilometres apart instead of
     * several in every square kilometre. A small or medium cone's skin, where it used to be grass, follows how alive
     * it is, the climate at its foot and the hot ground under it (ConeSkin): scoria on a live one, sinter in a basin, sand
     * and coarse dirt in the dry country (round 382).
     */
    public static final int VOLC_FIELDS = 110;
    /**
     * A geothermal basin's slopes die too (GeothermalBasin): a column too steep for the floor's white flat, a bank, a
     * slope's break or a ridge's crest, is laid with a slope's own ground, sinter crust, coarse dirt and gravel, where it
     * was soil; and a trunk whose foot most of the painted ground round it in its chunk has reached stands on crust. Left
     * as grass, those columns followed the contours, and the trees on them stood green in long bands across a dead field.
     * A rift crack's ground is laid as before (round 384).
     */
    public static final int HOT_SLOPES = 111;
    /**
     * Lone mountains off the belts (ReliefMassifs): here and there on a continent's quiet ground, near the front of a
     * belt, a transform fault or a worn old belt, a fault-block massif stands up alone out of the plain, as Uludag does
     * over the plain of Bursa: long, one face steep (its fault), the back tilted and gentle, a broad crest and gullies
     * down its flanks. Laid into the broad shape before the valleys, so the rivers run round and off it. The relief
     * world only (round 385).
     */
    public static final int LONE_MASSIFS = 112;
    /**
     * A range's layers paler and fewer (Lithology, LithologyRule): a fold belt's beds twenty-four blocks rather than
     * sixteen; a foreland's beds eight rather than five, with a thin band of sandstone, red beds or calcite half as often;
     * and red beds laid as plain terracotta rather than red. A range's flank read as painted in red and yellow stripes
     * every few blocks. Which rock lies where in the core, and the land itself, stay as they were. (Round 394.)
     */
    public static final int PALE_BELTS = 113;
    /**
     * Rock settings meet at a contact, not in pods (Lithology): where a setting gives way to the next, the two no longer
     * interfinger in blobs eight blocks across, which put shale in the middle of a rift's gneiss and slate in a
     * platform's beds. A lava pile, a foreland's beds or a prism lies over the rock beyond it, thinning outwards, with a
     * sharp base; a shear zone and a rift's border are a steep fault; a rift's shoulder sheds its cover towards the rift.
     * A fold belt's front is a thrust: slate over the foreland's shale, schist further in, gneiss in the core, and under
     * the thrust the foreland's beds go on. A granite body under a range cooks a shell of higher grade round it, and the
     * contacts no longer wander a block at a time. The relief and tall worlds.
     */
    public static final int ROCK_CONTACTS = 114;
    /**
     * A beach is the low ground by the water (GeologyBiomeSource): the climate reads its coast off the ground's height,
     * and on a flat shore at the sea's own level a few blocks up or down put the ground in and out of the coast's band.
     * The lowest strip, at the water, was the climate's sea standing dry and so given the land inland of it, a beach
     * above it, and the land again above that: bands of grass, podzol and forest running along the sand (a player's
     * Terralith world, round 400), and rings of sand round any hollow at sea level far from the sea. Low dry ground
     * within a few blocks of water at the sea's level is the beach the climate lays beside it; a beach with no such water
     * near is the land round it. The relief world only.
     */
    public static final int SHORE_BANDS = 115;
    /**
     * A quiet coast, inside a plate and away from any boundary's or plume's grip, has a wide beach
     * ({@link com.jeladastudios.ftsgeology.worldgen.relief.Beaches}): its ground comes down to the sea and on under it in
     * a gentle strip, a curve laid over the ground's own height, and its sand lies twenty to sixty blocks back from the
     * open sea with shingle here and there at the water. Before, the climate laid its beach only where its own coast band
     * fell, on one quiet shore in nine, and grass ran down to the water on the rest. An active margin's coast is as it
     * was. The relief world only.
     */
    public static final int WIDE_BEACHES = 116;
    /**
     * The game's cave carver leaves the top {@value com.jeladastudios.ftsgeology.worldgen.relief.ReliefChunkGenerator#SAND_ROOF}
     * blocks of dry sand whole (ReliefChunkGenerator.carve): a tunnel running just under a desert took the sand from over
     * itself in places, and left winding pits a few blocks wide and deep all over the flat, one every eight or nine
     * chunks. Its canyons open as before. The relief world only.
     */
    public static final int SAND_ROOFS = 117;
    /**
     * About a third of every desert is a sand sea ({@link com.jeladastudios.ftsgeology.worldgen.relief.Dunes}): single
     * crescents where the sand is thin, crests across the wind where it is thick and long ridges along the wind where two
     * winds take turns, laid over the finished ground of the chunks and of the far view, all sand to their foot. They thin
     * out to nothing before the desert's edge, water, a steep hill, a salt pan and a volcano. The ground the rivers are
     * traced on and the biomes are read off is as it was. No sinkhole opens under one. The relief world only.
     */
    public static final int DESERT_DUNES = 118;
    /**
     * The relief world's climate its own (ClimateZones, WindRain): warm to the south and cold to the north in slow zones,
     * wet where the prevailing wind comes in off the sea and climbs, dry behind the ranges and deep in a continent, with
     * vanilla's temperature and humidity noises breaking the zones up. Before, those two noises were the climate alone,
     * and knew neither the ground nor each other. The biomes, the snow and tree lines, the salt and the seasons' lines
     * read it; the ground, the lakes and the rivers go on reading the noises. The relief world only.
     */
    public static final int OWN_CLIMATE = 119;
    /**
     * A river ends in the sea, or in a water of a sensible size (DrainageLattice.ponds): a hollow of a coastal plain
     * whose floor lies a few blocks under the sea's level read as the sea, and two rivers in three round some coasts
     * ended in a pond of their own a hundred blocks short of the waves. Such a pond is crossed, and the river goes on to
     * the open water. The relief world only.
     */
    public static final int SEA_MOUTHS = 121;
    /**
     * Salt lies on a closed basin's floor only where the biome there is a dry country's
     * ({@link com.jeladastudios.ftsgeology.worldgen.relief.SaltPans}): the climate's hottest band counts as dry whatever its
     * humidity, and mangrove swamps grow in it, so a swamp's mud lay under a crust of salt. The lake of such a basin is
     * no salt lake either. The far view draws the salt too. The relief world only.
     */
    public static final int DRY_SALT = 121;
    /**
     * Big trees stand here and there ({@link com.jeladastudios.ftsgeology.worldgen.tree.BigTrees}): cedars on limestone
     * mountains, sequoia groves, planes along the rivers, stone pines by warm coasts and baobabs in the savanna. The trees
     * that turn in autumn stand together in few, wide forests with a biome of their own
     * ({@link com.jeladastudios.ftsgeology.worldgen.tree.WoodStands}): larches down a sunny mountain side, aspens and maples
     * in the hills. Laid before the game's own trees, by the seed alone, each chunk its own columns. The relief world only.
     */
    public static final int BIG_TREES = 122;
    /**
     * Rivers wander: every river's line is moved into bends the size of its own width as far as its valley leaves it room
     * ({@link com.jeladastudios.ftsgeology.hydrology.RiverSwing}), its width changes along it, and it has gravel bars,
     * islets, stones and reeds. The relief world only, and not where Streams draws the streams.
     */
    public static final int LOOSE_RIVERS = 123;
    /**
     * Rivers go round the large volcanoes ({@link com.jeladastudios.ftsgeology.volcano.ConeGround}): a stratovolcano's or
     * a shield's cone is part of the ground the drainage is traced on, so a river bends round its foot and none is cut
     * through it any more; so is the strip a large fissure's line of vents runs in. The volcanoes' sites are chosen
     * before the rivers, from the ground alone. A small volcano, sited after them, is seated beside a river that is in
     * its way (SurfaceFeatures.slotSeat). The relief world only.
     */
    public static final int CONE_RIVERS = 124;
    /**
     * The ground meets the structures on it as each asks ({@link com.jeladastudios.ftsgeology.worldgen.relief.StructureGround}):
     * banked up under a village's houses on the low side of a slope and cut back from them on the high side, and the rock
     * taken out round an ancient city. The relief world's generator had no density for the game's own rule to work on, and
     * left it all out. And the sea's clean-up of hanging ore leaves another mod's structures standing in the water whole.
     * No lava lake is laid on the ground beside a structure ({@link com.jeladastudios.ftsgeology.worldgen.relief.LakesOffStructures}).
     * The relief world only.
     */
    public static final int STRUCTURE_GROUND = 125;
    /**
     * A snow-free volcano is free of snow up to each chunk's edge too ({@link com.jeladastudios.ftsgeology.worldgen.SnowCover}):
     * a chunk paints the volcano's biome over its own ground only, and by an edge the game asks the next chunk, which may
     * not have painted its own yet. Dashes of snow were left along the chunks' edges. The relief world only.
     */
    public static final int EDGE_THAW = 126;
    /**
     * Three small faults on and round the volcanoes put right. A river has at most one bore under its first columns, not
     * from a bore under each of the seven to nine columns beside it ({@link com.jeladastudios.ftsgeology.worldgen.RiverWater});
     * a column with deep water beside it is no lone pillar for a volcano to cut down, which left a shaft of air under the
     * stream ({@link com.jeladastudios.ftsgeology.volcano.VolcanoBuilder}); and the soil no longer takes the next chunk,
     * whose flank is not built yet, for a drop, which bared a line of earth along the chunks' edges
     * ({@link com.jeladastudios.ftsgeology.worldgen.SoilProfile}). The relief world only.
     */
    public static final int CLEAN_FLANKS = 127;
    /**
     * The owner's findings of round 420. On the volcanoes: the old lava down their flanks runs in narrow flows of dark
     * rock with levees and rounded ends ({@link com.jeladastudios.ftsgeology.volcano.OldFlows}) in place of the broad
     * strips, and the flanks of the large cones and shields have half steps by the mountain's own height
     * ({@link com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs}).
     */
    public static final int OWNER_420 = 128;
    /**
     * The woods have a floor ({@link com.jeladastudios.ftsgeology.worldgen.tree.ForestFloor}): fallen logs, stumps and mossy
     * stones, litter in podzol and bare earth, moss and ferns, by the kind of wood and how damp it is; and half steps on
     * the slopes where the litter lies ({@link com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs}). The relief
     * world only.
     */
    public static final int FOREST_FLOOR = 129;
    /**
     * The geothermal ground lies in separate fields ({@link com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields}),
     * two to five hundred blocks across with ordinary country between them: one floor of sinter and mud covered the whole
     * of an arc, and ran unbroken along a rift's crack. The floor, the dead trees, the acid ground, the fumaroles, the
     * basin's biome and most of the springs and geysers go by them. Yellowstone keeps its basins. The relief world only.
     */
    public static final int THERMAL_FIELDS = 130;
    /**
     * A creek comes into a lake at the lake's water (RiverPieces, RiverNetwork). A river's course ends at the edge of the
     * lake's cells, often well out in the lake, and the banks of its last lengths were read as the lake's floor: the water
     * was let down to that floor, ten blocks and more under the lake, and stood in a pit beside it with the lake's edge
     * built up as a wall between the two. A creek, a river no wider than four blocks where it comes down steeply, is now
     * held at the lake's water by the lake; it digs no plunge pool under its falls, its water two blocks deep there and
     * on its way into the lake; and in the lake it wets the shore's shelf, where it dug a trench down to the lake's bed.
     * Wider rivers, the lakes and their levels, and the rivers' courses stay as they were. The relief world only.
     */
    public static final int CREEK_MOUTHS = 131;
    /**
     * The half steps on a large shield's flank come up to its crater's own wall
     * ({@link com.jeladastudios.ftsgeology.volcano.DormantCrater#stepped}): they began past a third of the crater's radius
     * outside it, and a ring of whole blocks was left round it. The relief world only.
     */
    public static final int CRATER_STEPS = 132;
    /**
     * A large volcano's flank rises from the ground's own height to a fraction of a block, and a shield's level summit
     * reaches round its lava lake or drained pit. The lake's lobes ran out past the summit over the falling flank, held
     * there by a thin wall up to nine blocks high; the summit now follows them, and the flank falls away from its edge.
     * And the flank was laid on the ground rounded to a whole block, so every block the old ground climbed ran over it as
     * a line of whole steps ({@link com.jeladastudios.ftsgeology.volcano.VolcanoEdifice}). The relief world only, but for
     * the shields' summits, which are the same everywhere.
     */
    public static final int SMOOTH_FLANKS = 133;
    /**
     * Every wider river comes into a lake at the lake's water too, as a creek does since {@link #CREEK_MOUTHS}
     * (RiverPieces, RiverNetwork). Its last banks were read as the lake's floor as well: it stood in a pit blocks under the
     * lake with the lake's edge a wall over it. Its bed runs in as deep as it is at the shore and comes up from there to
     * the lake's floor, where it dug a trench as far as its course went on under the lake. The rivers out of a lake, the
     * lakes and their levels, and the rivers' courses stay as they were. The relief world only.
     */
    public static final int WIDE_MOUTHS = 134;
    /**
     * The slopes' half steps come into the chunks a structure stands in, and up to its buildings and streets
     * ({@link com.jeladastudios.ftsgeology.worldgen.relief.BuiltColumns}), by the ground as it was laid round them. A chunk
     * any structure on the surface reached into took none, and a village or a temple stood in squares of whole blocks. The
     * scree, the boulders and the woods' floor still keep out of such chunks. The relief world only.
     */
    public static final int STRUCTURE_STEPS = 135;
    /**
     * More grows in the water, on the banks and over the plains ({@link com.jeladastudios.ftsgeology.worldgen.plants.WildPlants}):
     * seagrass on the beds of the slow rivers, reeds, bushes and long grass in clumps along the low banks, and on the
     * plains drifts of tall grass, fields of flowers and low bushes, by fields of several sizes from the seed, so that a
     * plain is not the same grass for thousands of blocks. The lakes have weed, reeds and lilies, the gravel rivers' bars
     * patches of turf and low willows, the frozen seas a little weed near their coasts. The sea's coral, kelp and seagrass
     * keep off the dark floor of the deep. The relief world only.
     */
    public static final int WILD_PLANTS = 136;
    /**
     * The skirts and lower flanks of the large stratovolcanoes and shields belong to their country (volcano.SkirtCover,
     * ApronEdifice.skirtRise): banded clay and red sand in the badlands, sand in the desert, podzol, gravel and earth in
     * the cold, running into one another over some tens of blocks; the skirt thins to nothing to a fraction of a block,
     * where it ended in a step, and half steps follow it; the old surface under the mountain is rock, with a baked
     * contact. Terracotta takes half steps of its own, in the badlands as on the skirts (SurfaceSlabs).
     */
    public static final int VOLCANO_SKIRTS = 137;
    /**
     * Oxbow lakes beside the gentle, winding rivers of the lowlands (hydrology.Oxbow): a bend the river has left, a crescent
     * of still water at the river's own level with silt at both its ends, some of them half filled, some a dry hollow in
     * the meadow. Rare; the rivers themselves are as they were. The relief world only.
     */
    public static final int OXBOWS = 138;
    /** What a world made now gets. */
    /** A river's bed drawn level is laid level, a whole number of blocks deep or not, with no pits or bumps a block wide in it. */
    public static final int LEVEL_BEDS = 139;
    /**
     * The borders of the ground's own biomes wander across the country as a climate's do, the alluvial plain's first, and
     * the plain's inside has the climate's own country in it away from its river; swamps lie on low, level, wet ground.
     */
    public static final int LOOSE_BORDERS = 139;
    /** No ravine opens under a lake, a river or a village. */
    public static final int WHOLE_WATERS = 139;
    /**
     * Waters that hold together and can be left: a lake keeps its level to its narrows, no small river runs beside a rift's
     * lake, a lake between ranges ends at a sill, and the first step out of still water is half a block.
     */
    public static final int EASY_WATERS = 139;
    /** A rift's floor wears its climate, and an ocean monument stands on the sea's floor and not on pillars. */
    public static final int CLIMATE_RIFTS = 139;
    /** Coarse rock lies deep: a rift's dikes are fine-grained near the ground, and no loose pods of other settings' rock. */
    public static final int ROCKS_IN_PLACE = 139;

    /**
     * The plain a filled hollow makes ends in bays and capes and not along the straight rows of the nodes it was filled on
     * (relief.FillEdges), and so does the shore of a lake against it; the rivers and the lakes' levels are as they were. The
     * relief world only.
     */
    public static final int FILL_EDGES = 140;
    /**
     * A basin's water is the few lakes it really is (RiverPieces.settle): films and scraps beside them are ground, what
     * runs from one to the next is a river with bends and banks, each lake a river comes into has a way out, and a river
     * opens like a funnel where it meets one. The lattice, its levels and the rivers outside the lakes are as they were.
     * The relief world only.
     */
    public static final int JOINED_LAKES = 140;
    /**
     * Springs and vents that fit where they are: a pool, a small geyser or a geyser's flat stands on ground that is level
     * under all of it, moved a little or made smaller for it, or is not there; the ground that falls away round a pool is
     * made up in steps of its own crust; and a steam vent has its column to itself (HotSpringSites.fitted, SteamVents).
     */
    public static final int FITTED_SPRINGS = 140;
    /**
     * A lake stands no higher than the land round it holds: a part of a lake filled up to the ridge between it and the rest
     * is filled only as far as the lowest place in its own rim, and where the ground beside a lake still lies under its
     * water a bank of ordinary ground falls away gently from the shore, not a wall a block thick. The relief world only.
     */
    public static final int HELD_SHORES = 140;
    /**
     * A river through a snowy country is a frozen river by its biome, so its banks lie under the snow the land round them
     * does; its water stays open (GeologyBiomeSource.snowedRiver). The relief world only.
     */
    public static final int SNOWED_BANKS = 140;
    /** An islet in a river is two blocks wide at least where it stands out of the water (RiverBed.lay); narrower, it is a shoal. */
    public static final int BROAD_ISLETS = 140;
    /** The shore beside a step of one block in a river stands as high as the water falling down it (RiverWater.shoulders). */
    public static final int STEP_CORNERS = 140;
    /**
     * A larch stands as a conifer does: its boughs in whorls, a skirt of needles to each, narrowing evenly to a leafy tip
     * (TreeShape.larchTiered). Its boughs were laid one by one round the stem, each of a length of its own.
     */
    public static final int TIERED_LARCH = 140;
    /**
     * The folded beds of a mountain belt differ in thickness, thin out and end, finger into each other at their edges and
     * are shifted by small faults (FoldBeds). They were slices all of one thickness between smooth curves.
     */
    public static final int NATURAL_BEDS = 140;
    /**
     * With Dynamic Trees the forests on a large volcano stand on the volcano: the height map that mod plants by is brought
     * up to the cone once the cone is laid (RaisedGround). Without that mod no block is different.
     */
    public static final int RAISED_FORESTS = 140;
    /**
     * A large volcano laid in one chunk leaves the crowns of the trees on the next one's finished slope alone where they
     * lean over the edge (VolcanoEdifice.clearCover).
     */
    public static final int STANDING_CROWNS = 140;
    /**
     * Under the water a river's bed and a lake's are one ground (hydrology.MeetingBeds): toward a lake the river's bed goes
     * over into the round bed of its mouth, which runs on under the lake till the lake's floor is the deeper, and along a
     * river wide enough for it the bed slopes up to the water's edge. The water, its level and its banks are as they were.
     * The relief world only.
     */
    public static final int MEETING_BEDS = 140;
    /**
     * A river comes to the lake it runs into at the lake's own level (hydrology.LevelMouths): it comes down to it further up,
     * in its own channel, a block at a time. Before, the last of its fall stood in the open mouth. Which way the rivers run,
     * the lakes and their shores are as they were. The relief world only.
     */
    public static final int LEVEL_MOUTHS = 140;
    /**
     * A giant hot pool and an old explosion crater give way only to a structure of another mod that can stand in the biome
     * where it is planned (ExplosionCraters.structureNear). Before, every place of every structure set's grid counted.
     */
    public static final int FITTING_STRUCTURES = 140;
    /**
     * Snow comes down to the warm ground the running world lays in it by layers over some blocks, and the ground under
     * that crust is earth and no snow (SnowBelt). Before, the snow stood round it in a wall nearly a block high. And the
     * snow on a volcano ends in a frayed edge, not on a ruled line (SnowCover.volcanoLine).
     */
    public static final int SNOW_BELTS = 140;
    /**
     * Whether a river runs through snowy country (SNOWED_BANKS) is asked of the land as it stands in the end, with
     * Yellowstone's own climate and the larch woods over the belts' (GeologyBiomeSource.snowedRiver). Before, a river ran
     * frozen blue with white banks through green forest where the climate those are laid over was a snowy one.
     */
    public static final int SITED_RIVERS = 141;

    public static final int CURRENT = 141;
    /**
     * Numbers under {@link #CURRENT} that this jar does not have: held for a change still to come (52, the strata; 60,
     * the volcanoes kept off the rivers; 99, 100 and 120, changes made on other branches). A world made now records them as
     * missing, so it never takes that change up when a later jar brings it under its number.
     */
    static final int[] ABSENT = {52, 60, 99, 100, 120};

    private static final String DATA = "fts_geology_worldgen";
    private static volatile int revision = CURRENT;
    /** The numbers under its revision the running world was made without (see {@link #ABSENT}); empty for older worlds. */
    private static volatile int[] without = ABSENT.clone();
    /**
     * Which changes the running world has, by number, worked out once whenever the revision is set: {@link #has} is asked
     * for every block the rock is chosen for, and walking the missing numbers each time took some fifteen per cent of the
     * generator's time under a pre-generator (round 260).
     */
    private static volatile boolean[] table = tableOf(CURRENT, ABSENT);

    /**
     * The table for a revision, no longer than this jar's own: a stamp corrupt or written by a much later jar (a
     * revision of a billion, or the int's top, whose length overflowed below nought) made a table too big to hold or
     * one of negative length, and the world failed to load. A number past the table is asked the old way in {@link #has}.
     */
    static boolean[] tableOf(int r, int[] missing) {
        boolean[] t = new boolean[Math.min(Math.max(0, r), CURRENT) + 1];
        java.util.Arrays.fill(t, true);
        for (int n : missing) if (n >= 0 && n < t.length) t[n] = false;
        return t;
    }

    private static void set(int r, int[] missing) {
        revision = r;
        without = missing;
        table = tableOf(r, missing);
    }

    /** Whether the world running is made with this change. */
    public static boolean has(int change) {
        boolean[] t = table;
        if (change >= 0 && change < t.length) return t[change];
        // Past this jar's numbers (a stamp from a later jar): under the world's revision and not left out of it.
        if (change < 0 || change > revision) return false;
        for (int n : without) if (n == change) return false;
        return true;
    }

    public static int revision() {
        return revision;
    }

    /** For the unit tests: the revision a world in them is made with, so frozen numbers stay a revision's own. */
    public static void setForTests(int r) {
        set(r, ABSENT.clone());
    }

    /** For the unit tests: a world's stamp as read from its file. */
    static void setForTests(int r, int[] missing) {
        set(r, missing.clone());
    }

    static final class Stamp extends SavedData {
        int revision;
        /** Whose rivers the world has ({@link RiverSystem}): absent in worlds made before it, which are the mod's. */
        RiverSystem.Kind rivers = RiverSystem.Kind.OURS;
        /** Numbers under its revision the world was made without; not written when there are none. */
        int[] without = new int[0];

        static Stamp load(CompoundTag tag) {
            Stamp s = new Stamp();
            s.revision = tag.getInt("revision");
            s.rivers = riversOf(tag);
            s.without = tag.getIntArray("without");
            return s;
        }

        @Override
        public CompoundTag save(CompoundTag tag) {
            tag.putInt("revision", revision);
            tag.putString("rivers", rivers.name());
            if (without.length > 0) tag.putIntArray("without", without);
            return tag;
        }
    }

    private static RiverSystem.Kind riversOf(CompoundTag tag) {
        try {
            return tag.contains("rivers") ? RiverSystem.Kind.valueOf(tag.getString("rivers")) : RiverSystem.Kind.OURS;
        } catch (IllegalArgumentException e) {
            return RiverSystem.Kind.OURS;
        }
    }

    /** The map of a relief world not made yet (TerrainContext.openPreview): what a world made now gets, and no word of it. */
    static void openPreview() {
        set(CURRENT, ABSENT.clone());
        RiverSystem.set(RiverSystem.forPreview());
    }

    /** Before the levels are made: from TerrainContext, with the rest of what the terrain needs to know. */
    static void open(MinecraftServer server) {
        if (!server.getWorldData().overworldData().isInitialized()) {
            set(CURRENT, ABSENT.clone());
            RiverSystem.set(RiverSystem.forNewWorld(TerrainContext.isRelief(server)));
            GeysersMod.LOGGER.info("A new world, made with worldgen revision {} and {} rivers", revision,
                    switch (RiverSystem.current()) {
                        case STREAMS -> "Streams Reflowing's";
                        case DYNAMIC_WATERS -> "Dynamic Waters'";
                        default -> "the mod's own";
                    });
            return;
        }
        int r = 0;
        int[] missing = new int[0];
        RiverSystem.Kind rivers = RiverSystem.Kind.OURS;
        unread = false;
        File file = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(DATA + ".dat").toFile();
        if (file.isFile()) {
            // A file held a moment by something else (a sync program, a backup) is tried again before it is given up on.
            Exception failed = null;
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    CompoundTag data = NbtIo.readCompressed(file).getCompound("data");
                    r = data.getInt("revision");
                    missing = data.getIntArray("without");
                    rivers = riversOf(data);
                    failed = null;
                    break;
                } catch (Exception e) {
                    failed = e;
                    try {
                        Thread.sleep(250);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            if (failed != null) {
                // Not written over: read as a world made before every change, the new chunks would seam with the old,
                // and saving the stamp as such would make that for good. A copy is kept beside it all the same.
                unread = true;
                File copy = new File(file.getPath() + ".unreadable");
                try {
                    java.nio.file.Files.copy(file.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (java.io.IOException ignored) {
                    // The copy is only a spare.
                }
                GeysersMod.LOGGER.error("Could not read {} ({}): this session generates new chunks as in a world made before "
                        + "any of the terrain's later changes, which seams with the world's own; the file is left as it was "
                        + "(a copy is at {}). Stop the server and put back a readable copy of it.", file, failed.toString(), copy);
            }
        }
        set(r, missing);
        RiverSystem.set(rivers);
        if (!unread) warnIfAhead(r, missing);
    }

    /**
     * The numbers a world was made with that this jar does not have: those of {@link #ABSENT} at or under the world's
     * revision that the world's stamp does not list as missing. A world made with a later development jar (one that
     * carried a change under a number this jar only holds) and opened with this one gets new chunks without that change,
     * so they seam with the old ones. Empty for every world this jar or an earlier one made.
     */
    static int[] heldButMadeWith(int worldRevision, int[] worldWithout) {
        return java.util.Arrays.stream(ABSENT)
                .filter(n -> n <= worldRevision && java.util.Arrays.stream(worldWithout).noneMatch(m -> m == n))
                .toArray();
    }

    /**
     * Once, as an existing world opens: a word in the log when the world was made by a jar that had changes this one
     * lacks, either under a number this jar only holds or past its own revision. Nothing for a new world or an older one.
     */
    private static void warnIfAhead(int worldRevision, int[] worldWithout) {
        int[] lacking = heldButMadeWith(worldRevision, worldWithout);
        if (worldRevision > CURRENT) {
            GeysersMod.LOGGER.warn("This world was made with worldgen revision {}, later than this version's {}: new chunks "
                    + "are generated without the later changes and may not match the old ones at the seams. Open it with "
                    + "the version that made it, or a later one.", worldRevision, CURRENT);
        } else if (lacking.length > 0) {
            GeysersMod.LOGGER.warn("This world was made with worldgen changes {} that this version does not have (it was "
                    + "made with a development build): new chunks are generated without them and may not match the old "
                    + "ones at the seams. Open it with the build that made it, or a later one.",
                    java.util.Arrays.toString(lacking));
        }
    }

    /** Whether the world's stamp was there and could not be read: then it is not written over. */
    private static boolean unread;

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) return;
        level.getDataStorage().computeIfAbsent(Stamp::load, () -> {
            Stamp s = new Stamp();
            s.revision = revision;
            s.rivers = RiverSystem.current();
            s.without = without.clone();
            if (!unread) s.setDirty();
            return s;
        }, DATA);
    }
}
