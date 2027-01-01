// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.block.GeyserNozzleBlock;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.eruption.GeyserClass;
import com.jeladastudios.ftsgeology.eruption.GeyserCone;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.concurrent.atomic.LongAdder;

/**
 * Small block geysers by the hot springs (worlds since {@code WorldgenRevision.BLOCK_GEYSERS}): a geyser_nozzle cone a
 * few blocks high on a flat of sinter, a small one (Beehive's small neighbours, Strokkur's size) on a three by three step,
 * a middling one (Lone Star) on a nine by nine stepped flat. On silica ground only: carbonate water bubbles, it does not
 * spout.
 *
 * <h2>Where</h2>
 * The places are a lattice of the world's own, one at the most in each 32-block square, kept to the middle sixteen of
 * it, so no two are ever closer than sixteen blocks; a spring built near one, between eight and thirty blocks off, builds
 * it if its dice and its ground allow. The same place comes out the same whichever spring asks first, or both.
 */
public final class BlockGeysers {

    private BlockGeysers() {}

    static final int CELL = 32, MARGIN = 8, JITTER = 16;
    /** How near a spring a place may be, blocks: not on its pool, not out of sight of it. */
    static final int NEAREST = 8, FURTHEST = 30;
    /** The chance a place of the lattice has a geyser, and that one is middling. */
    static final double CHANCE = 0.4, MEDIUM_SHARE = 0.3;

    /** The chance in a world with geothermal fields (THERMAL_FIELDS), whose geysers stand in the fields alone. */
    static final double THICK_CHANCE = 0.8;

    private static final long SALT = 0xB10C6E75L;
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final LongAdder SMALL = new LongAdder(), MEDIUM = new LongAdder(), REFUSED = new LongAdder();

    /** For the cost readout. */
    public static String summary() {
        return "block geysers: " + SMALL.sum() + " small, " + MEDIUM.sum() + " middling, " + REFUSED.sum() + " places refused";
    }

