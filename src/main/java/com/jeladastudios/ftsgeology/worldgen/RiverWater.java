// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.fluid.RiverWaterFluid;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.relief.WaterFloor;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyChunkGenerator;
import com.jeladastudios.ftsgeology.worldgen.terrain.GeologyWorld;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * The water standing in the rivers above the sea. {@link RiverNetwork} traces them down the raw ground and the
 * offset cuts their channels; this fills what the channel holds.
 *
 * <p>The water is {@code fts_geology:river_water}, which never moves. That is what lets the surface come down the
 * valley continuously instead of in flat pools: a column takes water wherever the channel's floor lies under the
 * surface the trace gives it, and nothing has to be proved about its neighbours.</p>
 */
public final class RiverWater {

    private RiverWater() {}

    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /**
     * How far over the traced surface the real floor of a channel may come out before the column is given up on.
     *
     * <p>The trace reads a two-dimensional ground -- the offset with no three-dimensional noise on it -- and the
     * chunk is then built with that noise added, so the floor the generator actually lays wanders a block or two
     * either side of what the trace predicted. Where it came out over the water the old rule simply dropped the
     * column, and a dry island was left standing in the river. Those islands are what grew the grass, the flowers
     * and the melons a player found in the middle of a river: vanilla planted them at the vegetation step, quite
     * correctly, on ground we had left dry. Inside the channel the floor is ours to set, so it is shaved instead.
     */
    private static final int LEVEL_SHAVE = 4;

    /**
     * How deep a spring's bore runs under the bed it rises through, and how much of it may be cut short.
     *
     * <p>The bore still stops at the first block under it that is not solid, so a spring never opens into a cave;
     * asking for more only means it gets as much of what it asked for as the rock under it will give.</p>
     */
    private static final int SPRING_DEEP = 40, SPRING_VARY = 24, SPRING_LEAST = 5;
    /** How deep a hollow under a channel's floor is stopped up. */
    private static final int PLUG_DEEP = 12;
    /** The highest step down whose face is hung with falling water, in blocks. */
    private static final int CURTAIN_MAX = 16;
    /** Curtains four blocks high or more: a river's fall (RIVER_FALLS), a lake's, a crack's; for the log only. */
    private static final LongAdder FALL_CURTAINS = new LongAdder();
    /** The blocks at the top of the sea in a river's mouth that are the river's water. */
    private static final int MOUTH_TOP = 3;
    /** How far under the water ground in a river's mouth may stand and still be dug to the drawn floor (MOUTH_BEDS). */
    private static final int MOUTH_RIDGE = 3;
    /** How far under a low river's drawn floor a hollow of the sea's own ground may lie and still be brought up to it (LEVEL_BEDS). */
    private static final int LOW_FILL = 2;
    /** How far the ground at the side of a low river's channel is brought up to the floor beside it, blocks (LEVEL_BEDS). */
    private static final int SIDE_FILL = 4;
    /**
     * How far a lake's shore may be taken down to its water, in blocks at the normal world's layout. The lake's
     * extent is worked out on the raw ground; the chunk is built with the noise on top, which left the edge of a
     * lake a block or two over its water in a dry strip -- the last two blocks between a stream and the lake it runs
     * into.
     */
    private static final int LAKE_LEVEL = 2;
    /** How far under a lake's water its shore is taken down to. */
    public static final int LAKE_SHELF = 2;
    /** How far a river beside a lake may run below the lake's water before no falling water is hung from the lake down to it. */
    private static final int LAKE_WALL = 2;

    /** Lake floor columns taken down to a block over their lowest neighbour. */
    private static final LongAdder EASED = new LongAdder();
    /** Channel floors under the water dug down to the drawn floor ({@link WorldgenRevision#DRAWN_BEDS}). */
    private static final LongAdder DEEPENED = new LongAdder(), SEA_FLOORS = new LongAdder();
    /** How many times a chunk's lake floor is eased: a step is taken down a block a pass, at most this many. */
    private static final int EASE_PASSES = 4;

    private static final LongAdder CANDIDATES = new LongAdder(), KEPT = new LongAdder(), BLOCKS = new LongAdder(),
            DROPPED = new LongAdder(), LEVELLED = new LongAdder(), SPRINGS = new LongAdder(), WET = new LongAdder(),
            BANKED = new LongAdder(), CLIFFS = new LongAdder(), ICED = new LongAdder(), GLACIERS = new LongAdder(), PLUGGED = new LongAdder(), CURTAINS = new LongAdder(), SHORED = new LongAdder(), GAPS = new LongAdder(), REEDS = new LongAdder();

    /**
     * The tongue of ice a mountain river comes out from under, where it rises high enough to snow: how far it reaches
     * up the valley, how wide and how thick it is, at the normal world's layout and grown with a wider one.
     */
    private static final double TONGUE_LONG = 10.0, TONGUE_WIDE = 5.0, TONGUE_THICK = 3.0;

    /**
     * How much a bank may be built up to hold the water beside it, in blocks.
     *
     * <p>The channel is cut into the raw ground, and the rim the water is held under is read off it too, but the chunk
     * is built with the three-dimensional noise on top. Where that leaves the ground beside a river a block or two
     * lower than the raw ground said, the water stood a block over its bank: a sheet of water upright in the open,
     * seven columns in a hundred along the new rivers. The column beside it is built up to the water in its own
     * ground. More than two blocks is a cliff, not a bank, and is counted and left.</p>
     */
    private static final int BANK_FILL = 2;
    private static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final AtomicLong CHUNKS = new AtomicLong();

    /** How far down a channel's column is looked through for another mod's water. */
    private static final int RECLAIM_DEPTH = 40;
    /**
     * How far past the channel of a river at the sea's level, cut through land, the water at its sides is the river's:
     * the ground the channel's banks were cut from goes under the sea's level there, and the water standing on it, a
     * strip a block or two wide along each bank, was the sea's. Streams Reflowing turned those strips into its own water
     * as a player came near, running its own way along the river.
     */
    public static final int EDGE = 4;

    /** A column at the side of a river at the sea's level, within {@link #EDGE} of its channel. */
    public static boolean edge(RiverNetwork.At a, int w, int sea) {
        return !a.lake() && w <= sea && a.distance() <= a.halfWidth() + EDGE;
    }
    private static final LongAdder RECLAIMED = new LongAdder(), RAISED = new LongAdder();