    /**
     * The lattice's place in the square cx, cz: {x, z, class}, or null where it has none.
     */
    static int[] place(long seed, int cx, int cz) {
        double roll = SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT));
        if (roll >= THICK_CHANCE) return null;
        int x = cx * CELL + MARGIN + (int) (SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT + 1)) * JITTER);
        int z = cz * CELL + MARGIN + (int) (SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT + 2)) * JITTER);
        // The geysers stand in the geothermal fields alone, so closer there (THERMAL_FIELDS).
        if (roll >= CHANCE && !com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.on(x, z)) return null;
        int cls = SeedHash.rand01(SeedHash.hash(seed, cx, cz, SALT + 3)) < MEDIUM_SHARE ? GeyserClass.MEDIUM : GeyserClass.SMALL;
        return new int[]{x, z, cls};
    }

    /**
     * Builds the lattice's geysers near a spring just built at x, z.
     *
     * @return how many were built
     */
    public static int nearSpring(ServerLevel level, int x, int z) {
        int built = 0;
        for (int cx = Math.floorDiv(x - FURTHEST, CELL); cx <= Math.floorDiv(x + FURTHEST, CELL); cx++) {
            for (int cz = Math.floorDiv(z - FURTHEST, CELL); cz <= Math.floorDiv(z + FURTHEST, CELL); cz++) {
                int[] p = place(level.getSeed(), cx, cz);
                if (p == null) continue;
                double d = Math.hypot(p[0] - x, p[1] - z);
                if (d < NEAREST || d > FURTHEST) continue;
                if (build(level, p[0], p[1], p[2])) {
                    built++;
                    (p[2] == GeyserClass.MEDIUM ? MEDIUM : SMALL).increment();
                    com.jeladastudios.ftsgeology.util.Diagnostics.info("Block geyser at {},{}: {}", p[0], p[1],
                            p[2] == GeyserClass.MEDIUM ? "middling" : "small");
                }
            }
        }
        return built;
    }

    /** How far the flat round a block geyser reaches: three by three, nine by nine. */
    static int reach(int cls) {
        return cls == GeyserClass.MEDIUM ? 4 : 1;
    }

    /** How high the steps stand over the mouth's ground at this distance, as {@link GeyserCone#profile}: halves are slabs. */
    static double step(int cls, double d) {
        if (cls == GeyserClass.SMALL) return d <= 1.5 ? 0.5 : 0.0;
        if (d <= 1.5) return 1.5;
        if (d <= 2.3) return 1.0;
        if (d <= 3.3) return 0.5;
        return 0.0;
    }

    /**
     * Of the lattice's places on a field's floor, the share that keeps its geyser where the floor is full
     * (GEYSER_FIELDS); it falls with the floor to none at its edge. A spring by itself on a mountain has none.
     */
    static final double FIELD_SHARE = 0.5;
    /** The same in a world with geothermal fields (THERMAL_FIELDS). */
    static final double THICK_SHARE = 0.9;
    /** How far round a place the land is read for a slope, and the most it may rise or fall there (GEYSER_FIELDS). */
    static final int SLOPE_REACH = 8, SLOPE_MOST = 3;

    /**
     * Whether a place keeps its geyser in a world made with GEYSER_FIELDS. Geysers crowd a few fields on a basin's floor,
     * as Yellowstone holds half the world's: the floor's depth ({@link GeothermalBasin#springFloor}) sets the odds. The
     * slope is read off the land as the generator lays it, eight places round at {@link #SLOPE_REACH}: a geyser's flat
     * fitted on a ledge of a steep meadow read as a thing set down on the hill.
     */
    static boolean inField(ServerLevel level, int x, int z) {
        double floor = GeothermalBasin.springFloor(level, x, z);
        if (floor <= 0.0) return false;
        if (SeedHash.rand01(SeedHash.hash(level.getSeed(), x, z, SALT + 11))
                >= (com.jeladastudios.ftsgeology.worldgen.relief.ThermalFields.on(x, z) ? THICK_SHARE : FIELD_SHARE) * floor) return false;
        return mapSpread(level, x, z, SLOPE_REACH) <= SLOPE_MOST;
    }

    /**
     * The most the land rises or falls among eight places round x, z at a distance, blocks: the ground as it stands where
     * its chunk is loaded, else as the generator lays it. On the server's thread the generator's answer is its light
     * tiles' (ServerThreadGround), smoother than the land: a mountainside read four blocks of fall where it had eleven.
     */
    static int mapSpread(ServerLevel level, int x, int z, int reach) {
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int k = 0; k < 8; k++) {
            double a = k * Math.PI / 4;
            int px = x + (int) Math.round(reach * Math.cos(a)), pz = z + (int) Math.round(reach * Math.sin(a));
            boolean loaded = com.jeladastudios.ftsgeology.util.Loaded.at(level, px, pz);
            // A pool's or a stream's bed is not the land's slope.
            if (loaded && TerrainProbe.hasFluidAbove(level, px, pz)) continue;
            int g = loaded ? StepClear.bareY(level, px, pz) : Integer.MIN_VALUE;
            if (g == Integer.MIN_VALUE) g = ExplosionCraters.exactTop(level, px, pz);
            if (g == Integer.MIN_VALUE) continue;
            lo = Math.min(lo, g);
            hi = Math.max(hi, g);
        }
        return hi < lo ? 0 : hi - lo;
    }

    /** Builds one if the ground here takes it: flat, dry, natural, silica. */
    static boolean build(ServerLevel level, int x, int z, int cls) {
        try (LiftedSteps steps = LiftedSteps.open(level, false, x, z)) {
            return lay(level, x, z, cls);
        }
    }

    private static boolean lay(ServerLevel level, int x, int z, int cls) {
        int r = reach(cls);
        for (int dx = -r - 2; dx <= r + 2; dx += r + 2) {
            for (int dz = -r - 2; dz <= r + 2; dz += r + 2) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x + dx, z + dz)) return refused();
            }
        }
        // Carbonate water does not spout: no geyser on a travertine country.
        if (ThermalDeposit.travertine(level, x, z)) return refused();
        // GEYSER_FIELDS: on a field's floor only, fewer there, and not on a mountainside's ledge.
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.GEYSER_FIELDS)
                && !inField(level, x, z)) return refused();
        int g = StepClear.bareY(level, x, z);
        if (g == Integer.MIN_VALUE || g <= level.getSeaLevel() + 1) return refused();
        if (level.getBlockState(new BlockPos(x, g + 1, z)).is(ModBlocks.GEYSER_NOZZLE.get())) return false;   // built already
        if (RiverNetwork.ready() && RiverNetwork.at(x, z).within(6.0)) return refused();
        if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.reserved(x, z, r + 2)) return refused();
        if ((ExplosionCraters.near(level, x, z, r + 2) || com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.near(level, x, z, r + 2)) || GiantPools.near(level, x, z, r + 2)) return refused();
        for (int dx = -r - 1; dx <= r + 1; dx++) {
            for (int dz = -r - 1; dz <= r + 1; dz++) {
                int gg = StepClear.bareY(level, x + dx, z + dz);
                if (gg == Integer.MIN_VALUE || TerrainProbe.hasFluidAbove(level, x + dx, z + dz)) return refused();
                // FITTED_SPRINGS: a step of one at the most, all the way round: its mound stood on a wall downhill.
                int most = Math.max(Math.abs(dx), Math.abs(dz)) <= 1 || HotSpringSites.fitted() ? 1 : 2;
                if (Math.abs(gg - g) > most) return refused();
                BlockState s = level.getBlockState(new BlockPos(x + dx, gg, z + dz));
                if (s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s) || s.is(Blocks.BEDROCK)
                        || s.is(ModBlocks.HOT_SPRING.get()) || s.is(ModBlocks.GEYSER_NOZZLE.get())) return refused();
            }
        }
        HotSpringSites.clearCanopy(level, x, z, r + 2);
        StepClear.disc(level, x, z, r + 3);
        SteamVents.clear(level, x, z, r + 3);
        // CONE_SHAPES: a middling one's flat drawn out downhill and lobed, out to the edge of the ground read for it.
        GeyserShape shape = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CONE_SHAPES) ? GeyserShape.at(level, x, z) : null;
        int span = shape != null && cls == GeyserClass.MEDIUM ? r + 2 : r;
        for (int dx = -span; dx <= span; dx++) {
            for (int dz = -span; dz <= span; dz++) {
                double d = shape == null ? Math.sqrt(dx * dx + dz * dz) : shape.distance(dx, dz);
                // A ragged edge to the middling one's flat, as GeyserPlatform's.
                if (cls == GeyserClass.MEDIUM && d > r + 0.6 * (SeedHash.rand01(SeedHash.hash(level.getSeed(), x + dx, z + dz, SALT + 7)) - 0.3)) continue;
                int cx = x + dx, cz = z + dz;
                int gg = StepClear.bareY(level, cx, cz);
                // Past the ground read for the flat: only level, dry, the land's own.
                if (Math.max(Math.abs(dx), Math.abs(dz)) > r + 1) {
                    if (gg == Integer.MIN_VALUE || Math.abs(gg - g) > 1 || TerrainProbe.hasFluidAbove(level, cx, cz)) continue;
                    BlockState gs = level.getBlockState(new BlockPos(cx, gg, cz));
                    if (gs.hasBlockEntity() || EruptionHandler.isPlayerPlaced(gs) || gs.is(Blocks.BEDROCK)) continue;
                }
                StepClear.clear(level, cx, gg, cz, 3);
                BlockPos ground = new BlockPos(cx, gg, cz);
                boolean crust = d > r * 0.6 && SeedHash.rand01(SeedHash.hash(level.getSeed(), cx, cz, SALT + 8)) < 0.3;
                level.setBlock(ground, (crust ? ModBlocks.SINTER_CRUST.get() : ModBlocks.SINTER.get()).defaultBlockState(), FLAGS);
                if (dx == 0 && dz == 0) continue;
                double h = step(cls, d);
                int full = (int) Math.floor(h);
                boolean slab = h - full >= 0.5;
                int y = gg + 1;
                for (; y <= g + full; y++) {
                    BlockPos p = new BlockPos(cx, y, cz);
                    if (!level.getBlockState(p).isAir()) break;
                    level.setBlock(p, ModBlocks.SINTER.get().defaultBlockState(), FLAGS);
                }
                if (slab && y == g + full + 1 && level.getBlockState(new BlockPos(cx, y, cz)).isAir()) {
                    level.setBlock(new BlockPos(cx, y, cz), ModBlocks.SINTER_SLAB.get().defaultBlockState(), FLAGS);
                }
            }
        }
        // The cone itself: a mound and a lip for a small one, a mound, a throat and a lip for a middling one.
        BlockState nozzle = ModBlocks.GEYSER_NOZZLE.get().defaultBlockState();
        GeyserNozzleBlock.Part[] parts = cls == GeyserClass.MEDIUM
                ? new GeyserNozzleBlock.Part[]{GeyserNozzleBlock.Part.MOUND, GeyserNozzleBlock.Part.THROAT, GeyserNozzleBlock.Part.LIP}
                : new GeyserNozzleBlock.Part[]{GeyserNozzleBlock.Part.MOUND, GeyserNozzleBlock.Part.LIP};
        for (int i = 0; i < parts.length; i++) {
            BlockPos p = new BlockPos(x, g + 1 + i, z);
            BlockState s = level.getBlockState(p);
            if (!s.isAir() && !TerrainProbe.isVegetation(s) && !s.is(Blocks.SNOW)) return refused();
            level.setBlock(p, nozzle.setValue(GeyserNozzleBlock.PART, parts[i]), FLAGS);
        }
        // CONE_SHAPES: its edge fading into the land, a strip of crust on downhill.
        if (shape != null) shape.fade(level, x, z, cls == GeyserClass.MEDIUM ? r + 0.3 : 1.6);
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BLOCK_GEYSER_PIPES)) pipe(level, x, g, z, cls);
        return true;
    }

    /** How deep a block geyser's pipe goes under its mouth's ground, by class: 12 to 16 for a small one, 16 to 20 for a middling one. */
    static int pipeDepth(long seed, int x, int z, int cls) {
        return (cls == GeyserClass.MEDIUM ? 16 : 12) + (int) (SeedHash.rand01(SeedHash.hash(seed, x, z, SALT + 9)) * 5);
    }

    /**
     * The pipe under a block geyser (BLOCK_GEYSER_PIPES), for the look of it: a column of water from the block under its
     * mouth's ground down {@link #pipeDepth} blocks, a small pocket at its foot (a plus a block high under a small one,
     * three by three and two high under a middling one), every open side round it skinned in sinter first, so it stands
     * closed and Flowing Fluids has nowhere to run it out to. The mouth's ground over it is the neck. The geyser plays on
     * its own clock as before; nothing reads the pipe. Stops short where it meets bedrock, a block entity or a player's
     * block, and is not laid at all under six blocks.
     */
    static void pipe(ServerLevel level, int x, int g, int z, int cls) {
        int bottom = Math.max(g - pipeDepth(level.getSeed(), x, z, cls), level.getMinBuildHeight() + 6);
        java.util.List<BlockPos> cells = new java.util.ArrayList<>();
        BlockPos foot;
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.NATURAL_PIPES)) {
            // Wandering a block or so off its column and back (NaturalPipe), top down to the first block it may not take.
            java.util.List<BlockPos> course = NaturalPipe.course(level.getSeed(), x, z, bottom, g - 1, false,
                    x - 2, x + 2, z - 2, z + 2);
            int stop = Integer.MIN_VALUE;
            for (BlockPos p : course) if (!fits(level.getBlockState(p))) stop = Math.max(stop, p.getY());
            for (int i = course.size() - 1; i >= 0; i--) if (course.get(i).getY() > stop) cells.add(course.get(i));
            if (g - 1 - Math.max(stop + 1, bottom) + 1 < 6) return;
            foot = cells.get(cells.size() - 1);
        } else {
            for (int y = g - 1; y >= bottom; y--) {
                BlockPos p = new BlockPos(x, y, z);
                if (!fits(level.getBlockState(p))) break;
                cells.add(p);
            }
            if (cells.size() < 6) return;
            foot = cells.get(cells.size() - 1);
        }
        int r = cls == GeyserClass.MEDIUM ? 1 : 0;
        for (int dy = 0; dy <= (cls == GeyserClass.MEDIUM ? 1 : 0); dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (dx == 0 && dz == 0) continue;
                    if (r == 0 && dx != 0 && dz != 0) continue;           // a plus under a small one
                    BlockPos p = foot.offset(dx, dy, dz);
                    if (fits(level.getBlockState(p))) cells.add(p);
                }
            }
        }
        java.util.Set<Long> in = new java.util.HashSet<>();
        for (BlockPos p : cells) in.add(p.asLong());
        BlockState skin = ModBlocks.SINTER.get().defaultBlockState();
        for (BlockPos p : cells) {
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos q = p.relative(d);
                if (in.contains(q.asLong())) continue;
                BlockState s = level.getBlockState(q);
                if (!(s.isAir() || !s.getFluidState().isEmpty() || TerrainProbe.isVegetation(s))) continue;
                if (s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s) && s.getFluidState().isEmpty()) continue;
                if (!s.getFluidState().isEmpty()) level.setBlock(q, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(s));
                level.setBlock(q, skin, FLAGS);
            }
        }
        BlockState water = Blocks.WATER.defaultBlockState();
        for (int i = cells.size() - 1; i >= 0; i--) {
            BlockPos p = cells.get(i);
            BlockState was = level.getBlockState(p);
            // Its own still water stays as it is: taken up and laid again, a finite-water mod had it twice.
            if (was.is(Blocks.WATER) && was.getFluidState().isSource()) continue;
            if (!was.getFluidState().isEmpty()) level.setBlock(p, Blocks.AIR.defaultBlockState(), com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(was));
            level.setBlock(p, water, FLAGS);
        }
    }

    /** Whether the pipe may take this block: not bedrock, a block entity or a player's. */
    private static boolean fits(BlockState s) {
        return !s.is(Blocks.BEDROCK) && !s.hasBlockEntity() && !(EruptionHandler.isPlayerPlaced(s) && s.getFluidState().isEmpty());
    }

    private static boolean refused() {
        REFUSED.increment();
        return false;
    }
}