    /**
     * Takes another mod's water out of the channels and lakes, once every feature of a chunk is in, and lays the
     * river's own in its place; under a river's mouth, the sea's. Streams Reflowing gives the rivers it finds a current
     * of its own by laying its own water in them at the last step of generation, after this mod's water: the lower
     * half of a channel turned to Streams' water in patches a chunk across, drawn as a second body of water inside the
     * river and pushing its own way, up the river in places. Only a third fluid is taken back: plain water, the
     * river's, ice and what grows in the water stay. Streams' streams keep their water up to the channel's edge.
     */
    public static int reclaim(WorldGenLevel level, ChunkPos cp) {
        ServerLevel server = level.getLevel();
        if (TfcCompat.active() || !GeologyWorld.isOwn(server) || !RiverNetwork.ready()) return 0;
        if (!GeyserConfig.RIVERS.get() || !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.ourWater()) return 0;
        // Most chunks hold none: a look at the palettes first.
        net.minecraft.world.level.chunk.ChunkAccess chunk = level.getChunk(cp.x, cp.z);
        boolean any = false;
        for (net.minecraft.world.level.chunk.LevelChunkSection s : chunk.getSections()) {
            if (!s.hasOnlyAir() && s.getStates().maybeHas(b -> RiverWaterFluid.foreignWater(b.getFluidState()))) {
                any = true;
                break;
            }
        }
        if (!any) return 0;
        int sea = level.getSeaLevel();
        BlockState water = ModBlocks.RIVER_WATER.get().defaultBlockState();
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int taken = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                RiverNetwork.At a = RiverNetwork.at(x, z);
                if (a.distance() == Double.MAX_VALUE || a.sunk()) continue;
                if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackGap(x, z, a)) continue;
                int w = (int) Math.floor(a.water());
                boolean side = a.floor() > w - 0.5;
                if (side && !edge(a, w, sea)) continue;
                boolean mouth = w <= sea;
                int top = mouth ? sea - 1 : w;
                boolean inland = mouth && !a.lake() && !com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.wet(x, z);
                if (side && !inland) continue;
                BlockState run = water.setValue(RiverWaterFluid.FLOW, RiverWaterFluid.wayOf(a.fx(), a.fz()));
                for (int y = top; y > top - RECLAIM_DEPTH && y > level.getMinBuildHeight(); y--) {
                    BlockState s = level.getBlockState(at.set(x, y, z));
                    if (s.isAir()) continue;
                    if (s.getFluidState().isEmpty() && !TerrainProbe.isVegetation(s)) break;
                    if (!(s.getBlock() instanceof LiquidBlock) || !RiverWaterFluid.foreignWater(s.getFluidState())) continue;
                    level.setBlock(at, mouth && !inland && y <= top - MOUTH_TOP ? Blocks.WATER.defaultBlockState() : run, FLAGS);
                    taken++;
                }
            }
        }
        RECLAIMED.add(taken);
        return taken;
    }

    public static int generate(WorldGenLevel level, ChunkPos cp) {
        ServerLevel server = level.getLevel();
        if (TfcCompat.active() || !GeologyWorld.isOwn(server) || !RiverNetwork.ready()) return 0;
        if (!GeyserConfig.RIVERS.get() || !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.ourWater()) return 0;
        int sea = level.getSeaLevel();
        BlockState water = ModBlocks.RIVER_WATER.get().defaultBlockState();
        int placed = 0;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        boolean oneBore = WorldgenRevision.has(WorldgenRevision.CLEAN_FLANKS)
                && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        BedTops tops = WorldgenRevision.has(WorldgenRevision.LEVEL_BEDS) && WorldgenRevision.has(WorldgenRevision.DRAWN_BEDS)
                ? new BedTops(cp, sea) : null;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                // A tunnel between two parts of a lake runs under the ridge here: the ridge keeps its ground.
                double tw = RiverNetwork.tunnelAt(x, z);
                if (!Double.isNaN(tw)) {
                    int laid = tunnel(level, at, x, z, (int) Math.floor(tw), water);
                    if (laid > 0) {
                        placed += laid;
                        continue;
                    }
                }
                RiverNetwork.At a = tops != null ? tops.at(dx, dz) : RiverNetwork.at(x, z);
                if (!a.lake()) {
                    double gap = gapLevel(a, x, z);
                    if (!Double.isNaN(gap)) {
                        int laid = fillGap(level, at, x, z, (int) Math.floor(gap), water);
                        placed += laid;
                        // Refused, a column of the channel still takes the river's water (GAP_RIVERS).
                        if (laid > 0 || !WorldgenRevision.has(WorldgenRevision.GAP_RIVERS)) continue;
                    }
                }
                if (a.distance() == Double.MAX_VALUE) continue;
                // A river gone underground leaves its valley dry: its water is in the cave under it (KarstCaves).
                if (a.sunk()) continue;
                // A stream's channel over a crack, and the lip past it: only what falls from the stream (CRACK_FALLS).
                if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackGap(x, z, a)) continue;
                int w = (int) Math.floor(a.water());
                // At the mouth the ocean is the river's surface. The fill used to stop the moment the traced water
                // reached sea level, which left the last stretch of channel -- tens of blocks of it on a flat
                // shore -- with nothing in it: the ocean's own top block is one under sea level, the last river
                // column stood one over it, and the block between was air. Below the line the fill drops to the
                // ocean's own level and patches only what the generator left dry, so the two waters meet.
                // Out to where the channel's own floor climbs to the surface, and no further: past that the bank
                // stands over the water and the water would be lying on the hillside. Measured against the river's own
                // water, before the mouth drops it to the sea's: a stream's floor is a block and a half under its water,
                // so against the sea's level every narrow stream came out dry for its last few blocks, and where the
                // ground stood a block over the line it kept its grass in the middle of the river.
                // At the mouth (MOUTH_FILL) against the water the fill lays there, the sea's, a block over the river's own:
                // the bed ramped up to the shore stood a block over the river's drawn water for the last few blocks
                // before the sea, and a low beach there kept the channel dry, a strip of grass between river and sea.
                // In the channel itself the ramp may stand the bed up to the fill's water: there it is cut a block under it,
                // so the river runs on into the sea a block deep rather than ending a few blocks short of it.
                boolean mouthFill = !a.lake() && w <= sea && WorldgenRevision.has(WorldgenRevision.MOUTH_FILL);
                boolean mouthCut = mouthFill && a.inChannel();
                double against = mouthCut ? sea : mouthFill ? Math.max(w, sea - 1) : w;
                // Near the sea the ramp lays the bed a few tenths under the river's water, and the water read down to its
                // block left that bed over it: the last fall to the sea came out a column or two of grass. There the
                // channel is held against the water as drawn.
                if (!a.lake() && a.inChannel() && a.water() <= sea + 3 && !a.dryTop() && WorldgenRevision.has(WorldgenRevision.MOUTH_FILL)) {
                    against = Math.max(against, a.water());
                }
                if (a.floor() > against - 0.5) {
                    // The sea's floor round a river's mouth is what the river brings down, not soil (RIVER_BEDS): the
                    // shallow floor off a raised coast came out as dirt, half of it in front of some mouths.
                    if (!a.lake() && w <= sea && WorldgenRevision.has(WorldgenRevision.RIVER_BEDS)) seaFloor(level, at, x, z, sea);
                    // LEVEL_BEDS: beside a bar the channel's side was left two blocks deeper than it, a trench along the bank.
                    if (tops != null && edge(a, w, sea)) {
                        int beside = tops.beside(dx, dz);
                        if (beside != Integer.MIN_VALUE) shallow(level, at, x, z, sea - 1, beside);
                    }
                    // The water at the sides of a river at the sea's level, cut through land, is the river's (RIVER_SHAPES).
                    if (edge(a, w, sea) && WorldgenRevision.has(WorldgenRevision.RIVER_SHAPES)
                            && !com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.wet(x, z)) {
                        sides(level, at, x, z, sea - 1, water.setValue(RiverWaterFluid.FLOW, RiverWaterFluid.wayOf(a.fx(), a.fz())));
                    }
                    // LOOSE_RIVERS: the dry tops of the channel's own bars, islets and stones.
                    if (w >= sea && a.strand()) placed += strand(level, at, x, z, w, w - sea, a);
                    // RIVER_BANKS: a bend's point bar is gravel and sand on its dry flat as it is under the water.
                    else if (!a.lake() && a.bankBar()) bar(level, at, x, z, w, (int) Math.floor(a.bank().lip()), w - sea);
                    continue;
                }
                boolean mouth = w <= sea;
                if (mouth) w = sea - 1;
                // A channel at the sea's level cut through land (RIVER_SHAPES) is the river's to its bed, not a strip of the river's
                // water over the sea's: Streams Reflowing turns the plain water under it into its own as a player comes near,
                // a second body of water in the river that runs its own way.
                boolean inland = mouth && !a.lake() && WorldgenRevision.has(WorldgenRevision.RIVER_SHAPES)
                        && !com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.wet(x, z);
                int drawn = mouth && !a.lake() && WorldgenRevision.has(WorldgenRevision.RIVER_SHAPES)
                        ? mouthBed(a, w, sea, inland) : Integer.MIN_VALUE;
                if (mouthCut) drawn = drawn == Integer.MIN_VALUE ? w - 1 : Math.min(drawn, w - 1);
                // LEVEL_BEDS: a low river's own bed goes on over a hollow of the raw ground that lies under the sea's level.
                boolean lowBed = tops != null && mouth && a.shapedBed();
                if (tops != null && !a.lake() && (!mouth || lowBed)) drawn = tops.laid(dx, dz);
                CANDIDATES.increment();
                int g = TerrainProbe.groundY(level, x, z);
                if (g == Integer.MIN_VALUE) {
                    DROPPED.increment();
                    continue;
                }
                if (g >= w) {
                    // A lake fills its hollow and no more: ground standing well over its water is its shore. A block or
                    // two over is the noise on the raw ground the hollow was worked out on, and is taken down. The tall
                    // world's noise stands higher, but only where a stream comes in is more taken, so it meets the lake:
                    // taken all round, the edge of the hollow was cut to a shelf under the water and the ground just
                    // past it stood over it, a wall of five to seven blocks round the lake.
                    if (a.lake() && g - w > LAKE_LEVEL
                            && (g - w > Math.round(LAKE_LEVEL * RiverNetwork.horizontal()) || !nearStream(x, z))) continue;
                    if (a.lake()) SHORED.increment();
                    int bedY = level(level, at, x, z, g, w, a, drawn);
                    if (bedY == Integer.MIN_VALUE) {
                        DROPPED.increment();
                        continue;
                    }
                    g = bedY;
                    LEVELLED.increment();
                } else if (!a.lake() && WorldgenRevision.has(WorldgenRevision.DRAWN_BEDS)
                        && (!mouth || lowBed || WorldgenRevision.has(WorldgenRevision.MOUTH_BEDS) && g >= w - MOUTH_RIDGE)
                        && g > Math.min(w - 1, drawn != Integer.MIN_VALUE ? drawn : (int) Math.round(a.floor()) - 1)) {
                    // Under the water too the floor is the drawn one. The noise left most channel floors a block or two
                    // over it, so the river held a block of water where its course had two or three: a mod that runs
                    // the water read the drawn level over that floor and found a riffle a few tenths of a block deep,
                    // too shallow to carry the river's own discharge even at critical flow. Where it cannot be dug,
                    // the floor stays as it is. The mouth used to be left out: a wide river running out at sea level
                    // kept lines of ground the noise had left a block under its water, ridges and pillars standing up
                    // out of a channel eight or nine blocks deep. Only ground standing near the top of the water is taken:
                    // the sea's own floor, further down, is left as it is.
                    int bedY = level(level, at, x, z, g, w, a, drawn);
                    if (bedY != Integer.MIN_VALUE) {
                        g = bedY;
                        DEEPENED.increment();
                    }
                } else if (inland || lowBed && drawn - g <= LOW_FILL) {
                    // A river through low land at the sea's level ran over ground the noise had left well under the
                    // floor drawn for it, six and seven blocks of water in an estuary: its bed is brought up to the
                    // drawn floor with what it lies on (RIVER_SHAPES).
                    int want = drawn;
                    BlockState bed = level.getBlockState(at.set(x, g, z));
                    if (g < want && bed.isSolidRender(level, at) && !built(bed)) {
                        for (int y = g + 1; y <= want; y++) level.setBlock(at.set(x, y, z), bed, FLAGS);
                        RAISED.increment();
                        g = want;
                    }
                }
                // LEVEL_BEDS: a river running a block or two under the sea's level has the sea's water over its sides too:
                // the ground there comes up to the bed next to it. Only where no floor is drawn, so a mouth keeps its own.
                if (tops != null && mouth && !a.lake() && tops.drawn(dx, dz) == BedTops.NONE) {
                    int beside = tops.beside(dx, dz);
                    BlockState bed = level.getBlockState(at.set(x, g, z));
                    if (beside != BedTops.NONE && g < beside && g >= beside - SIDE_FILL && bed.isSolidRender(level, at) && !built(bed)) {
                        for (int y = g + 1; y <= beside; y++) level.setBlock(at.set(x, y, z), bed, FLAGS);
                        RAISED.increment();
                        g = beside;
                    }
                }
                // Nothing is poured over a hole: the block under the water has to be solid, or a cave under the bed is
                // stopped up first.
                if (!level.getBlockState(at.set(x, g, z)).isSolidRender(level, at) && !plug(level, at, x, g, z)) {
                    DROPPED.increment();
                    continue;
                }
                // Which way the water runs here, for the surface to be drawn running and a swimmer to be carried, out
                // through the mouth into the sea. A lake's own hollow stands still, having no way of its own; the
                // stretches of a river counted with a lake it runs into or out of -- its plunge pool, its backwater --
                // still run the river's way, where they used to stand still as the lake's for tens of blocks.
                BlockState run = water.setValue(RiverWaterFluid.FLOW, RiverWaterFluid.wayOf(a.fx(), a.fz()));
                int here = 0;
                for (int y = g + 1; y <= w; y++) {
                    BlockState was = level.getBlockState(at.set(x, y, z));
                    if (!was.isAir() && was.getFluidState().isEmpty() && !TerrainProbe.isVegetation(was)) break;
                    // The top of the sea in a river's mouth is the river's: vanilla water there freezes over in the cold,
                    // and a river's mouth does not. Seagrass and kelp reaching up into it go too: each holds vanilla water
                    // of its own, drawn as a block of a different water standing in the river.
                    // A lake at sea level is still water: the sea's own freezes over it as a lake's would.
                    if (mouth && !a.lake() && (y >= w - MOUTH_TOP + 1 || inland) && (was.is(Blocks.WATER) || seaPlant(was))) {
                        level.setBlock(at, run, FLAGS);
                        here++;
                        continue;
                    }
                    // The sea has already filled what it could, and it is the same water: only the gap is ours.
                    if (mouth && !was.isAir()) {
                        here++;
                        continue;
                    }
                    level.setBlock(at, run, FLAGS);
                    placed++;
                    here++;
                }
                // Nothing grows standing on the water: a plant the ground under it was taken from, or one a neighbour
                // chunk put there, goes.
                if (here > 0) clearPlants(level, at, x, g + here + 1, z);
                // Kelp cut short under the river's water ends in a head, not a stem with nothing on it.
                if (mouth && level.getBlockState(at.set(x, w - MOUTH_TOP, z)).is(Blocks.KELP_PLANT)) {
                    level.setBlock(at, Blocks.KELP.defaultBlockState(), FLAGS);
                }
                KEPT.increment();
                // Counted apart: a column can be kept, have its bed swapped for gravel, and still take no water
                // because the first block over its floor turned out to be solid. That is a dry gravel stripe
                // beside the river, and the old single counter called it filled.
                if (here > 0) WET.increment();
                // A lake where it snows freezes over, as vanilla's water does there; a river keeps running. The
                // river's water is its own fluid, which vanilla's freezing does not know, so the ice is laid here.
                if (a.lake() && !mouth && here > 0 && g + here >= w
                        && com.jeladastudios.ftsgeology.worldgen.terrain.LakeBiomes.iced(
                                com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.coldOf(level, level.getBiome(at.set(x, w, z))), at)
                        && level.getBlockState(at).is(ModBlocks.RIVER_WATER.get())) {
                    level.setBlock(at, Blocks.ICE.defaultBlockState(), FLAGS);
                    ICED.increment();
                }
                if (here > 0) sediment(level, at, x, z, g, w - sea, a.lake(), a.trendHalf(), a.bedKind());
                if (a.isHead() && !oneBore) placed += spring(level, at, x, z, g, water);
            }
        }
        if (oneBore) placed += springs(level, cp, at, water);
        placed += easeLakeFloor(level, cp, at, water);
        placed += banks(level, cp, sea, at);
        RiverNetwork.At[] own = new RiverNetwork.At[256];
        placed += curtains(level, cp, sea, at, own);
        placed += shoulders(level, cp, sea, at, own);
        placed += crackFalls(level, cp, sea, at);
        placed += walls(level, cp, sea, at);
        placed += lakeRims(level, cp, sea, at);
        placed += glaciers(level, cp, at);
        BLOCKS.add(placed);
        if (CHUNKS.incrementAndGet() % 100 == 0) {
            com.jeladastudios.ftsgeology.util.Diagnostics.info("River water over {} chunks: {} columns in a channel, {} kept, {} of them wet, "
                            + "{} levelled, {} let go, {} springs, {} blocks, {} banks built up, {} left as cliffs, "
                            + "{} lake columns iced, {} glacier columns, {} hollows stopped up, {} steps hung with falling water ({} four or more high), {} lake shore columns taken down, {} lake necks filled, {} plants cleared off the water, {} lake floor columns eased, {} floors under the water dug to the drawn floor, {} sea floor columns by a mouth laid with sand, {} blocks of another mod's water taken back, {} estuary beds raised, {} blocks at the sides of a river at sea level made its own, {} river edges made bank over a drop, {} left, {} curtains trimmed, {} lake falls, {} lake edges made shore, {} left, {} dry point bar columns laid, {} dry bed columns, {} reeds, {} trunks; {}; {}; {}",
                    CHUNKS.get(), CANDIDATES.sum(), KEPT.sum(), WET.sum(), LEVELLED.sum(), DROPPED.sum(),
                    SPRINGS.sum(), BLOCKS.sum(), BANKED.sum(), CLIFFS.sum(), ICED.sum(), GLACIERS.sum(), PLUGGED.sum(), CURTAINS.sum(), FALL_CURTAINS.sum(), SHORED.sum(), GAPS.sum(), REEDS.sum(), EASED.sum(), DEEPENED.sum(), SEA_FLOORS.sum(), RECLAIMED.sum(), RAISED.sum(), SIDES_TAKEN.sum(), WALLS.sum(), WALLS_LEFT.sum(), WALL_CURTAINS.sum(), SPILLS.sum(), RIMS.sum(), RIMS_LEFT.sum(), BARS.sum(), STRANDS.sum(), CANES.sum(), LOGS.sum(),
                    RiverNetwork.summary(), GeologyChunkGenerator.summary(), SnowCover.summary() + "; " + SnowLineSpawns.summary() + "; " + KarstCaves.summary() + "; " + Dolines.summary());
        }
        return placed;
    }

    /**
     * Where a river rises over the snow line, the ice it comes out from under: a tongue lying up the valley from the
     * spring, thickest up the valley and thinning to its snout, packed ice round a core of blue, with a low mouth at
     * the snout where the water leaves. Worked out from the spring alone, so every chunk lays its own share of it.
     */
    private static int glaciers(WorldGenLevel level, ChunkPos cp, BlockPos.MutableBlockPos at) {
        double hz = RiverNetwork.horizontal();
        double longest = TONGUE_LONG * (1.0 + 0.4 * (hz - 1.0)) * 1.2;
        int cx = cp.getMinBlockX() + 8, cz = cp.getMinBlockZ() + 8;
        int placed = 0;
        boolean open = WorldgenRevision.has(WorldgenRevision.CLEAN_FLANKS)
                && com.jeladastudios.ftsgeology.worldgen.relief.Relief.active();
        for (RiverNetwork.Head head : RiverNetwork.headsNear(cx, cz, longest + 12.0)) {
            int hx = (int) Math.floor(head.x()), hzb = (int) Math.floor(head.z());
            // A climate's river at the head is read as the preset's (CLIMATE_RIVERS): a frozen one is no colder for its name.
            if (!com.jeladastudios.ftsgeology.worldgen.terrain.GeologyBiomeSource.coldOf(level, level.getBiome(at.set(hx, (int) Math.floor(head.water()), hzb))).value().coldEnoughToSnow(at)) continue;
            long hash = SeedHash.hash(level.getSeed(), hx, hzb, 0x61AC1L);
            double grow = 1.0 + 0.4 * (hz - 1.0);
            double len = TONGUE_LONG * grow * (0.8 + 0.4 * SeedHash.rand01(hash));
            double wide = TONGUE_WIDE * grow * (0.8 + 0.4 * SeedHash.rand01(SeedHash.mix(hash ^ 1)));
            double thick = TONGUE_THICK * (0.8 + 0.4 * SeedHash.rand01(SeedHash.mix(hash ^ 2))) + 0.4 * (hz - 1.0);
            // Up the valley is against the way the water sets off.
            double ux = -head.dx(), uz = -head.dz();
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                    double px = x + 0.5 - head.x(), pz = z + 0.5 - head.z();
                    double up = px * ux + pz * uz, side = -px * uz + pz * ux;
                    if (up < -1.0 || up > len) continue;
                    double grown = Math.min(1.0, (up + 1.0) / (0.35 * len));
                    double halfWide = wide * 0.5 * (0.55 + 0.45 * grown);
                    if (Math.abs(side) > halfWide) continue;
                    double across = side / halfWide;
                    double body = Math.min(1.0, (up + 1.0) / (0.5 * len));
                    int t = (int) Math.round((1.0 + (thick - 1.0) * body) * Math.sqrt(1.0 - across * across));
                    if (t < 1) continue;
                    int g = TerrainProbe.groundY(level, x, z);
                    if (g == Integer.MIN_VALUE) continue;
                    // The spring itself stays open to the sky, as the bores under it kept it before there was only one
                    // (CLEAN_FLANKS): its water is as deep as the mouth is high, and the ice would lie on it as a lid.
                    if (open && RiverNetwork.at(x, z).isHead()) continue;
                    // The mouth: a low opening at the snout, over the spring, that the river runs out of.
                    int mouth = up < 2.0 && Math.abs(side) < 1.25 ? 2 : 0;
                    for (int y = g + 1; y <= g + t + mouth; y++) {
                        if (y <= g + mouth) continue;
                        BlockState was = level.getBlockState(at.set(x, y, z));
                        if (!was.isAir() && !was.is(Blocks.SNOW) && !TerrainProbe.isVegetation(was)) break;
                        boolean core = Math.abs(across) < 0.45 && y < g + t + mouth;
                        level.setBlock(at, core ? Blocks.BLUE_ICE.defaultBlockState() : Blocks.PACKED_ICE.defaultBlockState(), FLAGS);
                        placed++;
                    }
                    GLACIERS.increment();
                }
            }
        }
        return placed;
    }

    /**
     * The top of the water a column is to hold, or {@link Integer#MIN_VALUE} where it holds none. Worked out from the
     * river network alone, so a column can tell what its neighbour in the next chunk will hold without reading it.
     */
    private static int waterTop(int x, int z, int sea) {
        return waterTop(RiverNetwork.at(x, z), x, z, sea);
    }

    /**
     * Whether a column is to hold a river's or a lake's water, worked out from the river network alone: the slopes'
     * half steps (SurfaceSlabs) ask it about the column over a chunk's edge, whose blocks may not be built yet. False
     * wherever this mod lays no river water (the rivers off, another mod's water, no network).
     */
    public static boolean holdsWater(int x, int z, int sea) {
        if (!RiverNetwork.ready() || !GeyserConfig.RIVERS.get()
                || !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.ourWater()) return false;
        return waterTop(x, z, sea) != Integer.MIN_VALUE;
    }

    /** The top block of the river's or the lake's water a column is to hold, as {@link #holdsWater}; MIN_VALUE for none. */
    public static int topOf(int x, int z, int sea) {
        if (!RiverNetwork.ready() || !GeyserConfig.RIVERS.get()
                || !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.ourWater()) return Integer.MIN_VALUE;
        return waterTop(x, z, sea);
    }

    /** {@link #waterTop(int, int, int)} with the network's answer for the column already in hand. */
    private static int waterTop(RiverNetwork.At a, int x, int z, int sea) {
        if (a.distance() == Double.MAX_VALUE || a.sunk()) return Integer.MIN_VALUE;
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackGap(x, z, a)) return Integer.MIN_VALUE;
        int w = (int) Math.floor(a.water());
        if (a.floor() > w - 0.5) return Integer.MIN_VALUE;
        // At the mouth the water stands at the sea's own level, as the fill lays it. Called dry, the last step down to
        // it -- two blocks wherever a river on a low plain sank to sea level long before it reached the coast -- got no
        // falling water, and the bank beside it was built up across the channel: a lip of clay and mud like a dam.
        if (w <= sea) return sea - 1;
        return a.lake() && lakeWall(x, z, w, sea) ? Integer.MIN_VALUE : w;
    }

    /**
     * Whether a lake's edge here stands over a river running well below it. The lake's hollow is worked out on the
     * raw ground and the river's gorge is cut into it, so a lake on a shelf came out with its shore right on the
     * gorge's lip: a wall of water the height of the lake standing in the open over the river, with the river's
     * falling water hung under it to the bottom -- a cliff of water all along the shore. The river now leaves the
     * ground by a lake uncut ({@link RiverNetwork#floorAt}); where an edge still stands over it, no falling water is
     * hung from the lake down to the river.
     */
    private static boolean lakeWall(int x, int z, int w, int sea) {
        long drop = Math.round(LAKE_WALL * RiverNetwork.horizontal());
        for (int[] d : SIDES) {
            RiverNetwork.At n = RiverNetwork.at(x + d[0], z + d[1]);
            if (n.distance() == Double.MAX_VALUE || n.lake()) continue;
            int nw = Math.max(sea - 1, (int) Math.floor(n.water()));
            if (n.floor() > nw - 0.5) continue;
            if (w - nw > drop) return true;
        }
        return false;
    }

    /**
     * Falling water down the face of every step in a river: where a column's neighbour holds its water higher, the
     * air over this column's water, up to the neighbour's, takes the falling form of the river's water. A still
     * river comes down a valley a block at a time, and each step used to show its bare bed on the riser; a lake's
     * edge over the river leaving it stood as a sheet of water with nothing falling from it. The neighbour's water is
     * read off the network, so the next chunk need not be built.
     */
    private static int curtains(WorldGenLevel level, ChunkPos cp, int sea, BlockPos.MutableBlockPos at, RiverNetwork.At[] own) {
        BlockState falling = ModBlocks.RIVER_WATER.get().defaultBlockState().setValue(LiquidBlock.LEVEL, 8);
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        int placed = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                RiverNetwork.At here = RiverNetwork.at(x, z);
                own[dx * 16 + dz] = here;
                int w = waterTop(here, x, z, sea);
                if (w == Integer.MIN_VALUE || !level.getBlockState(at.set(x, w, z)).is(ModBlocks.RIVER_WATER.get())) continue;
                int top = w;
                int[] from = null;
                for (int[] d : SIDES) {
                    int n = waterTop(x + d[0], z + d[1], sea);
                    if (n > top) {
                        top = n;
                        from = d;
                    }
                }
                // A river's own step as high as a lake's fall (LAKE_OUTLETS): a river out of a lake, held level beside
                // it, may come down at once where it leaves the lake, and a fall cut off at sixteen hung in the air.
                int most = WorldgenRevision.has(WorldgenRevision.LAKE_OUTLETS) ? SPILL_MAX : CURTAIN_MAX;
                boolean spill = false;
                // Out of a lake standing over it, the lake's fall (LAKE_EDGES): no lake's edge counts as higher water
                // where a river runs well below it, so only the river running out of the lake takes it.
                if (WorldgenRevision.has(WorldgenRevision.LAKE_EDGES)) {
                    for (int[] d : SIDES) {
                        int n = spillInto(level, probe, x, z, w, d);
                        if (n > top) {
                            top = n;
                            from = d;
                            most = SPILL_MAX;
                            spill = true;
                        }
                    }
                }
                top = Math.min(top, w + most);
                if (top <= w) continue;
                // Falling the way the water comes over the step: from the higher water beside, down into this column. Drawn
                // the way the river runs instead, a curtain where a river met a lake higher than itself ran up the fall.
                int way = from != null ? RiverWaterFluid.wayOf(-from[0], -from[1]) : RiverWaterFluid.wayOf(here.fx(), here.fz());
                BlockState fall = falling.setValue(RiverWaterFluid.FLOW, way);
                int laid = 0;
                for (int y = w + 1; y <= top; y++) {
                    if (!level.getBlockState(at.set(x, y, z)).isAir()) break;
                    level.setBlock(at, fall, FLAGS);
                    laid++;
                }
                if (laid > 0) CURTAINS.increment();
                if (laid >= 4) FALL_CURTAINS.increment();
                if (laid > 0 && spill) SPILLS.increment();
                placed += laid;
            }
        }
        return placed;
    }

    /**
     * A stream going down a crack (CRACK_FALLS): each column of the crack, or of its sloping edge or the lip past it, with
     * no water of its own and the stream's water beside it takes a sheet of falling water, from the stream's top to whatever
     * lies under it. Off the network and the ground, as the curtains are, so the columns either side of a chunk's edge agree.
     */
    private static int crackFalls(WorldGenLevel level, ChunkPos cp, int sea, BlockPos.MutableBlockPos at) {
        if (!WorldgenRevision.has(WorldgenRevision.CRACK_FALLS)) return 0;
        BlockState falling = ModBlocks.RIVER_WATER.get().defaultBlockState().setValue(LiquidBlock.LEVEL, 8);
        int placed = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                if (!com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackFall(x, z, RiverNetwork.at(x, z))) continue;
                if (waterTop(x, z, sea) != Integer.MIN_VALUE) continue;
                int top = Integer.MIN_VALUE;
                int[] from = null;
                for (int[] d : SIDES) {
                    int n = waterTop(x + d[0], z + d[1], sea);
                    if (n > top) {
                        top = n;
                        from = d;
                    }
                }
                if (from == null) continue;
                BlockState fall = falling.setValue(RiverWaterFluid.FLOW, RiverWaterFluid.wayOf(-from[0], -from[1]));
                int laid = 0;
                for (int y = top; y > top - SPILL_MAX && level.getBlockState(at.set(x, y, z)).isAir(); y--) {
                    level.setBlock(at, fall, FLAGS);
                    laid++;
                }
                if (laid > 0) CRACK_FALLS.increment();
                placed += laid;
            }
        }
        return placed;
    }

    private static final LongAdder CRACK_FALLS = new LongAdder();

    /** How nearly straight out of a lake a river below it has to run for the lake to fall into it (LAKE_EDGES). */
    private static final double SPILL_ALONG = 0.8;
    /** The highest fall hung from a lake down into the river it runs out into (LAKE_EDGES). */
    private static final int SPILL_MAX = 48;
    /** The deepest edge of a lake that is made shore over a river below it (LAKE_EDGES). */
    private static final int RIM_DEEP = 16;
    private static final LongAdder SPILLS = new LongAdder(), RIMS = new LongAdder(), RIMS_LEFT = new LongAdder();

    /**
     * The top of the water of the lake at the side {@code d} of a river's column, where the river runs out of that
     * lake standing at least {@link #WALL_DROP} over its water {@code w}; {@link Integer#MIN_VALUE} otherwise. Off the
     * network and the ground, so the lake's column and the river's agree from either chunk.
     */
    private static int spillInto(WorldGenLevel level, BlockPos.MutableBlockPos probe, int x, int z, int w, int[] d) {
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (a.lake() || !runsOut(a, -d[0], -d[1]) || lakeTop(level, probe, x, z) != Integer.MIN_VALUE) return Integer.MIN_VALUE;
        int nw = lakeTop(level, probe, x + d[0], z + d[1]);
        return nw == Integer.MIN_VALUE || nw - w < WALL_DROP ? Integer.MIN_VALUE : nw;
    }

    /**
     * The water a lake's neck fills a column that is not the lake's own to ({@link RiverNetwork#lakeGap}), or NaN:
     * where there is a neck, and the column holds no river's water or the neck's stands over it. From LAKE_EDGES on not
     * over a river's water two blocks or more under it: a river a neck lay across was filled to the lake's level
     * where the neck crossed it and ran on below everywhere else, the lake's water standing over it on every side.
     */
    private static double gapLevel(RiverNetwork.At a, int x, int z) {
        double gap = RiverNetwork.lakeGap(x, z);
        if (Double.isNaN(gap)) return Double.NaN;
        boolean holds = a.distance() != Double.MAX_VALUE && a.floor() <= Math.floor(a.water()) - 0.5;
        if (!holds) return gap;
        if (gap <= a.water()) return Double.NaN;
        if (WorldgenRevision.has(WorldgenRevision.LAKE_EDGES) && Math.floor(gap) - Math.floor(a.water()) >= WALL_DROP) return Double.NaN;
        return gap;
    }

    /**
     * The top of the water a column holds as a lake's, its own or a neck's, or {@link Integer#MIN_VALUE} where it holds
     * none: off the network, and for a neck off the ground as the neck's fill reads it ({@link #gapFills}).
     */
    private static int lakeTop(WorldGenLevel level, BlockPos.MutableBlockPos probe, int x, int z) {
        return lakeTop(level, probe, x, z, null);
    }

    /** The same with the ground outside the chunk {@code own} as the generator lays it ({@link #neckGround}); null for as it stands. */
    private static int lakeTop(WorldGenLevel level, BlockPos.MutableBlockPos probe, int x, int z, ChunkPos own) {
        RiverNetwork.At a = RiverNetwork.at(x, z);
        if (!Double.isNaN(RiverNetwork.tunnelAt(x, z))) return Integer.MIN_VALUE;
        if (a.lake()) {
            int w = (int) Math.floor(a.water());
            return a.sunk() || a.floor() > w - 0.5 ? Integer.MIN_VALUE : w;
        }
        double gap = gapLevel(a, x, z);
        if (Double.isNaN(gap)) return Integer.MIN_VALUE;
        int w = (int) Math.floor(gap);
        return gapFills(level, probe, x, z, w, own) ? w : Integer.MIN_VALUE;
    }

    /** Whether the river at {@code a} runs nearly along ({@code ox}, {@code oz}), the way out of a lake beside it. */
    private static boolean runsOut(RiverNetwork.At a, int ox, int oz) {
        double f = Math.hypot(a.fx(), a.fz());
        return f > 1e-6 && (a.fx() * ox + a.fz() * oz) / f >= SPILL_ALONG;
    }

    /**
     * The edge of a lake made shore where the lake stands over what lies beside it (LAKE_EDGES): a river running well
     * below it that does not run out of it, or dry ground. The lake's hollow is worked out on the ground before the
     * rivers are cut into it, and where a river's valley came up to a lake on a shelf, or wound round one, the lake
     * reached to the lip and stood over the river as an upright sheet of water; the column takes the ground up to the
     * water instead, the rock the gorge shows and the ground's own top. A lake column a river runs out of below it is
     * left, and falls into it ({@link #curtains}). A neck's water ({@link #gapLevel}) is the lake's for this.
     */
    private static int lakeRims(WorldGenLevel level, ChunkPos cp, int sea, BlockPos.MutableBlockPos at) {
        if (!WorldgenRevision.has(WorldgenRevision.LAKE_EDGES)) return 0;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        int placed = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                int w = lakeTop(level, probe, x, z);
                if (w == Integer.MIN_VALUE || w < sea) continue;
                BlockState was = level.getBlockState(at.set(x, w, z));
                if (!was.is(ModBlocks.RIVER_WATER.get()) && !was.is(Blocks.ICE)) continue;
                boolean low = false, spill = false;
                BlockState cap = null;
                for (int[] d : SIDES) {
                    int nx = x + d[0], nz = z + d[1];
                    if (lakeTop(level, probe, nx, nz) != Integer.MIN_VALUE) continue;
                    RiverNetwork.At n = RiverNetwork.at(nx, nz);
                    boolean river = n.distance() != Double.MAX_VALUE && !n.sunk() && n.floor() <= Math.floor(n.water()) - 0.5
                            && Double.isNaN(RiverNetwork.tunnelAt(nx, nz));
                    int beside;
                    if (river) {
                        beside = Math.max(sea - 1, (int) Math.floor(n.water()));
                    } else {
                        beside = Math.max(sea - 1, level.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, nx, nz) - 1);
                        BlockState s = level.getBlockState(at.set(nx, beside, nz));
                        if (cap == null && beside >= w - 1 && s.getFluidState().isEmpty() && !built(s)
                                && (s.is(BlockTags.DIRT) || s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL) || s.is(Blocks.SNOW_BLOCK))) {
                            cap = s;
                        }
                    }
                    if (w - beside < WALL_DROP) continue;
                    if (river && runsOut(n, d[0], d[1])) spill = true;
                    else low = true;
                }
                if (!low || spill) continue;
                int g = w;
                while (g > level.getMinBuildHeight() + 1) {
                    BlockState s = level.getBlockState(at.set(x, g, z));
                    if (!s.is(ModBlocks.RIVER_WATER.get()) && !s.is(Blocks.ICE)) break;
                    g--;
                }
                if (w - g > RIM_DEEP) {
                    RIMS_LEFT.increment();
                    continue;
                }
                for (int y = g + 1; y <= w; y++) {
                    BlockState b = y == w && cap != null ? cap
                            : com.jeladastudios.ftsgeology.worldgen.lithology.LithologyRule.surfaceRock(x, z, y);
                    level.setBlock(at.set(x, y, z), b, FLAGS);
                }
                placed += w - g;
                RIMS.increment();
            }
        }
        return placed;
    }

    /**
     * RIVER_FALLS (round 316): the dry ground beside a curtain of falling water built up to the curtain's top, a shoulder
     * of the step's own rock. A fall's lip may lie anywhere along its length, and where the valley floor beside the pool
     * stands no higher than the pool, the curtain hung down the lip's row stood two to six blocks over the dry ground at
     * its side, water in the open. Worked out for this chunk's own dry columns, the curtain beside them read off the
     * network as {@link #curtains} lays it, so the columns either side of a chunk's edge agree whichever is built first.
     * Beside a step of one block as well since STEP_CORNERS: the corner of the shore there was a block short of the water.
     * The relief world only.
     */
    private static int shoulders(WorldGenLevel level, ChunkPos cp, int sea, BlockPos.MutableBlockPos at, RiverNetwork.At[] own) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief() || !WorldgenRevision.has(WorldgenRevision.RIVER_FALLS)) return 0;
        int placed = 0, least = WorldgenRevision.has(WorldgenRevision.STEP_CORNERS) ? 1 : WALL_DROP;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                RiverNetwork.At a = own[dx * 16 + dz];
                // Only a column close by a river's water: the rest are never beside a curtain.
                if (a == null || a.distance() == Double.MAX_VALUE || a.distance() > a.halfWidth() * 1.5 + SHOULDER_NEAR) continue;
                if (waterTop(a, x, z, sea) != Integer.MIN_VALUE) continue;
                // The highest curtain on a side of this column: a river column beside it whose own neighbour stands higher.
                int hang = Integer.MIN_VALUE;
                for (int[] d : SIDES) {
                    int cx = x + d[0], cz = z + d[1];
                    int wc = waterTop(cx, cz, sea);
                    if (wc == Integer.MIN_VALUE) continue;
                    int top = wc;
                    for (int[] e : SIDES) {
                        if (cx + e[0] == x && cz + e[1] == z) continue;
                        top = Math.max(top, waterTop(cx + e[0], cz + e[1], sea));
                    }
                    top = Math.min(top, wc + SPILL_MAX);
                    if (top - wc >= least) hang = Math.max(hang, top);
                }
                if (hang == Integer.MIN_VALUE) continue;
                // This column's ground, under plants and snow; a tree or anything else standing on it is left alone.
                int g = level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1;
                BlockState ground = Blocks.AIR.defaultBlockState();
                for (; g > level.getMinBuildHeight(); g--) {
                    ground = level.getBlockState(at.set(x, g, z));
                    if (ground.isAir() || TerrainProbe.isVegetation(ground) || ground.is(Blocks.SNOW)) continue;
                    break;
                }
                if (hang - g < least || !ground.isSolidRender(level, at.set(x, g, z)) || TerrainProbe.isTreePart(ground)) continue;
                BlockState fill = ground.is(Blocks.GRASS_BLOCK) || ground.is(Blocks.MYCELIUM) || ground.is(Blocks.PODZOL)
                        ? Blocks.DIRT.defaultBlockState() : ground;
                int laid = 0;
                for (int y = g + 1; y <= hang; y++) {
                    BlockState was = level.getBlockState(at.set(x, y, z));
                    if (!was.isAir() && !TerrainProbe.isVegetation(was) && !was.is(Blocks.SNOW)) break;
                    level.setBlock(at, y == hang ? ground : fill, FLAGS);
                    laid++;
                }
                if (laid > 0) {
                    if (fill != ground) level.setBlock(at.set(x, g, z), fill, FLAGS);
                    SHOULDERS.increment();
                }
                placed += laid;
            }
        }
        return placed;
    }

    private static final LongAdder SHOULDERS = new LongAdder();
    /** How far past a river's widened edge a dry column is looked at for a curtain beside it, blocks. */
    private static final double SHOULDER_NEAR = 4.0;

    /** How far the river's water may stand over the column beside it, not the river's, before it is a wall (RIVER_WALLS). */
    private static final int WALL_DROP = 2;
    /** The deepest water a column is made bank through: deeper than that it is not a river's edge. */
    private static final int WALL_DEEP = 12;
    private static final int[][] RING = {{0, -1}, {1, -1}, {1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}};
    private static final LongAdder WALLS = new LongAdder(), WALLS_LEFT = new LongAdder(), WALL_CURTAINS = new LongAdder();

    /**
     * The river's water standing upright over the column beside it, the edge of the river made bank there (RIVER_WALLS).
     * The banks are built up to the water where the ground beside came out a block or two low ({@link #banks}), but
     * not past that and not over another mod's water: a stream of Streams Reflowing's, cut down beside a river a few
     * blocks under it, had the river's water standing over it as a sheet three and four blocks high, and a cliff beside
     * a river had the same over open ground. The river's own edge column takes the ground instead, up to its water, so
     * the bank stands over the stream and the river is a block narrower there. Read off the blocks of this chunk and
     * the ring round it, of chunks whose features are in: a stream cut in a neighbour after the river was laid is met
     * when the neighbour is done. A column the river's water runs through and nowhere else is left.
     */
    private static int walls(WorldGenLevel level, ChunkPos cp, int sea, BlockPos.MutableBlockPos at) {
        if (!WorldgenRevision.has(WorldgenRevision.RIVER_WALLS)) return 0;
        int x0 = cp.getMinBlockX() - 1, z0 = cp.getMinBlockZ() - 1;
        boolean[] done = new boolean[9];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                done[i * 3 + j] = i == 1 && j == 1
                        || level.getChunk(cp.x + i - 1, cp.z + j - 1).getStatus().isOrAfter(ChunkStatus.FEATURES);
            }
        }
        // The top of each column, under plants and trees, and whether it is the river's water: 0 not known yet (a
        // neighbour without its features), 1 the river's, 2 anything else.
        int[] top = new int[18 * 18];
        byte[] kind = new byte[18 * 18];
        boolean any = false;
        for (int i = 0; i < 18; i++) {
            for (int j = 0; j < 18; j++) {
                int x = x0 + i, z = z0 + j;
                if (!done[((x >> 4) - cp.x + 1) * 3 + (z >> 4) - cp.z + 1]) continue;
                int floor = level.getMinBuildHeight();
                int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                BlockState s = Blocks.AIR.defaultBlockState();
                for (; y > floor; y--) {
                    s = level.getBlockState(at.set(x, y, z));
                    if (s.isAir() || TerrainProbe.isVegetation(s) || TerrainProbe.isTreePart(s) || s.is(Blocks.SNOW)) continue;
                    break;
                }
                if (y <= floor) continue;
                top[i * 18 + j] = y;
                kind[i * 18 + j] = (byte) (s.is(ModBlocks.RIVER_WATER.get()) ? 1 : 2);
                any |= kind[i * 18 + j] == 1;
            }
        }
        if (!any) return 0;
        // RIVER_FALLS: beside a fall's lip the plunge pool's piece reaches under the upper water's edge, where the ground
        // beside stands over the pool's water: dry ground, not a step of the river's, and the upper water stood over it.
        boolean falls = com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && WorldgenRevision.has(WorldgenRevision.RIVER_FALLS);
        int placed = 0;
        for (int i = 0; i < 18; i++) {
            for (int j = 0; j < 18; j++) {
                int p = i * 18 + j;
                if (kind[p] != 1) continue;
                int t = top[p];
                boolean inside = i >= 1 && i <= 16 && j >= 1 && j <= 16;
                boolean wall = false;
                for (int[] d : SIDES) {
                    int qi = i + d[0], qj = j + d[1];
                    if (qi < 0 || qj < 0 || qi >= 18 || qj >= 18 || kind[qi * 18 + qj] != 2) continue;
                    if (!inside && (qi < 1 || qi > 16 || qj < 1 || qj > 16)) continue;
                    if (t - top[qi * 18 + qj] < WALL_DROP) continue;
                    // A column of the river's own is a step, hung with falling water, or a bank made before; since
                    // RIVER_FALLS not where its own water lies under its ground (see above).
                    int nw = waterTop(x0 + qi, z0 + qj, sea);
                    if (nw != Integer.MIN_VALUE && !(falls && nw < top[qi * 18 + qj])) continue;
                    wall = true;
                }
                if (!wall) continue;
                int x = x0 + i, z = z0 + j;
                // A stream's fall into a crack stands over the crack by rights (CRACK_FALLS).
                if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackHole(x, z, RiverNetwork.at(x, z))) continue;
                if (!edgeOnly(kind, i, j, x0, z0, sea) || !higherBeside(kind, top, i, j, t)) {
                    WALLS_LEFT.increment();
                    continue;
                }
                int g = t;
                while (g > level.getMinBuildHeight() + 1 && level.getBlockState(at.set(x, g, z)).is(ModBlocks.RIVER_WATER.get())) g--;
                BlockState bed = level.getBlockState(at.set(x, g, z));
                if (t - g > WALL_DEEP || !bed.isSolidRender(level, at)) {
                    WALLS_LEFT.increment();
                    continue;
                }
                BlockState[] bank = bankOf(level, at, kind, top, i, j, x0, z0, t, sea, bed);
                for (int y = g + 1; y <= t; y++) level.setBlock(at.set(x, y, z), y == t ? bank[0] : bank[1], FLAGS);
                placed += t - g;
                kind[p] = 2;
                WALLS.increment();
                trimCurtains(level, at, kind, top, i, j, x0, z0, sea);
            }
        }
        return placed;
    }

    /**
     * Whether the river's water beside a column still runs through when the column is made bank: its own water beside
     * it, looked at round it, is one run, not two the column joins. A neighbour not built yet counts as the river's
     * where the network has the river there.
     */
    private static boolean edgeOnly(byte[] kind, int i, int j, int x0, int z0, int sea) {
        boolean[] ours = new boolean[8];
        int start = -1;
        for (int k = 0; k < 8; k++) {
            int ri = i + RING[k][0], rj = j + RING[k][1];
            byte kd = ri >= 0 && rj >= 0 && ri < 18 && rj < 18 ? kind[ri * 18 + rj] : 0;
            ours[k] = kd == 1 || kd == 0 && waterTop(x0 + ri, z0 + rj, sea) != Integer.MIN_VALUE;
            if (!ours[k] && start < 0) start = k;
        }
        if (start < 0) return false;
        int runs = 0;
        boolean in = false, side = false;
        for (int s = 1; s <= 8; s++) {
            int k = (start + s) & 7;
            if (ours[k]) {
                if (!in) {
                    in = true;
                    side = false;
                }
                // Only the even places round it are its sides; a corner alone does not run through the column.
                if ((k & 1) == 0) side = true;
            } else if (in) {
                in = false;
                if (side) runs++;
            }
        }
        return runs <= 1;
    }

    /** Whether none of the river's water beside a column stands two blocks or more over it: made bank, it would be a wall. */
    private static boolean higherBeside(byte[] kind, int[] top, int i, int j, int t) {
        for (int[] d : SIDES) {
            int ri = i + d[0], rj = j + d[1];
            if (ri < 0 || rj < 0 || ri >= 18 || rj >= 18) continue;
            if (kind[ri * 18 + rj] == 1 && top[ri * 18 + rj] - t >= WALL_DROP) return false;
        }
        return true;
    }

    /**
     * What a bank made of a river's edge is built of: the top block of the dry bank round it that stands as high, and
     * the block under that; failing one, the river's own floor.
     */
    private static BlockState[] bankOf(WorldGenLevel level, BlockPos.MutableBlockPos at, byte[] kind, int[] top, int i, int j,
                                       int x0, int z0, int t, int sea, BlockState bed) {
        int best = -1;
        for (int k = 0; k < 8; k++) {
            int ri = i + RING[k][0], rj = j + RING[k][1];
            if (ri < 0 || rj < 0 || ri >= 18 || rj >= 18 || kind[ri * 18 + rj] != 2 || top[ri * 18 + rj] < t - 1) continue;
            if (waterTop(x0 + ri, z0 + rj, sea) != Integer.MIN_VALUE) continue;
            // The sides before the corners, then the higher.
            if (best < 0 || (k & 1) < (best & 1) || (k & 1) == (best & 1)
                    && top[ri * 18 + rj] > top[(i + RING[best][0]) * 18 + j + RING[best][1]]) best = k;
        }
        if (best >= 0) {
            int bx = x0 + i + RING[best][0], bz = z0 + j + RING[best][1], by = top[(i + RING[best][0]) * 18 + j + RING[best][1]];
            BlockState cap = level.getBlockState(at.set(bx, by, bz));
            BlockState under = level.getBlockState(at.set(bx, by - 1, bz));
            if (cap.getFluidState().isEmpty() && cap.isSolidRender(level, at.set(bx, by, bz)) && !built(cap)) {
                if (!under.isSolidRender(level, at.set(bx, by - 1, bz)) || built(under)) under = cap;
                return new BlockState[]{cap, under};
            }
        }
        return new BlockState[]{bed, bed};
    }

    /**
     * Takes back the falling water hung beside a column made bank that fell from it: a curtain of the river's next
     * column down stands no higher than the water still beside it.
     */
    private static void trimCurtains(WorldGenLevel level, BlockPos.MutableBlockPos at, byte[] kind, int[] top, int i, int j,
                                    int x0, int z0, int sea) {
        for (int[] d : SIDES) {
            int ri = i + d[0], rj = j + d[1];
            if (ri < 0 || rj < 0 || ri >= 18 || rj >= 18 || kind[ri * 18 + rj] != 1) continue;
            int x = x0 + ri, z = z0 + rj;
            int tr = top[ri * 18 + rj];
            int still = tr;
            while (still > level.getMinBuildHeight() + 1) {
                BlockState s = level.getBlockState(at.set(x, still, z));
                if (!s.is(ModBlocks.RIVER_WATER.get()) || s.getValue(LiquidBlock.LEVEL) != 8) break;
                still--;
            }
            if (still == tr) continue;
            int keep = still;
            for (int[] e : SIDES) {
                int si = ri + e[0], sj = rj + e[1];
                if (si == i && sj == j) continue;
                if (si < 0 || sj < 0 || si >= 18 || sj >= 18 || kind[si * 18 + sj] != 1) continue;
                int w = waterTop(x0 + si, z0 + sj, sea);
                if (w != Integer.MIN_VALUE) keep = Math.max(keep, Math.min(w, tr));
            }
            if (keep >= tr) continue;
            for (int y = keep + 1; y <= tr; y++) level.setBlock(at.set(x, y, z), Blocks.AIR.defaultBlockState(), FLAGS);
            top[ri * 18 + rj] = keep;
            WALL_CURTAINS.increment();
        }
    }

    /** How near a chunk's middle a lake has to lie for its necks to be asked for, and how far off a cave's course a bank keeps, in blocks. */
    private static final int NECK_NEAR = 24, CAVE_CLEAR = 4;

    /** Builds up the columns beside the water that came out lower than it. Only this chunk's own columns. */
    private static int banks(WorldGenLevel level, ChunkPos cp, int sea, BlockPos.MutableBlockPos at) {
        int placed = 0;
        // WHOLE_WATERS: a lake's shore is built up in a sunk river's valley too, but for the cave itself; and so is the
        // ground beside the water in a lake's neck.
        boolean whole = WaterFloor.on();
        boolean necks = whole && RiverNetwork.lakeShore(cp.getMinBlockX() + 8, cp.getMinBlockZ() + 8, NECK_NEAR) != Double.MAX_VALUE;
        BlockPos.MutableBlockPos probe = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                if (waterTop(x, z, sea) != Integer.MIN_VALUE) continue;
                if (necks) {
                    // What the neck's fill laid, not what it would lay now: a bank built up beside the column since makes
                    // one that was refused look filled.
                    int laid = lakeTop(level, probe, x, z, cp);
                    BlockState held = laid == Integer.MIN_VALUE ? null : level.getBlockState(at.set(x, laid, z));
                    if (held != null && (held.is(ModBlocks.RIVER_WATER.get()) || held.is(Blocks.ICE))) continue;
                }
                // Over a cave the ground is the hill's, and the cave's mouth is cut into it after: a bank built up there
                // was a lip of soil capped with the surface's own block across the mouth.
                RiverNetwork.At own = RiverNetwork.at(x, z);
                if (own.sunk() && !(whole && own.distance() > own.halfWidth() + CAVE_CLEAR)) continue;
                // A stream's channel over a crack stays open down its sloping edge (CRACK_FALLS).
                if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.crackHole(x, z, RiverNetwork.at(x, z))) continue;
                int want = Integer.MIN_VALUE;
                for (int[] d : SIDES) want = Math.max(want, waterTop(x + d[0], z + d[1], sea));
                int neck = Integer.MIN_VALUE;
                if (necks) for (int[] d : SIDES) neck = Math.max(neck, lakeTop(level, probe, x + d[0], z + d[1], cp));
                if (want == Integer.MIN_VALUE && neck == Integer.MIN_VALUE) continue;
                int g = TerrainProbe.groundY(level, x, z);
                // A neck standing too high to bank up to leaves the river beside the column its own bank.
                if (neck > want && g != Integer.MIN_VALUE && neck - g <= BANK_FILL) want = neck;
                if (g == Integer.MIN_VALUE || g >= want) continue;
                if (want - g > BANK_FILL) {
                    CLIFFS.increment();
                    continue;
                }
                BlockState top = level.getBlockState(at.set(x, g, z));
                if (built(top) || !top.isSolidRender(level, at)) continue;
                // Grass stays on top; what is under it is the soil it grows in.
                boolean turf = top.is(BlockTags.DIRT) && !top.is(Blocks.DIRT);
                BlockState body = turf ? Blocks.DIRT.defaultBlockState() : top;
                if (turf) level.setBlock(at, body, FLAGS);
                for (int y = g + 1; y <= want; y++) {
                    BlockState was = level.getBlockState(at.set(x, y, z));
                    if (!was.isAir() && !TerrainProbe.isVegetation(was)) break;
                    level.setBlock(at, y == want ? top : body, FLAGS);
                    placed++;
                }
                BANKED.increment();
            }
        }
        return placed;
    }

    /**
     * Takes a lake's floor down where it stands in a step over its neighbours, to a block over the lowest of them, a
     * block a pass. A lake's floor is the ground the hollow was worked out on where that lay under the water, and the
     * ground the noise lifted over the water taken down to a block under it: two floors, a shelf a block deep and the
     * hollow four or five under it, with a sheer drop between. Through clear shallow water the shelf's edges read as
     * columns standing in the lake. Eased, the drop is a slope. Only taken down, never built up, and only under the
     * lake's own water.
     */
    private static int easeLakeFloor(WorldGenLevel level, ChunkPos cp, BlockPos.MutableBlockPos at, BlockState water) {
        // The chunk and a ring of columns round it, read but not changed, so a step at the edge is eased too.
        int[][] floor = new int[18][18], top = new int[18][18];
        boolean any = false;
        for (int i = 0; i < 18; i++) {
            for (int j = 0; j < 18; j++) {
                floor[i][j] = Integer.MIN_VALUE;
                int x = cp.getMinBlockX() + i - 1, z = cp.getMinBlockZ() + j - 1;
                RiverNetwork.At a = RiverNetwork.at(x, z);
                if (!a.lake() || a.distance() == Double.MAX_VALUE) continue;
                int w = (int) Math.floor(a.water());
                int y = w;
                while (y > level.getMinBuildHeight() + 1) {
                    BlockState s = level.getBlockState(at.set(x, y, z));
                    if (!(s.is(ModBlocks.RIVER_WATER.get()) || s.is(Blocks.ICE))) break;
                    y--;
                }
                if (y == w) continue;                       // no water here after all
                floor[i][j] = y;
                top[i][j] = w;
                any = true;
            }
        }
        if (!any) return 0;
        int placed = 0;
        for (int pass = 0; pass < EASE_PASSES; pass++) {
            boolean changed = false;
            for (int i = 1; i < 17; i++) {
                for (int j = 1; j < 17; j++) {
                    int g = floor[i][j];
                    if (g == Integer.MIN_VALUE) continue;
                    int low = Integer.MAX_VALUE;
                    for (int[] d : SIDES) {
                        int n = floor[i + d[0]][j + d[1]];
                        if (n != Integer.MIN_VALUE && top[i + d[0]][j + d[1]] == top[i][j]) low = Math.min(low, n);
                    }
                    if (low == Integer.MAX_VALUE || g <= low + 1) continue;
                    int x = cp.getMinBlockX() + i - 1, z = cp.getMinBlockZ() + j - 1;
                    if (built(level.getBlockState(at.set(x, g, z)))) continue;
                    BlockState under = level.getBlockState(at.set(x, g - 1, z));
                    if (!under.isSolidRender(level, at)) continue;  // never open the floor onto a cave
                    level.setBlock(at.set(x, g, z), water, FLAGS);
                    floor[i][j] = g - 1;
                    placed++;
                    changed = true;
                    EASED.increment();
                }
            }
            if (!changed) break;
        }
        return placed;
    }

    /** How far from a lake's shore a stream's channel is looked for. */
    private static final int STREAM_NEAR = 4;

    /** Whether a stream's channel runs within {@link #STREAM_NEAR} of a column, outside the lake. */
    private static boolean nearStream(int x, int z) {
        for (int dx = -STREAM_NEAR; dx <= STREAM_NEAR; dx += STREAM_NEAR) {
            for (int dz = -STREAM_NEAR; dz <= STREAM_NEAR; dz += STREAM_NEAR) {
                if (dx == 0 && dz == 0) continue;
                RiverNetwork.At b = RiverNetwork.at(x + dx, z + dz);
                if (!b.lake() && b.distance() != Double.MAX_VALUE && !b.sunk()) return true;
            }
        }
        return false;
    }

    /**
     * Takes the floor of a channel down to where the trace put it, where the noise left it standing over the water.
     * Only inside the flat bed, only by a few blocks, and never through anything a player or a structure put there.
     *
     * @return the new ground, or {@link Integer#MIN_VALUE} to leave the column alone
     */
    /**
     * The top blocks of a chunk's river floors, over the sea and at its level, with no pit and no bump a single block wide
     * (LEVEL_BEDS). The floor's humps are some six blocks across and half a block high: where the tip of one just reaches
     * into the next block it was one block standing alone, and where a hollow's just fell short, one block missing. Such a
     * tip goes with its neighbours; a hump, a pool or a stone that is more than a tip stays as drawn. The columns are read
     * from the river network alone, never from the neighbour chunk's blocks, so the two chunks at a border agree; each is
     * read once, and those past the border only beside water.
     */
    private static final class BedTops {
        private static final int NONE = Integer.MIN_VALUE;
        private final RiverNetwork.At[] at = new RiverNetwork.At[20 * 20];
        private final int x0, z0, sea;

        BedTops(ChunkPos cp, int sea) {
            this.x0 = cp.getMinBlockX();
            this.z0 = cp.getMinBlockZ();
            this.sea = sea;
        }

        /** What the network says of a column of the chunk, or of the two rings of columns round it (-2 to 17). */
        RiverNetwork.At at(int dx, int dz) {
            int k = (dx + 2) * 20 + dz + 2;
            RiverNetwork.At a = at[k];
            return a != null ? a : (at[k] = RiverNetwork.at(x0 + dx, z0 + dz));
        }

        /** The top block of the floor drawn for a river's column that holds water; NONE elsewhere. */
        private int drawn(int dx, int dz) {
            RiverNetwork.At a = at(dx, dz);
            if (a.distance() == Double.MAX_VALUE || a.sunk() || a.lake()) return NONE;
            int w = (int) Math.floor(a.water());
            if (a.floor() > w - 0.5) return NONE;
            return w <= sea ? Math.min(sea - 2, (int) Math.round(low(a)) - 1) : Math.min(w - 1, (int) Math.round(a.floor()) - 1);
        }

        /**
         * The floor of a river's column at the sea's level as far under the water laid there, which is the sea's, as it was
         * drawn under the river's own; a whole number of blocks deep but for the last digits of it is that many. A part of a
         * block counts as a whole one, as in the flat bed beside it ({@link #mouthTop}).
         */
        private double low(RiverNetwork.At a) {
            return sea - (a.water() - a.floor()) - 0.5 + LEVEL_SLACK;
        }

        /**
         * How high the ground at the side of a channel is to stand under the water, by the highest floor of a low river's own
         * bed next to it; a block under the water a column further out. NONE where no such bed is near.
         */
        int beside(int dx, int dz) {
            int top = NONE;
            boolean far = false;
            for (int k = 0; k < 4; k++) {
                int bx = dx + (k == 0 ? -1 : k == 1 ? 1 : 0), bz = dz + (k == 2 ? -1 : k == 3 ? 1 : 0);
                int t = drawn(bx, bz);
                if (t != NONE && at(bx, bz).shapedBed()) top = Math.max(top, t);
                else if (t == NONE && ringed(bx, bz)) far = true;
            }
            return top != NONE ? Math.min(top, sea - 2) : far ? sea - 2 : NONE;
        }

        /** Whether a column without a floor lies right beside a low river's own bed. */
        private boolean ringed(int dx, int dz) {
            for (int k = 0; k < 4; k++) {
                int bx = dx + (k == 0 ? -1 : k == 1 ? 1 : 0), bz = dz + (k == 2 ? -1 : k == 3 ? 1 : 0);
                if (drawn(bx, bz) != NONE && at(bx, bz).shapedBed()) return true;
            }
            return false;
        }

        /** The top block of the floor to lay at a column of the chunk that holds a river's water. */
        int laid(int dx, int dz) {
            RiverNetwork.At a = at(dx, dz);
            int w = (int) Math.floor(a.water());
            double floor = w <= sea ? low(a) : a.floor();
            int top = Math.min(w <= sea ? sea - 2 : w - 1, (int) Math.round(floor) - 1);
            return tipped(floor, top, drawn(dx - 1, dz), drawn(dx + 1, dz), drawn(dx, dz - 1), drawn(dx, dz + 1));
        }
    }

    /**
     * The top block of a floor drawn at {@code floor} and laid at {@code top}, its four neighbours' tops beside it
     * (MIN_VALUE for one that holds no river): one block up where three of them stand higher and the floor is less than
     * half a block short of it, one down where three lie lower and it reaches less than half a block into its own. Only
     * where two of the three are a single block off, so a column of a steep side or a tall stone is left alone.
     */
    static int tipped(double floor, int top, int... beside) {
        int higher = 0, lower = 0, oneUp = 0, oneDown = 0;
        for (int n : beside) {
            if (n == Integer.MIN_VALUE || n == top) continue;
            if (n > top) higher++; else lower++;
            if (n == top + 1) oneUp++; else if (n == top - 1) oneDown++;
        }
        double into = floor + 0.5 - Math.floor(floor + 0.5);
        if (higher >= 3 && oneUp >= 2 && into >= 0.5) return top + 1;
        return lower >= 3 && oneDown >= 2 && into < 0.5 ? top - 1 : top;
    }

    /** How much deeper than a whole number of blocks a mouth's water may be and still count as that many (LEVEL_BEDS). */
    private static final double LEVEL_SLACK = 1.0 / 512.0;

    /**
     * The top of the floor of a river's mouth (RIVER_SHAPES): as far under the sea's water as the river was drawn under
     * its own. The network carries a river's water down to the sea a few blocks under the sea's level (in the tall world
     * two under the line the sea's nodes stand at), and the fill brings it up to the sea's: a river drawn four blocks
     * deep held seven at its mouth, and ended in a step of three or four where its bed met a shallow sea floor.
     */
    private static int mouthBed(RiverNetwork.At a, int w, int sea, boolean inland) {
        // Over the sea's own floor (SEA_BEDS) the water over the drawn floor is the sea's, whose surface stands over
        // the river's drawn water: read against the river's, a floor drawn on a deep sea floor came out a sill.
        double over = !inland && WorldgenRevision.has(WorldgenRevision.SEA_BEDS) ? Math.max(a.water(), sea) : a.water();
        return mouthTop(a.floor(), over, w, WorldgenRevision.has(WorldgenRevision.LEVEL_BEDS));
    }

    /**
     * The top block of a mouth's floor drawn at {@code floor} under water drawn at {@code over}, whose top block is laid
     * at {@code w}. With {@code level} (LEVEL_BEDS) a depth of three blocks and the last digit of the arithmetic is three
     * blocks, where it was counted as four and the column came out a block deeper than the ones beside it.
     */
    static int mouthTop(double floor, double over, int w, boolean level) {
        double deep = level ? over - floor - LEVEL_SLACK : over - floor;
        return Math.max((int) Math.round(floor) - 1, w - (int) Math.ceil(Math.max(1.0, deep)));
    }

    private static int level(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int g, int w,
                             RiverNetwork.At a, int drawn) {
        // The bank ring counts too. The water is laid out to where the channel's own wall reaches the surface,
        // about a block past the flat bed, but the shave used to stop at the bed -- so every column in that ring
        // whose floor the noise left high was dropped, and the river got a ragged stair down both its sides.
        // That ring is a quarter of the channel, and it is exactly where the factor boost that pins the noise
        // has decayed to nothing.
        // The tall world's noise is laid out two and a half times as high, and so is how far it lifts a floor: a
        // quarter of the bed columns on K2's rivers stood five to seven blocks over their water and were dropped,
        // which read as a river broken off and starting again further down.
        if (g - w > Math.round(LEVEL_SHAVE * RiverNetwork.horizontal())) return Integer.MIN_VALUE;
        // The top of the floor nearest the drawn one: the floor's top block under it. It used to be the block the drawn
        // floor runs through, whose top stands up to a block over it -- half a block on average, a third of a rill.
        int bedY = Math.min(w - 1, drawn != Integer.MIN_VALUE ? drawn : WorldgenRevision.has(WorldgenRevision.DRAWN_BEDS)
                ? (int) Math.round(a.floor()) - 1 : (int) Math.floor(a.floor()));
        // A lake's shore taken down is a shelf under its water, not dug to the lake's bed: dug to the bed, it was a
        // trench along the shore with the ground left standing behind it a cliff above the water.
        // In a world with shelving shores (LAKE_SHELVES) as deep as the shelf allows this far in: a block at the edge.
        if (a.lake()) bedY = Math.max(bedY, Double.isNaN(a.shelf()) ? w - LAKE_SHELF : (int) a.shelf());
        if (bedY < level.getMinBuildHeight() + 1) return Integer.MIN_VALUE;
        // The floor of the channel has to be there to stand on -- a cave the carvers ran under the bed is stopped up,
        // where it was left as a crust across the river -- and everything over it has to be ours to take.
        if (!level.getBlockState(at.set(x, bedY, z)).isSolidRender(level, at) && !plug(level, at, x, bedY, z)) {
            return Integer.MIN_VALUE;
        }
        for (int y = bedY + 1; y <= g; y++) {
            if (built(level.getBlockState(at.set(x, y, z)))) return Integer.MIN_VALUE;
        }
        // A plant on the ground being taken away would be left standing in the air over the water.
        clearPlants(level, at, x, g + 1, z);
        for (int y = bedY + 1; y <= g; y++) {
            level.setBlock(at.set(x, y, z), Blocks.AIR.defaultBlockState(), FLAGS);
        }
        return bedY;
    }

    /**
     * Lays what a river leaves on its floor over the ground it was cut from: gravel with cobbles in the mountains,
     * sand with clay lower down, clay and sand under a lake, in patches a few blocks across. Only the natural ground a
     * channel was cut through is taken, the soil or the stone; a floor already of sediment, or anything a player put
     * there, is left. A wide river's floor is two blocks deep.
     *
     * <p>Only the soil used to be swapped. Wherever the cut went down to stone, or to one of the belt's own rocks, the
     * bed kept it: grey patches in the gravel, which read as holes in the river's floor.</p>
     */
    private static void sediment(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int g, int overSea,
                                 boolean lake, double half, byte kind) {
        double n = ValueNoise.noise(x, z, 5.0);
        BlockState lay;
        // In a world made since RIVER_BEDS a mountain river's floor is gravel and sand over the rock it cut, with the
        // rock itself showing in patches, as in a stream that runs on its bedrock. It used to be gravel and cobblestone:
        // a quarter of every river over twelve blocks above the sea -- in the tall world nearly all of them -- floored
        // with mortared rubble.
        boolean beds = WorldgenRevision.has(WorldgenRevision.RIVER_BEDS);
        if (lake && kind == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.BED_SILT) {
            lay = n > 0.3 ? Blocks.CLAY.defaultBlockState() : n < -0.4 ? Blocks.SAND.defaultBlockState() : Blocks.MUD.defaultBlockState();
        } else if (lake) lay = n > 0.1 ? Blocks.CLAY.defaultBlockState() : overSea > 12 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState();
        // BED_PROFILES: a bend's point bar is sand (more gravel among it in the hills), a torrent's bed mostly its bare
        // rock with gravel in the hollows. Only worlds made since then have either.
        else if (kind == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.BED_BAR) lay = overSea > 12
                ? (n < -0.35 ? Blocks.SAND.defaultBlockState() : Blocks.GRAVEL.defaultBlockState())
                : (n > 0.5 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState());
        else if (kind == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.BED_ROCK) lay = n > -0.15 ? null : Blocks.GRAVEL.defaultBlockState();
        // LEVEL_BEDS: a low river's deep line and its riffles have gravel among the sand, the slack water inside a bend mud.
        else if (kind == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.BED_GRAVELLY) lay = n > 0.15 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState();
        else if (kind == com.jeladastudios.ftsgeology.hydrology.RiverNetwork.BED_STILL) lay = n > 0.25 ? Blocks.CLAY.defaultBlockState() : n < -0.3 ? Blocks.SAND.defaultBlockState() : Blocks.MUD.defaultBlockState();
        else if (overSea > 12 && beds) lay = n > 0.45 ? null : n < -0.5 ? Blocks.SAND.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
        else if (overSea > 12) lay = n > 0.45 ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
        else lay = n > 0.4 ? Blocks.CLAY.defaultBlockState() : n < -0.55 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState();
        int deep = half >= 4.0 ? 2 : 1;
        for (int y = g; y > g - deep; y--) {
            BlockState was = level.getBlockState(at.set(x, y, z));
            // An ore the cut came down on is covered too: no ore shows on the surface, a river's floor included. The floor
            // dug to its drawn depth (DRAWN_BEDS) reached one in a column in seventy in the tall world's mountains.
            boolean ore = (was.is(net.minecraftforge.common.Tags.Blocks.ORES) || beds && looksLikeOre(was))
                    && WorldgenRevision.has(WorldgenRevision.DRAWN_BEDS);
            // Snow and ice the cut came down through are no floor for running water either (RIVER_BEDS): a snowy
            // valley's river ran over snow blocks, a fifth of its floor.
            boolean frozen = beds && (was.is(Blocks.SNOW_BLOCK) || was.is(Blocks.POWDER_SNOW) || was.is(BlockTags.ICE));
            if (!was.is(BlockTags.DIRT) && !was.is(BlockTags.BASE_STONE_OVERWORLD) && !was.is(BlockTags.TERRACOTTA)
                    && !was.is(Blocks.SANDSTONE) && !was.is(Blocks.RED_SANDSTONE) && !ore && !frozen) break;
            if (EruptionHandler.isPlayerPlaced(was)) break;
            // A patch of bare bedrock keeps its rock; soil, or an ore, there is still covered with gravel.
            BlockState put = lay != null ? lay : was.is(BlockTags.BASE_STONE_OVERWORLD) && !ore && !frozen ? null : Blocks.GRAVEL.defaultBlockState();
            if (put == null) break;
            // Sand and gravel fall: never over a hole.
            if (!level.getBlockState(at.set(x, y - 1, z)).isSolidRender(level, at)) break;
            level.setBlock(at.set(x, y, z), put, FLAGS);
        }
    }

    /**
     * The dry flat of a bend's point bar (RIVER_BANKS, BankProfile): its top laid with gravel, or near the sea sand with
     * gravel in patches ({@link BankProfile#barSand}), two blocks deep, and the plants on it cleared, where its ground
     * and the bar's lip (its block {@code lipY}) stand level with the river's own top block of water {@code w}. A column a
     * block over the water is the bank rising behind the bar, or a lip held up by higher water close by, and keeps its
     * ground: laid too, its gravel or sand showed on the riser through the snow, a block at a time. Only this column of
     * this chunk is read or changed. Snow lying on it stays, and a top of anything but soil, sand, gravel, bare rock or an
     * ore is left as it is.
     */
    private static void bar(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int w, int lipY, int overSea) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE || g != w || lipY != w) return;
        BlockState lay = com.jeladastudios.ftsgeology.hydrology.BankProfile.barSand(overSea, ValueNoise.noise(x, z, 5.0))
                ? Blocks.SAND.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
        int deep = 2;
        boolean laid = false;
        for (int y = g; y > g - deep; y--) {
            BlockState was = level.getBlockState(at.set(x, y, z));
            boolean ore = was.is(net.minecraftforge.common.Tags.Blocks.ORES) || looksLikeOre(was);
            if (!was.is(BlockTags.DIRT) && !was.is(BlockTags.SAND) && !was.is(Blocks.GRAVEL)
                    && !was.is(BlockTags.BASE_STONE_OVERWORLD) && !ore) break;
            if (EruptionHandler.isPlayerPlaced(was)) break;
            // Sand and gravel fall: never over a hole.
            if (!level.getBlockState(at.set(x, y - 1, z)).isSolidRender(level, at)) break;
            level.setBlock(at.set(x, y, z), lay, FLAGS);
            laid = true;
        }
        if (!laid) return;
        clearBarPlants(level, at, x, g + 1, z);
        BARS.increment();
    }

    /** How far under the water's top a strand's ground is brought up from, and how far over it it is still laid as a strand. */
    private static final int STRAND_FILL = 4, STRAND_OVER = 1;

    /**
     * A dry top in a river's own channel (LOOSE_RIVERS, {@link RiverNetwork.At#strand}): a bar or an islet laid with
     * gravel, near the sea with sand, two blocks deep and brought up to the water's top where the ground lies lower; the
     * middle of a broad islet, standing higher, keeps its soil and what grows on it. A stone is rock through and through,
     * one kind to a stone. Only this column of this chunk is read or changed.
     */
    private static int strand(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int w, int overSea, RiverNetwork.At a) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE || g < w - STRAND_FILL) return 0;
        boolean rock = a.bedKind() == RiverNetwork.BED_ROCK;
        if (g < w && !a.dryTop()) return 0;
        BlockState lay = strandOf(level.getSeed(), x, z, g, w, overSea, a);
        if (lay == null || !takes(level.getBlockState(at.set(x, g, z)))) return 0;
        int laid = 0;
        for (int y = Math.max(g, w); y > g - (rock ? 3 : 2); y--) {
            BlockState was = level.getBlockState(at.set(x, y, z));
            if (y > g ? !was.isAir() && was.getFluidState().isEmpty() && !TerrainProbe.isVegetation(was) : !takes(was)) break;
            // Sand and gravel fall: the lowest of them never over a hole.
            if (y <= g && !rock && !level.getBlockState(at.set(x, y - 1, z)).isSolidRender(level, at)) break;
            level.setBlock(at.set(x, y, z), lay, FLAGS);
            laid++;
        }
        if (laid == 0) return 0;
        clearBarPlants(level, at, x, Math.max(g, w) + 1, z);
        STRANDS.increment();
        return laid;
    }

    /**
     * What a dry top in a river's channel ({@link RiverNetwork.At#strand}) whose ground's top block is {@code g} is laid
     * with, the river's top block being {@code w}, {@code overSea} blocks over the sea; null where it keeps its soil. The
     * far view asks the same (TerrainMap).
     */
    public static BlockState strandOf(long seed, int x, int z, int g, int w, int overSea, RiverNetwork.At a) {
        if (a.bedKind() == RiverNetwork.BED_ROCK) return stoneOf(seed, x, z);
        if (g > w + STRAND_OVER) return null;
        // A block over the water an islet is half grown over.
        if (g > w && ValueNoise.noise(x + 811, z - 377, 4.0) > (a.dryTop() ? 0.0 : -0.3)) return null;
        return com.jeladastudios.ftsgeology.hydrology.BankProfile.barSand(overSea, ValueNoise.noise(x, z, 5.0) + a.gravel())
                ? Blocks.SAND.defaultBlockState() : Blocks.GRAVEL.defaultBlockState();
    }

    /** Whether a strand's gravel, sand or stone may take a block's place: the ground a channel was cut from, nobody's building. */
    private static boolean takes(BlockState was) {
        return (was.is(BlockTags.DIRT) || was.is(BlockTags.SAND) || was.is(Blocks.GRAVEL) || was.is(Blocks.CLAY)
                || was.is(BlockTags.BASE_STONE_OVERWORLD) || was.is(BlockTags.TERRACOTTA) || was.is(Blocks.SANDSTONE)
                || was.is(Blocks.RED_SANDSTONE) || was.is(net.minecraftforge.common.Tags.Blocks.ORES) || looksLikeOre(was))
                && !EruptionHandler.isPlayerPlaced(was);
    }

    /** The rock of the stone a column belongs to: one kind over every few blocks. */
    private static BlockState stoneOf(long seed, int x, int z) {
        double u = SeedHash.rand01(SeedHash.hash(seed, Math.floorDiv(x, 7), Math.floorDiv(z, 7), 0x570FL));
        return (u < 0.45 ? Blocks.STONE : u < 0.7 ? Blocks.ANDESITE : u < 0.88 ? Blocks.MOSSY_COBBLESTONE : Blocks.COBBLESTONE).defaultBlockState();
    }

    private static final LongAdder STRANDS = new LongAdder(), CANES = new LongAdder(), LOGS = new LongAdder();

    /** How many chunks in a hundred with a bar in them have a log washed up on it, and how long it is at the least and over that. */
    private static final double LOG_CHANCE = 0.3;
    private static final int LOG_LEAST = 3, LOG_OVER = 3;
    /** The noise over which reeds stand along a quiet river, and how far across a thicket of them is, blocks. */
    private static final double REED_FROM = 0.3, REED_WIDE = 11.0;

    /**
     * What stands and lies along a bent river (LOOSE_RIVERS) once the world has grown its plants: reeds on the sand and the
     * soil at the water's edge where the river is quiet and the winters mild, in thickets, and here and there a trunk the
     * river stripped of its bark and left on a bar. Each chunk lays its own: whether water stands beside a column is asked
     * of the network, and a trunk lies within the one chunk.
     */
    private static void dress(WorldGenLevel level, ChunkPos cp, BlockPos.MutableBlockPos at, int sea) {
        int x0 = cp.getMinBlockX(), z0 = cp.getMinBlockZ();
        boolean strands = false;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = x0 + dx, z = z0 + dz;
                RiverNetwork.At a = RiverNetwork.at(x, z);
                if (a.distance() == Double.MAX_VALUE || a.lake() || a.sunk() || a.water() < sea) continue;
                int w = (int) Math.floor(a.water());
                if (a.floor() <= w - 0.5) continue;
                strands |= a.dryTop() && a.bedKind() == RiverNetwork.BED_BAR;
                if (a.distance() > a.halfWidth() + 6.0 || ValueNoise.noise(x - 1201, z + 5507, REED_WIDE) < REED_FROM) continue;
                if (level.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1 < w - 1) continue;
                reed(level, at, x, z, w);
            }
        }
        if (strands) log(level, cp, at);
    }

    /** One stand of reeds at a column level with the river's top block {@code w}, where water stands beside it. */
    private static void reed(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int w) {
        long h = SeedHash.hash(level.getSeed(), x, z, 0x4EEDL);
        if (SeedHash.rand01(h) > 0.6) return;
        BlockState under = level.getBlockState(at.set(x, w, z));
        if (!under.is(BlockTags.SAND) && !under.is(BlockTags.DIRT)) return;
        BlockState was = level.getBlockState(at.set(x, w + 1, z));
        if (!was.isAir() && !(TerrainProbe.isVegetation(was) && was.canBeReplaced())) return;
        if (level.getBiome(at).value().getBaseTemperature() < 0.4F) return;
        boolean wet = false;
        for (int[] d : SIDES) {
            RiverNetwork.At n = RiverNetwork.at(x + d[0], z + d[1]);
            if (n.distance() == Double.MAX_VALUE || n.lake() || n.sunk() || (int) Math.floor(n.water()) != w || n.floor() > w - 0.5) continue;
            // A quick river tears them out.
            if (n.quick()) return;
            wet = true;
        }
        if (!wet) return;
        int tall = 1 + (int) (SeedHash.rand01(SeedHash.mix(h ^ 5)) * 3.0);
        for (int y = w + 1; y <= w + tall; y++) {
            BlockState s = level.getBlockState(at.set(x, y, z));
            if (!s.isAir() && !(TerrainProbe.isVegetation(s) && s.canBeReplaced())) break;
            level.setBlock(at, Blocks.SUGAR_CANE.defaultBlockState(), FLAGS);
            CANES.increment();
        }
    }

    /** One stripped trunk on a chunk's bar, lying more or less the way the river runs, if its whole length finds level ground. */
    private static void log(WorldGenLevel level, ChunkPos cp, BlockPos.MutableBlockPos at) {
        long h = SeedHash.hash(level.getSeed(), cp.x, cp.z, 0x10C5L);
        if (SeedHash.rand01(h) > LOG_CHANCE) return;
        for (int k = 1; k <= 12; k++) {
            long q = SeedHash.mix(h ^ k * 0x9E37L);
            int x = cp.getMinBlockX() + (int) (q & 15), z = cp.getMinBlockZ() + (int) (q >>> 4 & 15);
            RiverNetwork.At a = RiverNetwork.at(x, z);
            if (!a.dryTop() || a.bedKind() != RiverNetwork.BED_BAR) continue;
            boolean alongX = Math.abs(a.fx()) > Math.abs(a.fz()) ^ (q >>> 9 & 7) == 0;
            int n = LOG_LEAST + (int) ((q >>> 12 & 0xFFFF) % LOG_OVER);
            int top = TerrainProbe.groundY(level, x, z);
            if (top == Integer.MIN_VALUE || (alongX ? x + n - 1 >> 4 != cp.x : z + n - 1 >> 4 != cp.z)) continue;
            boolean lies = true;
            for (int i = 0; i < n && lies; i++) {
                int px = alongX ? x + i : x, pz = alongX ? z : z + i;
                BlockState under = level.getBlockState(at.set(px, top, pz)), was = level.getBlockState(at.set(px, top + 1, pz));
                lies = (under.is(BlockTags.SAND) || under.is(Blocks.GRAVEL)) && (was.isAir() || was.is(Blocks.SNOW))
                        && RiverNetwork.at(px, pz).dryTop();
            }
            if (!lies) continue;
            boolean cold = level.getBiome(at.set(x, top + 1, z)).value().getBaseTemperature() < 0.4F;
            BlockState trunk = (cold ? Blocks.STRIPPED_SPRUCE_LOG : Blocks.STRIPPED_OAK_LOG).defaultBlockState().setValue(
                    net.minecraft.world.level.block.RotatedPillarBlock.AXIS,
                    alongX ? net.minecraft.core.Direction.Axis.X : net.minecraft.core.Direction.Axis.Z);
            for (int i = 0; i < n; i++) level.setBlock(at.set(alongX ? x + i : x, top + 1, alongX ? z : z + i), trunk, FLAGS);
            LOGS.increment();
            return;
        }
    }

    /**
     * Clears the plants standing on a point bar from {@code y} up, as {@link #clearPlants} does, but a snow layer lying
     * on the bar stays: in a snowy valley the snow lies to the water's edge, on the gravel as on the grass.
     */
    private static void clearBarPlants(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int y, int z) {
        for (int k = y; k < y + 3; k++) {
            BlockState s = level.getBlockState(at.set(x, k, z));
            if (s.isAir() || s.is(Blocks.SNOW) || !TerrainProbe.isVegetation(s) || EruptionHandler.isPlayerPlaced(s)) return;
            level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
        }
    }

    private static final LongAdder BARS = new LongAdder();

    /**
     * An ore block of a mod that leaves it out of {@code forge:ores}: by its name. In a pack, other mods' ores stood bare
     * on river floors where the cut came down on them.
     */
    private static boolean looksLikeOre(BlockState s) {
        String path = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        return path.endsWith("_ore") || path.startsWith("ore_");
    }

    /**
     * The sea's floor beside a river's mouth laid with what a river brings down (RIVER_BEDS): sand, with clay and gravel
     * in patches, where the ground under the sea's water is soil. Only soil is taken, never anything a player put there.
     */
    private static void seaFloor(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int sea) {
        int y = sea - 1;
        int least = Math.max(level.getMinBuildHeight() + 1, sea - 40);
        BlockState s = level.getBlockState(at.set(x, y, z));
        if (!s.is(Blocks.WATER)) return;
        while (y > least) {
            s = level.getBlockState(at.set(x, y, z));
            if (!s.is(Blocks.WATER) && !seaPlant(s)) break;
            y--;
        }
        if (!s.is(BlockTags.DIRT) || EruptionHandler.isPlayerPlaced(s)) return;
        if (!level.getBlockState(at.set(x, y - 1, z)).isSolidRender(level, at)) return;
        double n = ValueNoise.noise(x, z, 5.0);
        BlockState lay = n > 0.4 ? Blocks.CLAY.defaultBlockState() : n < -0.55 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState();
        level.setBlock(at.set(x, y, z), lay, FLAGS);
        SEA_FLOORS.increment();
    }

    /**
     * Takes the plants out of the river after the world has grown them. The water goes in before the vegetation step,
     * and a patch of grass or flowers laid down after it could still leave a tuft standing at the water's level, in a
     * cube of water of its own, in the middle of the river. Run at the last step of generation: a plant at or under the
     * water's level in a channel is water, one standing on the water is air. A lily lies on the water where the wild plants
     * laid it (WILD_PLANTS), and stays.
     */
    public static void clearReeds(WorldGenLevel level, ChunkPos cp) {
        ServerLevel server = level.getLevel();
        if (TfcCompat.active() || !GeologyWorld.isOwn(server) || !RiverNetwork.ready()) return;
        if (!GeyserConfig.RIVERS.get() || !com.jeladastudios.ftsgeology.worldgen.terrain.RiverSystem.ourWater()) return;
        int sea = level.getSeaLevel();
        BlockState water = ModBlocks.RIVER_WATER.get().defaultBlockState();
        boolean lilies = WorldgenRevision.has(WorldgenRevision.WILD_PLANTS);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                int x = cp.getMinBlockX() + dx, z = cp.getMinBlockZ() + dz;
                // The water's top as the fill laid it, the mouth's included: a river at the sea stands at the sea's level.
                RiverNetwork.At a = RiverNetwork.at(x, z);
                if (a.distance() == Double.MAX_VALUE || a.sunk()) continue;
                int w = (int) Math.floor(a.water());
                if (a.floor() > w - 0.5) continue;
                if (w <= sea) w = sea - 1;
                for (int y = w - 3; y <= w + 1; y++) {
                    BlockState s = level.getBlockState(at.set(x, y, z));
                    if (!(TerrainProbe.isVegetation(s) || laidOver(s)) || !s.getFluidState().isEmpty()) continue;
                    BlockState under = level.getBlockState(at.set(x, y - 1, z));
                    boolean wetUnder = under.is(ModBlocks.RIVER_WATER.get());
                    at.set(x, y, z);
                    if (y <= w && (wetUnder || under.isSolidRender(level, at.below()))) {
                        // Running the river's way, as the water round it does, not a still block in a running river.
                        level.setBlock(at, water.setValue(RiverWaterFluid.FLOW, RiverWaterFluid.wayOf(a.fx(), a.fz())), FLAGS);
                        REEDS.increment();
                    } else if (y > w && wetUnder && !(lilies && s.is(Blocks.LILY_PAD))) {
                        level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
                        REEDS.increment();
                    }
                }
            }
        }
        if (WorldgenRevision.has(WorldgenRevision.LOOSE_RIVERS) && RiverNetwork.loose()) dress(level, cp, at, sea);
    }

    /**
     * A block another mod's decoration laid over the ground by its height, as it lay before the river was in: Burnt's
     * sulphur came down on the river's surface in lines across it, standing on the water. Not the game's own blocks
     * nor the mod's, and nothing with a block entity (a structure's chest, a machine).
     */
    public static boolean laidOver(BlockState s) {
        if (s.isAir() || s.hasBlockEntity()) return false;
        String ns = net.minecraftforge.registries.ForgeRegistries.BLOCKS.getKey(s.getBlock()).getNamespace();
        return !ns.equals("minecraft") && !ns.equals(com.jeladastudios.ftsgeology.GeysersMod.MODID);
    }

    /**
     * Water in a neck of a lake the grid missed ({@link RiverNetwork#lakeGap}): only where the ground lies under the
     * lake's water, on solid ground, and with each side either as high as the water or water itself, so nothing is
     * poured that could not be held.
     */
    /** A tunnel between two parts of a lake: how tall over its water, and the least rock it keeps over that. */
    private static final int TUNNEL_HEIGHT = 3, TUNNEL_ROOF = 2;

    /**
     * A column of the tunnel joining two parts of a lake under the ridge between them (LAKE_TUNNELS): the lake's water
     * a block deep at its level, air to the roof, the rock over it left standing. Nothing where the ground is open or
     * too thin for a roof: there the lake's own water lies, or the ridge is no ridge. Returns the blocks placed.
     */
    private static int tunnel(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int w, BlockState water) {
        int g = TerrainProbe.groundY(level, x, z);
        if (g == Integer.MIN_VALUE || g <= w) return 0;
        if (!level.getBlockState(at.set(x, w - 2, z)).isSolidRender(level, at) && !plug(level, at, x, w - 2, z)) return 0;
        // Where the ground over the water is too thin for a roof -- at the mouths, where the ridge comes down to the
        // lake -- the way is cut open to the sky, a short gorge into the cave.
        boolean open = g < w + TUNNEL_HEIGHT + TUNNEL_ROOF;
        int top = open ? g : w + TUNNEL_HEIGHT;
        BlockState air = open ? Blocks.AIR.defaultBlockState() : Blocks.CAVE_AIR.defaultBlockState();
        int laid = 0;
        for (int y = w - 1; y <= top; y++) {
            if (built(level.getBlockState(at.set(x, y, z)))) break;
            level.setBlock(at, y <= w ? water : air, FLAGS);
            laid++;
        }
        if (laid > 0) {
            if (open) clearPlants(level, at, x, top + 1, z);
            TUNNELLED.increment();
        }
        return laid;
    }

    private static final LongAdder TUNNELLED = new LongAdder();

    /**
     * Whether a lake's neck fills the column at ({@code x}, {@code z}) to {@code w}: its ground under that, solid, and
     * every side of it under the water the lake's or a neck's too. Off the ground, the same from either chunk.
     */
    private static boolean gapFills(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int w) {
        return gapFills(level, at, x, z, w, null);
    }

    /**
     * The top of the ground at a column: as it stands within the chunk {@code own}, and outside it as the generator lays
     * it, whatever that neighbour has built on it since. Everywhere as it stands where {@code own} is null.
     */
    private static int neckGround(WorldGenLevel level, int x, int z, ChunkPos own) {
        return own == null || inside(own, x, z) ? TerrainProbe.groundY(level, x, z)
                : com.jeladastudios.ftsgeology.worldgen.relief.StructureGround.laidTop(x, z);
    }

    private static boolean inside(ChunkPos own, int x, int z) {
        return x >> 4 == own.x && z >> 4 == own.z;
    }

    /** {@link #gapFills} with the ground by {@link #neckGround}: a neighbour chunk is asked nothing where {@code own} is given. */
    private static boolean gapFills(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int w, ChunkPos own) {
        int g = neckGround(level, x, z, own);
        if (g == Integer.MIN_VALUE || g >= w) return false;
        if ((own == null || inside(own, x, z)) && !level.getBlockState(at.set(x, g, z)).isSolidRender(level, at)) return false;
        for (int[] d : SIDES) {
            int nx = x + d[0], nz = z + d[1];
            if (neckGround(level, nx, nz, own) >= w) continue;
            if (RiverNetwork.at(nx, nz).lake() || !Double.isNaN(RiverNetwork.lakeGap(nx, nz))) continue;
            return false;
        }
        return true;
    }

    private static int fillGap(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int w, BlockState water) {
        if (!gapFills(level, at, x, z, w)) return 0;
        int g = TerrainProbe.groundY(level, x, z);
        int laid = 0;
        for (int y = g + 1; y <= w; y++) {
            BlockState was = level.getBlockState(at.set(x, y, z));
            if (!was.isAir() && was.getFluidState().isEmpty() && !TerrainProbe.isVegetation(was)) break;
            level.setBlock(at, water, FLAGS);
            laid++;
        }
        if (laid > 0) {
            clearPlants(level, at, x, g + laid + 1, z);
            GAPS.increment();
        }
        return laid;
    }

    /**
     * Stops up a hollow under a channel's floor with the rock under it, so the floor at {@code y} is solid. A cave the
     * carvers ran along under a river left the ground over it as a crust; the water was dropped there, and the crust
     * stood across the river as a bar of grass. Only down to a few blocks, and never through what a player built.
     */
    private static boolean plug(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int y, int z) {
        int bottom = y;
        int least = Math.max(level.getMinBuildHeight() + 1, y - PLUG_DEEP);
        while (bottom > least && !level.getBlockState(at.set(x, bottom, z)).isSolidRender(level, at)) bottom--;
        BlockState under = level.getBlockState(at.set(x, bottom, z));
        if (!under.isSolidRender(level, at) || built(under)) return false;
        for (int k = bottom + 1; k <= y; k++) {
            if (built(level.getBlockState(at.set(x, k, z)))) return false;
        }
        BlockState fill = under.is(BlockTags.BASE_STONE_OVERWORLD) ? under : Blocks.STONE.defaultBlockState();
        for (int k = bottom + 1; k <= y; k++) level.setBlock(at.set(x, k, z), fill, FLAGS);
        PLUGGED.increment();
        return true;
    }

    /**
     * Brings the ground under the water at the side of a low river's channel up to {@code want}, the top of the floor laid
     * next to it, with what it is of. {@code top} is the water's top block.
     */
    private static void shallow(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int top, int want) {
        int g = top;
        while (g >= want - SIDE_FILL && (level.getBlockState(at.set(x, g, z)).is(Blocks.WATER) || seaPlant(level.getBlockState(at)))) g--;
        if (g >= want || g < want - SIDE_FILL) return;
        BlockState bed = level.getBlockState(at.set(x, g, z));
        if (!bed.isSolidRender(level, at) || built(bed)) return;
        for (int y = g + 1; y <= want; y++) level.setBlock(at.set(x, y, z), bed, FLAGS);
        // A weed cut off at its root goes with it.
        for (int y = want + 1; y <= top && seaPlant(level.getBlockState(at.set(x, y, z))); y++) level.setBlock(at, Blocks.WATER.defaultBlockState(), FLAGS);
        RAISED.increment();
    }

    /** The sea's water at a river's side, from its top down to the ground, made the river's (see {@link #EDGE}). */
    private static void sides(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int top, BlockState run) {
        for (int y = top; y > top - RECLAIM_DEPTH && y > level.getMinBuildHeight(); y--) {
            BlockState s = level.getBlockState(at.set(x, y, z));
            if (s.is(Blocks.WATER) || seaPlant(s)) {
                level.setBlock(at, run, FLAGS);
                SIDES_TAKEN.increment();
                continue;
            }
            if (s.isAir() && y == top) continue;
            break;
        }
    }

    private static final LongAdder SIDES_TAKEN = new LongAdder();

    /** A plant of the sea, standing in vanilla water of its own. */
    private static boolean seaPlant(BlockState s) {
        return s.is(Blocks.SEAGRASS) || s.is(Blocks.TALL_SEAGRASS) || s.is(Blocks.KELP) || s.is(Blocks.KELP_PLANT);
    }

    /** Clears plants standing from {@code y} up, a few blocks at most. */
    private static void clearPlants(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int y, int z) {
        for (int k = y; k < y + 3; k++) {
            BlockState s = level.getBlockState(at.set(x, k, z));
            if (s.isAir() || !TerrainProbe.isVegetation(s) || EruptionHandler.isPlayerPlaced(s)) return;
            level.setBlock(at, Blocks.AIR.defaultBlockState(), FLAGS);
        }
    }

    /** How far from a river's first point its bore may be sunk, blocks. */
    private static final int BORE_REACH = 3;

    /**
     * The spring bores of a chunk's rivers (CLEAN_FLANKS), at most one to a river, once its water is laid. Asked of every column
     * near a river's first point, seven to nine of them bored side by side, a sieve of shafts fifty blocks deep. Which
     * column is bored is told from the river network alone ({@link #boreOf}), so every chunk by a spring names the same
     * one, and the chunk that holds it sinks it.
     */
    private static int springs(WorldGenLevel level, ChunkPos cp, BlockPos.MutableBlockPos at, BlockState water) {
        int placed = 0;
        // A river's first point may be listed twice, by two squares of the network.
        java.util.Set<Long> bored = new java.util.HashSet<>();
        for (RiverNetwork.Head head : RiverNetwork.headsNear(cp.getMinBlockX() + 8, cp.getMinBlockZ() + 8, 12.0 + BORE_REACH)) {
            long bore = boreOf((int) Math.round(head.x()), (int) Math.round(head.z()));
            int x = BlockPos.getX(bore), z = BlockPos.getZ(bore);
            if (bore == NO_BORE || x >> 4 != cp.x || z >> 4 != cp.z || !bored.add(bore)) continue;
            int g = TerrainProbe.groundY(level, x, z);
            if (g == Integer.MIN_VALUE || !level.getBlockState(at.set(x, g + 1, z)).is(ModBlocks.RIVER_WATER.get())) continue;
            placed += spring(level, at, x, z, g, water);
        }
        return placed;
    }

    private static final long NO_BORE = Long.MIN_VALUE;

    /**
     * The column a river's bore is sunk in: the nearest to its first point that lies in its channel and not in the
     * outermost columns of its chunk, so that every side the bore is asked for is the chunk's own; {@link #NO_BORE}
     * where there is none.
     */
    private static long boreOf(int hx, int hz) {
        for (int d2 = 0; d2 <= BORE_REACH * BORE_REACH; d2++) {
            for (int dx = -BORE_REACH; dx <= BORE_REACH; dx++) {
                for (int dz = -BORE_REACH; dz <= BORE_REACH; dz++) {
                    int x = hx + dx, z = hz + dz;
                    if (dx * dx + dz * dz != d2 || edgeColumn(x) || edgeColumn(z)) continue;
                    RiverNetwork.At a = RiverNetwork.at(x, z);
                    if (a.inChannel() && !a.lake() && !a.sunk()) return BlockPos.asLong(x, 0, z);
                }
            }
        }
        return NO_BORE;
    }

    /** Whether a coordinate is that of a chunk's first or last row. */
    private static boolean edgeColumn(int v) {
        return (v & 15) == 0 || (v & 15) == 15;
    }

    /**
     * The mouth a river rises from: one block wide, running well under the bed, so that the water is seen to come
     * out of the ground rather than to begin in a puddle. It stops above the first thing that is not solid, so a
     * spring never opens into a cave.
     */
    private static int spring(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int z, int g,
                              BlockState water) {
        long hash = SeedHash.hash(level.getSeed(), x, z, 0x5B10L);
        int want = SPRING_DEEP + (int) (SeedHash.rand01(hash) * SPRING_VARY);
        int floor = level.getMinBuildHeight() + 2;
        // Down only while the next block is rock with rock under it and rock on all four sides. The bore used to
        // take the last solid block over a cave and stand its water on the cave's roof with nothing under it, and a
        // bore running down beside a cave had a wall of water standing open to it.
        int deepest = g;
        while (deepest > g - want && deepest - 1 > floor && sealed(level, at, x, deepest - 1, z)) {
            deepest--;
        }
        if (g - deepest < SPRING_LEAST) return 0;
        int placed = 0;
        for (int y = g; y >= deepest; y--) {
            if (built(level.getBlockState(at.set(x, y, z)))) break;
            level.setBlock(at.set(x, y, z), water, FLAGS);
            placed++;
        }
        if (placed > 0) SPRINGS.increment();
        return placed;
    }

    /**
     * Whether a block where a channel is being cut was put there by people: a structure's planks, bricks, doors and the
     * like, or anything holding contents. At generation nothing is a player's, and the rest is ground to be cut: a rock
     * or a raw deposit another mod laid down under the river, which no list here names. Read as anything not known
     * for ground, a deposit under the bed kept its whole column out of the shave: a pillar of grass up to the water's
     * level in the middle of the river. Worlds made before keep the old reading.
     */
    private static boolean built(BlockState s) {
        if (!WorldgenRevision.has(WorldgenRevision.RIVER_DEPOSITS)) return EruptionHandler.isPlayerPlaced(s);
        return EruptionHandler.isWorked(s) || s.hasBlockEntity();
    }

    /** Whether a block of the bore can hold water: solid itself, and solid under it and on every side. */
    private static boolean sealed(WorldGenLevel level, BlockPos.MutableBlockPos at, int x, int y, int z) {
        if (!level.getBlockState(at.set(x, y, z)).isSolidRender(level, at)) return false;
        if (!level.getBlockState(at.set(x, y - 1, z)).isSolidRender(level, at)) return false;
        for (int[] d : SIDES) {
            if (!level.getBlockState(at.set(x + d[0], y, z + d[1])).isSolidRender(level, at)) return false;
        }
        return true;
    }
}
