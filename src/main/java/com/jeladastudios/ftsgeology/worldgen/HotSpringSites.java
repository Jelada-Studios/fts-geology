// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.worldgen;

import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.SiteDice;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.blockentity.SpringSourceBlockEntity;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.hydrology.RiverNetwork;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import java.util.List;
import static com.jeladastudios.ftsgeology.worldgen.RetrogenHandler.*;
import static com.jeladastudios.ftsgeology.worldgen.SurfaceFeatures.*;

/** Hot spring systems: siting, terraces, plumbing, and the thermal bands and halo around the pools. */
public final class HotSpringSites {

    private HotSpringSites() {}

    /** No neighbour shape updates: at the edge of the loaded area they load the next chunk on the server thread. */
    private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    /** How far past its widest edge a pool keeps from an old explosion crater's reach. */
    private static final int CRATER_GAP = 6;

    /** How far from a pool's centre its bands, halo, canopy clearing and runoff reach. */
    private static final int POOL_REACH = 56;

    /** How far a spring keeps from open lava, across; a volcano's lake had pools on its very rim. */
    private static final int LAVA_CLEARANCE = 16;

    /** Is there lava within {@code range} across and eight up or down of here? A bounded box, since springs are rare. */
    static boolean lavaNear(ServerLevel level, int x, int y, int z, int range) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -range; dx <= range; dx++) {
            for (int dz = -range; dz <= range; dz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x + dx, z + dz)) continue;
                for (int dy = -8; dy <= 8; dy++) {
                    if (level.getBlockState(m.set(x + dx, y + dy, z + dz)).getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return true;
                }
            }
        }
        return false;
    }

    /** Builds a hot spring system here: one broad pool on the flat, a terrace chain on a slope. */
    public static boolean placeHotSpringAt(ServerLevel level, int x, int z) {
        return placeHotSpringAt(level, x, z, HotSpringShape.MAX_STAGE);
    }

    /** Over a channel or a lake of the river network, or a few blocks from one. */
    private static boolean besideRiver(int x, int z) {
        if (!RiverNetwork.ready()) return false;
        RiverNetwork.At a = RiverNetwork.at(x, z);
        return a.within(4.0);
    }

    /** Says at debug level why a site was turned down, so a country with no springs can be read from the log. */
    static boolean refused(int x, int z, String why) {
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Hot spring site at {},{} refused: {}", x, z, why);
        REFUSALS.computeIfAbsent(why.startsWith("relief") ? "relief" : why, k -> new java.util.concurrent.atomic.LongAdder()).increment();
        return false;
    }

    /** A natural cored geyser turned down for what stands round it (SPRING_SPACING), counted with the springs' refusals. */
    static void geyserRefused(int x, int z, String why) {
        com.jeladastudios.ftsgeology.GeysersMod.LOGGER.debug("Geyser site at {},{} refused: {}", x, z, why);
        REFUSALS.computeIfAbsent("geyser: " + why, k -> new java.util.concurrent.atomic.LongAdder()).increment();
    }

    /** Counted for the cost readout: why the sites asked were turned down, and how many got a spring. */
    private static final java.util.Map<String, java.util.concurrent.atomic.LongAdder> REFUSALS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.LongAdder PLACED = new java.util.concurrent.atomic.LongAdder();

    public static String summary() {
        StringBuilder sb = new StringBuilder("hot spring sites: ").append(PLACED.sum()).append(" placed, ")
                .append(HotSpringShape.rills()).append(" overflowing into water, ").append(GIANTS.sum()).append(" giant, ")
                .append(TWINS.sum()).append(" twins (").append(TWINS_REFUSED.sum()).append(" turned down)");
        REFUSALS.forEach((k, v) -> sb.append(", ").append(v.sum()).append(' ').append(k));
        return sb.toString();
    }

    /**
     * @param stage how old the springs come out; the generator always asks for a finished one. In worlds made since
     *              SEEDED_SITES the system is built with dice of its own, from the world's seed and where it is.
     */
    public static boolean placeHotSpringAt(ServerLevel level, int x, int z, int stage) {
        return placeHotSpringAt(level, x, z, stage, 0);
    }

    /**
     * {@link #placeHotSpringAt(ServerLevel, int, int, int)} at a stage the chunk's claim fixed (SPRING_SPACING), its
     * neighbours having kept their distance from that stage's reach; the system's own dice still roll a stage where they
     * did, and it is let go, so the rest of them fall as before. 0: the stage the dice give.
     */
    static boolean placeHotSpringAt(ServerLevel level, int x, int z, int stage, int fixedStage) {
        return placeHotSpringAt(level, x, z, stage, fixedStage, null);
    }

    /**
     * {@link #placeHotSpringAt(ServerLevel, int, int, int, int)} for the spring of a chunk's claim (SPRING_SPACING): its
     * terraces and twin are held to the claim ({@link Claim}), so they are settled against the neighbours' springs by
     * the seed alone. Null: no claim, as for a spring a command or a volcano places.
     */
    static boolean placeHotSpringAt(ServerLevel level, int x, int z, int stage, int fixedStage, Claim claim) {
        if (!com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SEEDED_SITES)) {
            return placeSystem(level, x, z, stage, fixedStage, claim);
        }
        net.minecraft.util.RandomSource before = SiteDice.hold(SiteDice.seeded(level.getSeed(), x, z, SPRING_DICE));
        boolean placed;
        try {
            placed = placeSystem(level, x, z, stage, fixedStage, claim);
        } finally {
            SiteDice.release(before);
        }
        // Its small geysers, once the pools are down so none stands on one (BLOCK_GEYSERS): dice of their own, the
        // spring's untouched.
        if (placed && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BLOCK_GEYSERS)) {
            BlockGeysers.nearSpring(level, x, z);
        }
        return placed;
    }

    /**
     * The claim a chunk's spring is built under (SPRING_SPACING): the chunks' dice, the chunk, and whether its system may
     * lay a terrace chain (outside Yellowstone's basins; there a slope gets one pool, so the basins' crowded sites need
     * keep no chain's room). Its later pools, the terraces down the slope and a twin, are asked of it
     * ({@link SpringClaims#allows}) before any block is read: in its own system's reach, which the neighbours that went
     * after keep off, and off the systems of those that went before. Two springs' systems are then settled by the seed
     * whichever chunk is built first; before, a terrace or a twin fell outside the claim, and whether it or a neighbour's
     * pool was built hung on which came first, the one laid second turned down by the blocks of the other.
     */
    record Claim(SpringClaims.Chunks chunks, int cx, int cz, boolean chains) {
        boolean allows(int x, int z, int stage) {
            return SpringClaims.allows(chunks, cx, cz, x, z, SpringClaims.reach(stage));
        }
    }

    /**
     * How far everything a claimed spring system may build reaches from its site (SPRING_SPACING), blocks, pure of the
     * seed and the place: its pool's reach; with chains, the farthest a terrace may stand on the ground held round the
     * chunk ({@link #onHeldGround(int, int, int, int)}) and a terrace's reach; with a twin to come (the stage and the site's
     * die for one), the twin's distance and reach. Never past {@link SpringClaims#MAX_SYSTEM}; a later pool past what is
     * returned is not built.
     */
    static int systemReach(long seed, int cx, int cz, int[] site, int stage, boolean chains) {
        int r = SpringClaims.reach(stage);
        if (chains) {
            int from = -SURFACE_REACH * 16 + POOL_REACH, to = SURFACE_REACH * 16 + 15 - POOL_REACH;
            int box = SpringClaims.boxReach(site[0], site[1], cx * 16 + from, cx * 16 + to, cz * 16 + from, cz * 16 + to);
            r = Math.max(r, box + SpringClaims.reach(Math.min(3, stage)));
        }
        if (stage == TWIN_STAGE && twinsOn() && twinRoll(seed, site[0], site[1])) {
            r = Math.max(r, twinGap(TWIN_STAGE) + 1 + SpringClaims.reach(TWIN_STAGE));
        }
        return Math.min(r, SpringClaims.MAX_SYSTEM);
    }

    /** How far a twin's middle is from its first's: the two pools' widest wobbled edges and two blocks between. */
    static int twinGap(int stage) {
        return 2 * (int) Math.ceil(HotSpringShape.radiusFor(stage) * 1.34) + 2;
    }

    /** Whether the world's big basin pools may come in twos (TWIN_POOLS). */
    private static boolean twinsOn() {
        return HotSpringShape.springForm() && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.TWIN_POOLS);
    }

    /** The share of a basin's single stage three pools that get a twin. */
    static final double TWIN_SHARE = 0.35;

    /**
     * The stage a pair is built at: three, some fifteen blocks across each, as Doublet Pool's two are small beside Grand
     * Prismatic. A stage four pair would reach past the ground the site's chunk holds round it.
     */
    static final int TWIN_STAGE = 3;

    private static final long TWIN_SALT = 0x7D0B1E7A11L;

    /** A die of the site's own, from the seed: the spring's dice are left as they fell. */
    static boolean twinRoll(long seed, int x, int z) {
        return SeedHash.rand01(SeedHash.hash(seed, x, z, TWIN_SALT)) < TWIN_SHARE;
    }

    /** Twins built and twins turned down, for the cost readout. */
    private static final java.util.concurrent.atomic.LongAdder TWINS = new java.util.concurrent.atomic.LongAdder(),
            TWINS_REFUSED = new java.util.concurrent.atomic.LongAdder(), GIANTS = new java.util.concurrent.atomic.LongAdder();

    /**
     * The twin of the pool at x, z: as big, across the way the first spills, its edge a few blocks off the first one's
     * widest so the two never run into each other; on the same level of ground, or none.
     */
    private static SpringSourceBlockEntity twin(ServerLevel level, int x, int z, int centre, int stage,
                                                List<SpringSourceBlockEntity> own, Claim claim) {
        double side = (SeedHash.hash(level.getSeed(), x, z, TWIN_SALT + 1) & 1) == 0 ? Math.PI / 2 : -Math.PI / 2;
        double b = SpringForm.flowBearing(level, x, z, stage) + side;
        int gap = twinGap(stage);
        int tx = x + (int) Math.round(Math.cos(b) * gap), tz = z + (int) Math.round(Math.sin(b) * gap);
        int tg = StepClear.bareY(level, tx, tz);
        // The twin's own reach, not a terrace chain's: its edge, apron and colours.
        int twinReach = crackClearance(stage) + SpringForm.apronReach(stage) + 22;
        // SPRING_SPACING: the claim first, by the seed alone, so the twin and a neighbour's pool never hang on which came first.
        String why = claim != null && !claim.allows(tx, tz, stage) ? "a neighbour's claim"
                : !onHeldGround(x, z, tx, tz, twinReach) ? "held ground"
                : !areaLoaded(level, (tx - twinReach) >> 4, (tz - twinReach) >> 4, (tx + twinReach) >> 4, (tz + twinReach) >> 4) ? "unloaded"
                : tg == Integer.MIN_VALUE ? "no ground" : Math.abs(tg - centre) > 2 ? "a different level " + (tg - centre)
                : TerrainProbe.hasFluidAbove(level, tx, tz) ? "water" : besideRiver(tx, tz) ? "a river"
                : lavaNear(level, tx, tg, tz, LAVA_CLEARANCE) ? "lava"
                : (ExplosionCraters.near(level, tx, tz, crackClearance(stage) + CRATER_GAP) || com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.near(level, tx, tz, crackClearance(stage) + CRATER_GAP)) ? "a crater"
                : GiantPools.near(level, tx, tz, crackClearance(stage) + CRATER_GAP) ? "a giant pool"
                : com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.reserved(tx, tz, crackClearance(stage)) ? "Yellowstone's named ground"
                // SPRING_SPACING: not on a neighbour's pool, its first's left out.
                : SurfaceFeatures.spaced() && springBuiltNear(level, tx, tz, spacingReach(stage), crackClearance(stage), own, true) ? "built pool near"
                : null;
        SpringSourceBlockEntity be = why == null ? openSpringAt(level, tx, tz, stage, stage) : null;
        if (be == null) com.jeladastudios.ftsgeology.util.Diagnostics.info("Twin hot pool at {},{} beside {},{} turned down: {}", tx, tz, x, z,
                why == null ? "no pool could be built" : why);
        if (be == null && ("built pool near".equals(why) || "a neighbour's claim".equals(why))) refused(tx, tz, why);
        (be != null ? TWINS : TWINS_REFUSED).increment();
        if (be != null) com.jeladastudios.ftsgeology.util.Diagnostics.info("Twin hot pool at {},{} beside {},{}, stage {}; vent {}, water {}, built stage {}",
                tx, tz, x, z, stage, be.vent(), be.waterLine(), be.stage());
        return be;
    }

    /** Names a giant pool's dice among everything else rolled from the world's seed. */
    private static final long GIANT_DICE = 0x61A47900L;

    /**
     * A giant pool here (GIANT_POOLS), Grand Prismatic: a spring at {@link HotSpringShape#GIANT_STAGE} on its own dice,
     * on flat dry ground clear of water, rivers, lava and explosion craters. {@code named}: one of a named place's, which
     * stands where it is whatever the ground does; since FITTED_SPRINGS another wants level ground, and where a giant has
     * none a smaller pool takes its place.
     */
    public static boolean placeGiantAt(ServerLevel level, int x, int z, boolean named) {
        // Stage 5 is SpringForm's alone: the older pool builder makes it a stage four pool that saves itself as five.
        if (!HotSpringShape.springForm()) return refused(x, z, "giant: not in this world");
        net.minecraft.util.RandomSource before = SiteDice.hold(SiteDice.seeded(level.getSeed(), x, z, GIANT_DICE));
        try {
            return placeGiant(level, x, z, named);
        } finally {
            SiteDice.release(before);
        }
    }

    /** Why a giant's pool cannot stand here (no ground, the sea, water, ice, a river), or null where it can. */
    private static String giantGround(ServerLevel level, int x, int z, int stage) {
        int centre = StepClear.bareY(level, x, z);
        if (centre == Integer.MIN_VALUE) return "giant: no ground";
        if (centre <= level.getSeaLevel() + 2) return "giant: at sea level";
        int reach = crackClearance(stage) + 4;
        for (int dx = -reach; dx <= reach; dx += 2) {
            for (int dz = -reach; dz <= reach; dz += 2) {
                if (dx * dx + dz * dz > reach * reach) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE) return "giant: a cliff edge or open air";
                if (TerrainProbe.hasFluidAbove(level, x + dx, z + dz)) return "giant: water";
                BlockPos top = new BlockPos(x + dx, g, z + dz);
                // A glacier on the valley's floor gives way to it since FITTED_SPRINGS (meltGlacier); a frozen lake does not.
                if (level.getBlockState(top).is(BlockTags.ICE)
                        && !(fitted() && level.getFluidState(top.below()).isEmpty())) return "giant: ice";
                if ((dx & 3) == 0 && (dz & 3) == 0 && besideRiver(x + dx, z + dz)) return "giant: a river";
            }
        }
        return null;
    }

    /** The share of a giant's ground that may be pits and puddles for it to close them, and the deepest it closes, blocks. */
    static final double PITS_MOST = 0.06;
    private static final int PIT_DEEP = 24;

    /**
     * Closes the few small holes in a giant pool's level ground (FITTED_SPRINGS): a cave's mouth, a pothole or a puddle of
     * a few columns, which the deposit of so great a spring fills. The land itself was found level on the generator's map,
     * and one hole a block wide turned the pool down. Where the holes are many, deep or a river's, nothing is touched.
     */
    private static void closePits(ServerLevel level, int x, int z, int stage) {
        int reach = crackClearance(stage) + 4 + 8;
        java.util.List<int[]> pits = new java.util.ArrayList<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        int area = 0;
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (dx * dx + dz * dz > reach * reach) continue;
                area++;
                int px = x + dx, pz = z + dz, g = StepClear.bareY(level, px, pz), land = ExplosionCraters.mapTop(level, px, pz);
                // A frozen puddle's ice reads as ground: its floor is under the ice and the water.
                boolean frozen = false;
                int top = g;
                while (g != Integer.MIN_VALUE && land - g <= PIT_DEEP) {
                    BlockState s = level.getBlockState(m.set(px, g, pz));
                    if (!(s.is(BlockTags.ICE) && !glacier(s)) && !(frozen && !s.getFluidState().isEmpty())) break;
                    frozen = true;
                    g--;
                }
                if (!frozen && g >= land - 2 && !TerrainProbe.hasFluidAbove(level, px, pz)) continue;
                if (g == Integer.MIN_VALUE || land - g > PIT_DEEP || besideRiver(px, pz)) return;
                pits.add(new int[]{px, pz, g, land, Math.max(top, g + 1)});
            }
        }
        if (pits.size() > PITS_MOST * area) return;
        for (int[] p : pits) {
            for (int y = p[2] + 1; y <= Math.max(p[3], p[4]); y++) {
                m.set(p[0], y, p[1]);
                // Its water first, on its own: a mod that moves water would push it out over the land round it.
                if (!level.getFluidState(m).isEmpty() || y > p[3]) {
                    level.setBlock(m, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(),
                            com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
                }
                if (y <= p[3]) level.setBlock(m, net.minecraft.world.level.block.Blocks.GRAVEL.defaultBlockState(), 2 | 16);
            }
        }
    }

    /** A glacier's ice, as the snow line's hollows are filled with: packed or blue, never a frozen lake's. */
    private static boolean glacier(net.minecraft.world.level.block.state.BlockState s) {
        return s.is(net.minecraft.world.level.block.Blocks.PACKED_ICE) || s.is(net.minecraft.world.level.block.Blocks.BLUE_ICE);
    }

    /** The deepest a glacier's ice is taken for under its top, blocks: thicker than any is laid. */
    private static final int GLACIER_DEEP = 8;

    /** The glacier's ice under a giant pool's ground melted out, down to the gravel it lay on (FITTED_SPRINGS). */
    private static void meltGlacier(ServerLevel level, int x, int z, int stage) {
        int reach = crackClearance(stage) + 4;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                if (dx * dx + dz * dz > reach * reach) continue;
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE) continue;
                for (int k = 0; k < GLACIER_DEEP; k++) {
                    // Any ice: loose blocks of plain ice lie on a glacier too, and a frozen lake was refused before.
                    if (level.getBlockState(m.set(x + dx, g - k, z + dz)).is(BlockTags.ICE)) {
                        level.setBlock(m, net.minecraft.world.level.block.Blocks.GRAVEL.defaultBlockState(), 2 | 16);
                    }
                }
            }
        }
    }

    /** How much the generator's ground under a giant's pool, out to its widest edge, rises and falls. */
    private static int giantRelief(ServerLevel level, int x, int z, int stage) {
        int r = crackClearance(stage) - 2, lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int dx = -r; dx <= r; dx += 3) {
            for (int dz = -r; dz <= r; dz += 3) {
                if (dx * dx + dz * dz > r * r) continue;
                int g = ExplosionCraters.mapTop(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE) continue;
                lo = Math.min(lo, g);
                hi = Math.max(hi, g);
            }
        }
        return hi - lo;
    }

    /** The most the ground under a giant's pool may rise and fall, blocks: a basin's gentle slope, not a bank. */
    static final int GIANT_RELIEF = 10;

    /** Where round its place a giant may stand, tried in turn: the place itself and eight blocks off it each way. */
    private static final int[][] GIANT_OFFSETS = {{0, 0}, {8, 0}, {-8, 0}, {0, 8}, {0, -8}};

    /** The first of a giant's places round its site with level ground under all of it, or null (FITTED_SPRINGS). */
    static int[] giantLevel(Ground ground, int x, int z, int radius) {
        for (int[] o : GIANT_OFFSETS) {
            if (rise(ground, x + o[0], z + o[1], poolReach(radius), LEVEL_GIANT) <= LEVEL_GIANT) return new int[]{x + o[0], z + o[1]};
        }
        return null;
    }

    private static boolean placeGiant(ServerLevel level, int x0, int z0, boolean named) {
        int stage = HotSpringShape.GIANT_STAGE;
        if (!areaLoaded(level, (x0 - POOL_REACH - 8) >> 4, (z0 - POOL_REACH - 8) >> 4, (x0 + POOL_REACH + 8) >> 4, (z0 + POOL_REACH + 8) >> 4))
            return refused(x0, z0, "giant: an unloaded chunk within pool reach");
        // The flattest of a few places round the site by the generator's map, the first of equals: on a basin's slope the
        // site itself often stands on the steeper side of a hollow. Read off the map, not the blocks, so what was built
        // round it first (a spring, a tree's collar, another mod's water) never moves it.
        int x = x0, z = z0, best = Integer.MAX_VALUE;
        boolean server = level.getServer() != null && level.getServer().isSameThread();
        if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.enterExact();
        try {
            for (int[] o : GIANT_OFFSETS) {
                int r = giantRelief(level, x0 + o[0], z0 + o[1], stage);
                if (r < best) {
                    best = r;
                    x = x0 + o[0];
                    z = z0 + o[1];
                }
            }
        } finally {
            if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.exitExact();
        }
        if (best > GIANT_RELIEF && !(fitted() && !named)) return refused(x0, z0, "giant: broken ground");
        if (fitted() && !named) {
            if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.enterExact();
            try {
                closePits(level, x0, z0, stage);
            } finally {
                if (server) com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround.exitExact();
            }
            int[] at = giantLevel(standing(level), x0, z0, GiantPools.radiusAt(level, x0, z0));
            if (at == null) {
                refused(x0, z0, "giant: a slope");
                return placeSystem(level, x0, z0, HotSpringShape.MAX_STAGE, HotSpringShape.MAX_STAGE, null, true);
            }
            x = at[0];
            z = at[1];
        }
        String why = giantGround(level, x, z, stage);
        if (why != null) return refused(x0, z0, why);
        int centre = StepClear.bareY(level, x, z);
        int reach = crackClearance(stage) + 4;
        if (lavaNear(level, x, centre, z, LAVA_CLEARANCE)) return refused(x, z, "giant: lava near");
        if ((ExplosionCraters.near(level, x, z, reach) || com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.near(level, x, z, reach))) return refused(x, z, "giant: an explosion crater");
        // SPRING_SPACING: not over a pool already standing. The springs round keep off a giant's ground whether it is built
        // or not (GiantPools.near), so this finds only what came of something else.
        if (SurfaceFeatures.spaced() && springBuiltNear(level, x, z, spacingReach(stage), crackClearance(stage), List.of()))
            return refused(x, z, "built pool near");
        if (fitted()) meltGlacier(level, x, z, stage);
        SpringSourceBlockEntity be = openSpringAt(level, x, z, stage, stage);
        if (be == null) return false;
        int rills = layRills(level, List.of(be));
        PLACED.increment();
        GIANTS.increment();
        com.jeladastudios.ftsgeology.util.Diagnostics.info("Giant hot pool at {},{}: {} cells, water {}, relief {}, {} running on into water; vent {}, stage {}",
                x, z, be.poolCells().length, be.waterLine(), best, rills, be.vent(), be.stage());
        return true;
    }

    /** Names a hot spring site's dice among everything else rolled from the world's seed. */
    private static final long SPRING_DICE = 0x5CA1D1CEL;

    /**
     * Whether a pool here stays on the ground its site was held for: the chunks round the site's own that retrogen
     * waits to have loaded (RetrogenHandler.SURFACE_REACH). A chain of terraces stepping down a slope past them ended
     * wherever the loaded ground did, which hung on where the players were.
     */
    private static boolean onHeldGround(int x, int z, int px, int pz) {
        return onHeldGround(x, z, px, pz, POOL_REACH);
    }

    /** {@link #onHeldGround(int, int, int, int)} for a pool reaching {@code reach} blocks from its middle. */
    private static boolean onHeldGround(int x, int z, int px, int pz, int reach) {
        int cx = x >> 4, cz = z >> 4;
        return (px - reach) >> 4 >= cx - SURFACE_REACH && (px + reach) >> 4 <= cx + SURFACE_REACH
                && (pz - reach) >> 4 >= cz - SURFACE_REACH && (pz + reach) >> 4 <= cz + SURFACE_REACH;
    }

    private static boolean placeSystem(ServerLevel level, int x, int z, int stage, int fixedStage, Claim claim) {
        return placeSystem(level, x, z, stage, fixedStage, claim, false);
    }

    /** @param onGiants whether it stands on the ground kept for a giant pool that had no level place there */
    private static boolean placeSystem(ServerLevel level, int x, int z, int stage, int fixedStage, Claim claim, boolean onGiants) {
        // FITTED_SPRINGS: level ground close by first, a smaller pool where there is none, or no spring.
        int widest = HotSpringShape.MAX_STAGE;
        if (fitted()) {
            int[] at = levelPlace(level, x, z, fixedStage > 0 ? fixedStage : Math.min(stage, HotSpringShape.MAX_STAGE), claim);
            if (at == null) return refused(x, z, "a slope under the pool");
            x = at[0];
            z = at[1];
            widest = at[2];
        }
        // Refuse unsuitable ground outright: shorelines, open water, cliff edges.
        int centre = StepClear.bareY(level, x, z);
        if (centre == Integer.MIN_VALUE) return refused(x, z, "no ground");
        if (centre <= level.getSeaLevel() + 2) return refused(x, z, "at sea level");   // no beaches, no sea floor
        if (centre <= level.getMinBuildHeight() + 8) return refused(x, z, "at the world floor");

        int scan = 8;
        int lo = centre, hi = centre;
        for (int dx = -scan; dx <= scan; dx++) {
            for (int dz = -scan; dz <= scan; dz++) {
                int g = StepClear.bareY(level, x + dx, z + dz);
                if (g == Integer.MIN_VALUE) return refused(x, z, "a cliff edge or open air");
                if (TerrainProbe.hasFluidAbove(level, x + dx, z + dz)) return refused(x, z, "a lake or the sea");
                // A frozen lake reads as ground: its ice is solid, and springs came up through it on the mountains.
                if (level.getBlockState(new BlockPos(x + dx, g, z + dz)).is(BlockTags.ICE)) return refused(x, z, "ice");
                if ((dx & 3) == 0 && (dz & 3) == 0 && besideRiver(x + dx, z + dz)) return refused(x, z, "a river or a lake");
                lo = Math.min(lo, g);
                hi = Math.max(hi, g);
            }
        }
        int relief = hi - lo;
        // Up to 12 blocks of relief is allowed; broken ground gets a terrace chain. The foot of a big volcano and
        // the fan below it are all slope and foothill, and springs sit on that in terraces (Hakone), so more is
        // allowed out to a hundred blocks past the mountain.
        int reliefCap = com.jeladastudios.ftsgeology.volcano.VolcanoField.largeMargin(level, x, z) < 100 ? 18 : 12;
        if (relief > reliefCap) return refused(x, z, "relief " + relief);
        // Not beside a lava lake or over one: the water would be steam.
        if (lavaNear(level, x, centre, z, LAVA_CLEARANCE)) return refused(x, z, "lava near");

        // Layout: one broad pool on the flat or anywhere in a geothermal basin, a chain of smaller
        // terraces on a slope (Pamukkale), each a little lower than the one above.
        double basinHere = com.jeladastudios.ftsgeology.tectonics.HotspotMap
                .basinStrength(level, x, z);
        boolean inBasin = basinHere > 0.2;
        // SPRING_SPACING: a claim that keeps no room for a chain (a Yellowstone basin's) gets its one pool on a slope too.
        boolean terraced = !inBasin && relief >= 6 && (claim == null || claim.chains());
        int terraces = terraced ? 2 + SiteDice.of(level).nextInt(3) : 1;

        // Downhill as an angle from the gradient, nudged at each step so a chain follows the hill.
        int gxPlus = StepClear.bareY(level, x + scan, z);
        int gxMinus = StepClear.bareY(level, x - scan, z);
        int gzPlus = StepClear.bareY(level, x, z + scan);
        int gzMinus = StepClear.bareY(level, x, z - scan);
        double bearing = Math.atan2(gzMinus - gzPlus, gxMinus - gxPlus);
        if (gxPlus == gxMinus && gzPlus == gzMinus) {
            bearing = SiteDice.of(level).nextDouble() * Math.PI * 2;   // dead flat: any way will do
        }

        int placed = 0;
        int px = x, pz = z;
        int ground = centre, waterY = centre - 1;       // recessed: water sits BELOW the rim
        BlockPos firstBed = null;

        // A finished system comes out at stage two, three or four, three in ten, four in ten and three in ten (SPRING_FORM):
        // always four, every pool in a country was the same wide one.
        if (HotSpringShape.springForm() && stage == HotSpringShape.MAX_STAGE) stage = rollStage(SiteDice.of(level));
        // SPRING_SPACING: the stage the chunk's claim was made for, its neighbours spaced by it.
        if (fixedStage > 0) stage = fixedStage;
        stage = Math.min(stage, widest);
        // How old a pool here may get; the chain spacing comes from the same number, so terraces never overlap.
        int chainStage = terraced ? Math.min(3, stage) : stage;
        int matureR = HotSpringShape.radiusFor(chainStage);

        String why = "no pool could be built";
        boolean held = com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SEEDED_SITES);
        List<SpringSourceBlockEntity> built = new java.util.ArrayList<>();
        boolean spaced = SurfaceFeatures.spaced();
        for (int i = 0; i < terraces; i++) {
            if (held && !onHeldGround(x, z, px, pz)) { why = "the edge of the ground held for it"; break; }
            // SPRING_SPACING: a terrace past the first keeps to its claim, settled by the seed before a block is read.
            if (claim != null && i > 0 && !claim.allows(px, pz, chainStage)) { why = "a neighbour's claim"; break; }
            // A pool that would reach into an unloaded chunk ends the chain rather than loading it.
            if (!areaLoaded(level, (px - POOL_REACH) >> 4, (pz - POOL_REACH) >> 4,
                    (px + POOL_REACH) >> 4, (pz + POOL_REACH) >> 4)) { why = "an unloaded chunk within pool reach"; break; }
            // Not into an old explosion crater's water or rim (EXPLOSION_CRATERS): the pool and its shelf would cut it.
            if ((ExplosionCraters.near(level, px, pz, crackClearance(chainStage) + CRATER_GAP) || com.jeladastudios.ftsgeology.worldgen.relief.HotCrust.near(level, px, pz, crackClearance(chainStage) + CRATER_GAP))) { why = "an explosion crater"; break; }
            // Nor onto a giant pool's ground (GIANT_POOLS), built or not, so neither depends on which came first.
            if (!onGiants && GiantPools.near(level, px, pz, crackClearance(chainStage) + CRATER_GAP)) { why = "a giant pool"; break; }
            // SPRING_SPACING: nor onto a pool already standing, a neighbour's or one a quake opened, nor over a cored
            // geyser's cone or flat; the chain's own are left out.
            if (spaced && springBuiltNear(level, px, pz, spacingReach(chainStage), crackClearance(chainStage), built, true)) {
                why = "built pool near";
                break;
            }
            // Every pool is a mineral water line run to maturity: the same builder as after a quake.
            SpringSourceBlockEntity be = openSpringAt(level, px, pz, chainStage, stage);
            if (be != null) {
                placed++;
                built.add(be);
            }
            // Step downhill clear of this pool's widest wobbled edge, with bearing and stride varied so
            // the chain wanders.
            int stride = (int) Math.ceil(matureR * 1.34) * 2 + 2 + SiteDice.of(level).nextInt(4);
            bearing += (SiteDice.of(level).nextDouble() - 0.5) * 0.9;
            px += (int) Math.round(Math.cos(bearing) * stride);
            pz += (int) Math.round(Math.sin(bearing) * stride);
            int nextGround = StepClear.bareY(level, px, pz);
            if (nextGround == Integer.MIN_VALUE) break;
            // Each pool sits one under its own ground; the chain stops where the hill does.
            if (nextGround >= ground) break;
            ground = nextGround;
            waterY = nextGround - 1;
            if (waterY <= lo - 6) break;
        }
        if (placed == 0) return refused(x, z, why);
        // Now and then a big pool in a basin gets a twin beside it, across its overflow (TWIN_POOLS), as Doublet Pool.
        SpringSourceBlockEntity twin = null;
        if (placed == 1 && !terraced && chainStage == TWIN_STAGE && twinsOn() && twinRoll(level.getSeed(), x, z) && built.get(0).vent() != null) {
            twin = twin(level, x, z, centre, chainStage, built, claim);
            if (twin != null) placed++;
        }
        int rills = layRills(level, built);
        // The twin's overflow on its own: as one chain the first pool's would be aimed at it.
        if (twin != null) rills += layRills(level, List.of(twin));
        PLACED.increment();
        // Logged so the stage distribution can be counted; the first pool's vent, water line and the stage it grew to after,
        // so two pools cutting into each other can be found from the log.
        SpringSourceBlockEntity first = built.get(0);
        com.jeladastudios.ftsgeology.util.Diagnostics.info(
                "Hot spring at {},{}: {} pool(s), stage {}, relief {}, basin {}, {} running on into water; vent {}, water {}, built stage {}",
                x, z, placed, chainStage, relief, String.format("%.2f", basinHere), rills,
                first.vent(), first.waterLine(), first.stage());
        return true;
    }

    /**
     * The overflow of each pool of a system that spills into standing water, run to it as a thin stream (SPRING_RILLS):
     * every way is found first, with the whole chain built, and only then laid, so no stream is taken for the water the
     * next one runs into and none runs where a lower terrace was still to be built.
     *
     * @return how many pools got one
     */
    private static int layRills(ServerLevel level, List<SpringSourceBlockEntity> built) {
        if (com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.active() || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SPRING_RILLS)) return 0;
        List<HotSpringShape.Rill> ways = new java.util.ArrayList<>();
        for (int i = 0; i < built.size(); i++) {
            SpringSourceBlockEntity be = built.get(i);
            long[] below = i + 1 < built.size() ? built.get(i + 1).poolCells() : null;
            // A pool's level rim (SPRING_FORM) spills the way its colours run.
            BlockPos vent = be.vent();
            HotSpringShape.Rill r = HotSpringShape.springForm() && vent != null
                    ? HotSpringShape.overflow(level, be.poolCells(), be.waterLine(), be.stage(), below,
                            SpringForm.flowBearing(level, vent.getX(), vent.getZ(), be.stage()), vent.getX(), vent.getZ())
                    : HotSpringShape.overflow(level, be.poolCells(), be.waterLine(), be.stage(), below);
            if (r != null) ways.add(r);
        }
        int laid = 0;
        for (HotSpringShape.Rill r : ways) {
            // Its bed and its banks clear of half steps: one in its way counted as a build, and the stream was not laid.
            for (int[] c : r.cells()) {
                StepClear.bare(level, c[0], c[2]);
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    StepClear.bare(level, c[0] + d.getStepX(), c[2] + d.getStepZ());
                }
            }
            if (HotSpringShape.layRill(level, r)) laid++;
        }
        return laid;
    }

    /**
     * Whether a pool here would reach over a rift's crack (FISSURE_LEVELS): its water laid over the crack's mouth hung
     * over twenty blocks of air, and its floor of calcite filled the crack under it. Read every second column, the
     * crack being five blocks across at its narrowest.
     */
    private static boolean overCrack(int x, int z, int stage) {
        if (!com.jeladastudios.ftsgeology.worldgen.relief.Relief.active() || !com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FISSURE_LEVELS)) return false;
        int reach = crackClearance(stage);
        for (int dx = -reach; dx <= reach; dx += 2) {
            for (int dz = -reach; dz <= reach; dz += 2) {
                if (dx * dx + dz * dz > reach * reach) continue;
                if (com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround.inCrack(x + dx, z + dz)) return true;
            }
        }
        return false;
    }

    /** How far a pool of this stage reaches from its centre, blocks: its widest wobbled edge and a block of rim. */
    public static int crackClearance(int stage) {
        return (int) Math.ceil(HotSpringShape.radiusFor(stage) * 1.34) + 2;
    }

    /**
     * How far round a pool of this stage the ground is looked over for a pool already standing (SPRING_SPACING): its
     * widest wobbled edge, its apron and two blocks more.
     */
    static int spacingReach(int stage) {
        return crackClearance(stage) + SpringForm.apronReach(stage) + 2;
    }

    /**
     * Whether a pool already stands round here (SPRING_SPACING), so one built here would be laid on its crust: a warm bed
     * at or a block or two under the top of a column, water standing on a spring's own crust, a small geyser's nozzle, all
     * read on every second column within {@code reach}; or a spring's source (a line a quake seated and not yet up, or one
     * whose pool has gone) within {@code sourceReach}, which would open its pool here later. The pools of {@code own}, a
     * system's own earlier terraces or a twin's first, and their sources are left out. A neighbour's colours alone are
     * not a pool: two basins' mats may run into each other.
     *
     * <p>Run from the surface pass on the server thread, after the chunk has loaded: what is read is the chunk being built
     * and those round it already standing, and a chunk not loaded is not read. The reads are bounded: some
     * {@code pi * reach^2 / 4} columns, a few blocks each, and the block entities of the chunks under the source reach.</p>
     */
    static boolean springBuiltNear(ServerLevel level, int x, int z, int reach, int sourceReach, List<SpringSourceBlockEntity> own) {
        return springBuiltNear(level, x, z, reach, sourceReach, own, false);
    }

    /**
     * {@link #springBuiltNear(ServerLevel, int, int, int, int, List)}, and with {@code geysers} a cored geyser too: its
     * core's block entity, deep under its mouth, within its cone's and flat's reach ({@link SurfaceFeatures#geyserReach})
     * and this pool's {@code reach}. A natural geyser kept off the pools already standing, but a pool built after it never
     * looked for it, and was laid over its flat or against its cone. Its block entity is read, not its sinter: a flat of
     * sinter is also a spring's ring, and the core is one entity a chunk at most.
     */
    static boolean springBuiltNear(ServerLevel level, int x, int z, int reach, int sourceReach, List<SpringSourceBlockEntity> own,
                                   boolean geysers) {
        if (geysers && geyserNear(level, x, z, reach)) return true;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet mine = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (SpringSourceBlockEntity be : own) {
            for (long k : be.poolCells()) mine.add(k);
        }
        // The sources first: a few block entities a chunk, no block read.
        for (int cx = (x - sourceReach) >> 4; cx <= (x + sourceReach) >> 4; cx++) {
            for (int cz = (z - sourceReach) >> 4; cz <= (z + sourceReach) >> 4; cz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (net.minecraft.world.level.block.entity.BlockEntity e : chunk.getBlockEntities().values()) {
                    if (!(e instanceof SpringSourceBlockEntity s) || own.contains(s)) continue;
                    long dx = e.getBlockPos().getX() - x, dz = e.getBlockPos().getZ() - z;
                    if (dx * dx + dz * dz <= (long) sourceReach * sourceReach) return true;
                }
            }
        }
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        Block bed = ModBlocks.HOT_SPRING.get(), nozzle = ModBlocks.GEYSER_NOZZLE.get();
        for (int dx = -reach; dx <= reach; dx += 2) {
            for (int dz = -reach; dz <= reach; dz += 2) {
                if (dx * dx + dz * dz > reach * reach) continue;
                int px = x + dx, pz = z + dz;
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, px, pz)) continue;
                if (mine.contains((((long) px) << 32) ^ (pz & 0xFFFFFFFFL))) continue;
                int g = StepClear.bareY(level, px, pz);
                if (g == Integer.MIN_VALUE) continue;
                BlockState top = level.getBlockState(m.set(px, g, pz));
                if (top.is(nozzle)) return true;
                for (int y = g - 2; y <= g; y++) {
                    if (level.getBlockState(m.set(px, y, pz)).is(bed)) return true;
                }
                if (SpringForm.isOwnCrust(top) && level.getBlockState(m.set(px, g + 1, pz)).is(Blocks.WATER)) return true;
            }
        }
        return false;
    }

    /** The widest a cored geyser's cone and flat reach, blocks: a landmark geyser's, the largest magnitude rolled. */
    private static int geyserMost() {
        return SurfaceFeatures.geyserReach(20);
    }

    /**
     * Whether a cored geyser stands within its own reach and {@code reach} of here: its core's block entity, in the
     * loaded chunks round, read without a block. A chunk not loaded is not read.
     */
    static boolean geyserNear(ServerLevel level, int x, int z, int reach) {
        int far = reach + geyserMost();
        for (int cx = (x - far) >> 4; cx <= (x + far) >> 4; cx++) {
            for (int cz = (z - far) >> 4; cz <= (z + far) >> 4; cz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (net.minecraft.world.level.block.entity.BlockEntity e : chunk.getBlockEntities().values()) {
                    if (!(e instanceof com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity g)) continue;
                    long dx = e.getBlockPos().getX() - x, dz = e.getBlockPos().getZ() - z;
                    long r = (long) reach + SurfaceFeatures.geyserReach(g.getMagnitude());
                    if (dx * dx + dz * dz <= r * r) return true;
                }
            }
        }
        return false;
    }

    /** The stage a finished system comes out at (SPRING_FORM): 2, 3 or 4, three, four and three in ten. */
    static int rollStage(net.minecraft.util.RandomSource dice) {
        int r = dice.nextInt(10);
        return r < 3 ? 2 : r < 7 ? 3 : 4;
    }

    /** How far under the pool the source sits: well below the deepest a quake digs. */
    static final int SOURCE_DEPTH = 50;

    /** The shallowest the source may sit under the surface and still be out of a quake's reach. */
    static final int MIN_SOURCE_DEPTH = 28;

    /**
     * One spring here at exactly the stage asked for, with no chain around it: what
     * {@code /geology place hotspring <stage>} builds, so each stage can be seen on its own.
     */
    public static boolean placeSingleSpringAt(ServerLevel level, int x, int z, int stage) {
        return openSpring(level, x, z, stage, stage);
    }

    /** Seats a mineral water line and runs it up to a spring. The only way a hot spring is built. */
    static boolean openSpring(ServerLevel level, int x, int z, int maxStage, int stage) {
        return openSpringAt(level, x, z, maxStage, stage) != null;
    }

    /** {@link #openSpring}, giving the spring built, or null where none was. */
    private static SpringSourceBlockEntity openSpringAt(ServerLevel level, int x, int z, int maxStage, int stage) {
        try (LiftedSteps steps = LiftedSteps.open(level, true)) {
            return seatSpring(level, x, z, maxStage, stage);
        }
    }

    private static SpringSourceBlockEntity seatSpring(ServerLevel level, int x, int z, int maxStage, int stage) {
        int ground = StepClear.bareY(level, x, z);
        if (ground == Integer.MIN_VALUE) return unbuilt(x, z, "no ground for the pool");
        if (ground <= level.getSeaLevel() + 2) return unbuilt(x, z, "pool at sea level");
        if (overCrack(x, z, Math.max(maxStage, stage))) return unbuilt(x, z, "a rift's crack under the pool");
        // SPRING_FOOTING: no bigger a pool than the slope under it allows; none on a mountainside.
        if (footing() && Math.max(maxStage, stage) < HotSpringShape.GIANT_STAGE) {
            int fit = fittingStage(level, x, z, Math.max(maxStage, stage));
            if (fit < 1) return unbuilt(x, z, "a slope under the pool");
            maxStage = Math.min(maxStage, fit);
            stage = Math.min(stage, fit);
        }

        // The land's own half steps come off its footprint first, out past the ring its level is read from, so neither the
        // level, nor the pool's edge, nor its rim takes one for ground or for a build (StepClear).
        StepClear.disc(level, x, z, SpringForm.footprint(Math.max(maxStage, stage)));

        BlockPos source = place(level, new BlockPos(x, ground, z), ground, maxStage,
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                        com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.DEEP_SPRINGS));
        if (source == null) return unbuilt(x, z, "nowhere to seat the source");
        if (!(level.getBlockEntity(source) instanceof SpringSourceBlockEntity be)) return unbuilt(x, z, "source did not seat");

        BlockPos vent = new BlockPos(x, ground, z);
        be.setVent(vent);
        if (!be.growTo(level, stage)) return unbuilt(x, z, "the pool would not grow");
        // SPRING_PIPES: each stage the spring grew through bored its pipe up to the pool's floor (joinConduit); there is
        // no choke to put on it.
        if (pipes()) return be;
        // Under a funnel (SPRING_FORM) the conduit stops short of the deepest its floor can go, so the choke it ends in
        // never takes the place of the funnel's water.
        boreConduit(level, source, HotSpringShape.springForm() && be.waterLine() != Integer.MIN_VALUE
                ? Math.min(ground, be.waterLine() - SpringForm.FUNNEL_CAP) : ground);
        return be;
    }

    /** Whether a world's water bodies under springs and geysers are hollows of their own shape (NATURAL_CHAMBERS). */
    static boolean chambers() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.NATURAL_CHAMBERS);
    }

    /** Whether a world's pools fit the slope under them (SPRING_FOOTING). */
    static boolean footing() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SPRING_FOOTING);
    }

    // === Level ground for a pool (FITTED_SPRINGS) ============================

    /**
     * The most the ground may rise and fall under all of a pool, its rim and its apron, blocks: more than its own crust
     * makes up in low steps. A giant's pool is as wide as a field: the same few degrees of slope come to twice that across
     * it, and its terraces have the room to make them up.
     */
    static final int LEVEL_MOST = 3, LEVEL_GIANT = 6;

    /** How far off its place a pool looks for level ground, blocks, a ring at a time, eight places to a ring. */
    private static final int[] LEVEL_RINGS = {0, 5, 10, 15};

    /** Whether the world's springs stand only where the ground is level under them. */
    static boolean fitted() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.FITTED_SPRINGS);
    }

    /** How far from its vent the ground has to be level under a pool of this stage: its widest edge, its rim and its apron. */
    static int levelReach(int stage) {
        return (int) Math.ceil(HotSpringShape.radiusFor(stage) * 1.34) + 1
                + (stage >= HotSpringShape.GIANT_STAGE ? 0 : SpringForm.apronReach(stage));
    }

    /** The same for a giant of this radius, its apron left out: the terraces make that up. */
    static int poolReach(int radius) {
        return (int) Math.ceil(radius * 1.34) + 1;
    }

    /** A column's ground for {@link #rise}. */
    interface Ground {
        /** The top block of the ground at a column, or {@link Integer#MIN_VALUE} where there is none to stand on. */
        int at(int x, int z);
    }

    /**
     * How much the ground within {@code r} blocks of a place rises and falls, every second column of it read, its edge
     * first, for a slope shows there. Told no further once it is past {@code most}: what comes back then is only more
     * than that.
     */
    static int rise(Ground ground, int x, int z, int r, int most) {
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int k = 0; k < 16; k++) {
            // The bearings far apart come one after another: a slope is seen in two or three of them.
            double a = (k * 7 % 16) * Math.PI / 8;
            int g = ground.at(x + (int) Math.round(r * Math.cos(a)), z + (int) Math.round(r * Math.sin(a)));
            if (g == Integer.MIN_VALUE) return Integer.MAX_VALUE;
            lo = Math.min(lo, g);
            hi = Math.max(hi, g);
            if (hi - lo > most) return hi - lo;
        }
        for (int dx = -r; dx <= r; dx += 2) {
            for (int dz = -r; dz <= r; dz += 2) {
                if (dx * dx + dz * dz > r * r) continue;
                int g = ground.at(x + dx, z + dz);
                if (g == Integer.MIN_VALUE) return Integer.MAX_VALUE;
                lo = Math.min(lo, g);
                hi = Math.max(hi, g);
                if (hi - lo > most) return hi - lo;
            }
        }
        return hi - lo;
    }

    /**
     * The ground as it stands where its chunk is loaded, a half step of the land's own not counted and a pool's or a
     * stream's bed read as the water's top; else as the generator lays it. As {@link BlockGeysers#mapSpread} reads it.
     */
    static Ground standing(ServerLevel level) {
        return (x, z) -> {
            if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, x, z)) return ExplosionCraters.exactTop(level, x, z);
            int g = StepClear.bareY(level, x, z);
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            while (g != Integer.MIN_VALUE && !level.getBlockState(m.set(x, g + 1, z)).getFluidState().isEmpty()) g++;
            return g;
        };
    }

    /** Whether a pool of this stage has level ground here (FITTED_SPRINGS). */
    static boolean level(Ground ground, int x, int z, int stage) {
        int most = stage >= HotSpringShape.GIANT_STAGE ? LEVEL_GIANT : LEVEL_MOST;
        return rise(ground, x, z, levelReach(stage), most) <= most;
    }

    /**
     * Where the spring sited here goes and how big it may be (FITTED_SPRINGS): the nearest place within a few blocks whose
     * ground is level under all of a pool of the stage wanted; where there is none, of the next smaller one, and so on.
     * Every place keeps to the ground held for the site, to the spring's claim, and off rivers and lakes.
     *
     * @return x, z and the stage, or null where not even the smallest pool finds level ground
     */
    private static int[] levelPlace(ServerLevel level, int x, int z, int stage, Claim claim) {
        Ground ground = standing(level);
        for (int st = stage; st >= 1; st--) {
            for (int ring : LEVEL_RINGS) {
                for (int k = 0; k < (ring == 0 ? 1 : 8); k++) {
                    int px = x + (int) Math.round(ring * Math.cos(k * Math.PI / 4)), pz = z + (int) Math.round(ring * Math.sin(k * Math.PI / 4));
                    if (ring > 0 && (!onHeldGround(x, z, px, pz) || claim != null && !claim.allows(px, pz, st)
                            || besideRiver(px, pz) || TerrainProbe.hasFluidAbove(level, px, pz))) continue;
                    if (level(ground, px, pz, st)) return new int[]{px, pz, st};
                }
            }
        }
        return null;
    }

    /** The least a pool's reach may rise or fall across, blocks, and the most as a share of its reach. */
    static final int FOOT_SPREAD_MIN = 3;
    static final double FOOT_SLOPE = 0.3;

    /**
     * The biggest stage, at most {@code most}, whose reach (edge and apron) the land here rises or falls across by no more
     * than {@link #FOOT_SLOPE} of it (at least {@link #FOOT_SPREAD_MIN}), read at the reach and half of it; 0 where not
     * even a first stage's does.
     */
    static int fittingStage(ServerLevel level, int x, int z, int most) {
        if (fitted()) {
            Ground ground = standing(level);
            for (int st = most; st >= 1; st--) if (level(ground, x, z, st)) return st;
            return 0;
        }
        for (int st = most; st >= 1; st--) {
            int reach = (int) Math.ceil(HotSpringShape.radiusFor(st) * 1.34) + SpringForm.apronReach(st);
            int spread = Math.max(BlockGeysers.mapSpread(level, x, z, reach),
                    BlockGeysers.mapSpread(level, x, z, Math.max(2, reach / 2)));
            if (spread <= footSpread(reach)) return st;
        }
        return 0;
    }

    /** The most the land may rise or fall across a pool's reach, blocks. */
    static int footSpread(int reach) {
        return Math.max(FOOT_SPREAD_MIN, (int) Math.ceil(FOOT_SLOPE * reach));
    }

    private static SpringSourceBlockEntity unbuilt(int x, int z, String why) {
        refused(x, z, why);
        return null;
    }

    /**
     * Cuts the water channel from the reservoir up to the pool, skinned against caves, with the top few
     * blocks choked with the spring's own calcite, as a real vent narrows at its mouth.
     */
    static void boreConduit(ServerLevel level, BlockPos source, int groundY) {
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState choke = Blocks.CALCITE.defaultBlockState();
        int x = source.getX(), z = source.getZ();

        for (int y = source.getY() + 4; y < groundY - 1; y++) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(s)) continue;
            // The last few blocks under the pool floor are the throat, sealed with the spring's own
            // deposit. Everything below that is the water column itself.
            level.setBlock(p, y >= groundY - 4 ? choke : water, FLAGS);
            // Skin the wall so the column does not open into a cave it happens to pass.
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos w = p.relative(d);
                BlockState ws = level.getBlockState(w);
                if (ws.isAir() || !ws.getFluidState().isEmpty()) {
                    if (!EruptionHandler.isPlayerPlaced(ws)) level.setBlock(w, choke, FLAGS);
                }
            }
        }
    }

    /** Whether a spring's pipe comes up to its pool, and its reservoir is full (SPRING_PIPES). */
    public static boolean pipes() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SPRING_PIPES);
    }

    /**
     * Bores a spring's pipe up to its pool (SPRING_PIPES): water from the top of the reservoir to the block under the
     * pool's floor at the vent, skinned in the spring's deposit wherever its side stands open (a cave, a quake's crack, the
     * pool's own water at that height), so the pipe opens into nothing but the pool's floor over it. Run after every build
     * of the pool, which floors over the pipe's top and may have moved the floor up or down a few blocks.
     *
     * <p>The floor is found by walking down the vent's own column from the water line through the pool's water; the
     * block it stops on, crust or a warm bed, is the neck between pipe and pool, so a leak below never runs the pool out
     * through it. Nothing is written past bedrock, a player's block or a block entity; a cell already water is left.</p>
     *
     * @param source the spring's source block, at the bottom of the pipe, under the vent
     * @param waterY the pool's water line
     * @return the pipe cells set to water
     */
    public static int joinConduit(ServerLevel level, BlockPos source, int waterY) {
        int x = source.getX(), z = source.getZ();
        int floor = pipeFloor(level, x, z, waterY, source.getY());
        if (floor == Integer.MIN_VALUE) return 0;
        BlockState water = Blocks.WATER.defaultBlockState();
        BlockState skin = pipeSkin(level, x, z);
        // NATURAL_PIPES: up along a wandering way (NaturalPipe), held a block inside the source's chunk, into the neck.
        if (com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.NATURAL_PIPES)) {
            List<BlockPos> course = pipeCourse(level, source, floor);
            // SHARED_PIPES: the springs round it keep their pipes; this one's skin never closes one of theirs, and each
            // of theirs is laid again where this one's chamber or skin closed it.
            if (sharedPipes()) return NaturalPipe.layShared(level, course, skin, neighbourPipes(level, source));
            return NaturalPipe.lay(level, course, skin);
        }
        int set = 0;
        // Top down: the cells that change are at the top, where the last build floored over the pipe.
        for (int y = floor - 1; y >= source.getY() + 4; y--) {
            BlockPos p = new BlockPos(x, y, z);
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.BEDROCK) || s.hasBlockEntity() || EruptionHandler.isPlayerPlaced(s)) continue;
            // Its sides first, so the water is never set beside an open cell.
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos w = p.relative(d);
                BlockState ws = level.getBlockState(w);
                if (!(ws.isAir() || !ws.getFluidState().isEmpty() || TerrainProbe.isVegetation(ws))) continue;
                if (ws.hasBlockEntity() || EruptionHandler.isPlayerPlaced(ws) && ws.getFluidState().isEmpty()) continue;
                if (!ws.getFluidState().isEmpty()) level.setBlock(w, Blocks.AIR.defaultBlockState(),
                        com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
                level.setBlock(w, skin, FLAGS);
            }
            if (s.is(Blocks.WATER) && s.getFluidState().isSource()) continue;
            if (!s.getFluidState().isEmpty()) level.setBlock(p, Blocks.AIR.defaultBlockState(),
                    com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.takeUpFlags());
            level.setBlock(p, water, FLAGS);
            set++;
        }
        return set;
    }

    /**
     * The neck under a spring's pool at its vent column, {@code x}, {@code z}: walked down from the water line {@code waterY}
     * through the pool's water, never to within four of the source at {@code sourceY}. {@link Integer#MIN_VALUE} where no
     * pool water stands over the vent (its column left out of the pool) or nothing solid lies under it to be the neck: the
     * pipe is left where it is rather than run up open.
     */
    static int pipeFloor(ServerLevel level, int x, int z, int waterY, int sourceY) {
        int floor = waterY;
        while (floor > sourceY + 4 && level.getBlockState(new BlockPos(x, floor, z)).is(Blocks.WATER)) floor--;
        if (floor == waterY || floor <= sourceY + 4) return Integer.MIN_VALUE;
        BlockState neck = level.getBlockState(new BlockPos(x, floor, z));
        if (neck.isAir() || !neck.getFluidState().isEmpty() || TerrainProbe.isVegetation(neck)) return Integer.MIN_VALUE;
        return floor;
    }

    /** The deposit a spring's pipe is skinned in where it stands open: travertine on carbonate rock, sinter elsewhere. */
    static BlockState pipeSkin(ServerLevel level, int x, int z) {
        return (ThermalDeposit.travertine(level, x, z) ? ModBlocks.TRAVERTINE.get() : ModBlocks.SINTER.get()).defaultBlockState();
    }

    /** A spring's pipe's way (NATURAL_PIPES), from four over its source to under its neck at {@code floor}. */
    static List<BlockPos> pipeCourse(ServerLevel level, BlockPos source, int floor) {
        int x = source.getX(), z = source.getZ();
        int minX = (x & ~15) + 1, minZ = (z & ~15) + 1;
        return NaturalPipe.course(level.getSeed(), x, z, source.getY() + 4, floor - 1, false, minX, minX + 13, minZ, minZ + 13);
    }

    /**
     * Whether a spring's pipe is laid with its neighbours' (SHARED_PIPES): in a terrace chain or a pair the pools stand a
     * few blocks apart and their sources at about the same depth, so the next spring's chamber, sealed round with rock,
     * and its pipe's skin closed the last one's pipe where they crossed it, deep under the pools: a pipe ending half way
     * up, in rock. The relief world only.
     */
    static boolean sharedPipes() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.RawGround.relief()
                && com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.SHARED_PIPES);
    }

    /** How far from a spring's source another's may stand for their pipes to be laid together, blocks either way. */
    static final int SHARED_REACH = 16;

    /**
     * The pipes of the springs whose sources lie within {@link #SHARED_REACH} of {@code source}, in the loaded chunks round
     * it, each with its own skin: only a spring whose source lies under its vent and whose pool still stands over it.
     */
    static List<NaturalPipe.Laid> neighbourPipes(ServerLevel level, BlockPos source) {
        List<NaturalPipe.Laid> out = new java.util.ArrayList<>();
        int cx = source.getX() >> 4, cz = source.getZ() >> 4;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx + dx, cz + dz);
                if (chunk == null) continue;
                for (net.minecraft.world.level.block.entity.BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof SpringSourceBlockEntity spring)) continue;
                    BlockPos p = be.getBlockPos();
                    if (p.equals(source) || Math.abs(p.getX() - source.getX()) > SHARED_REACH
                            || Math.abs(p.getZ() - source.getZ()) > SHARED_REACH) continue;
                    BlockPos vent = spring.vent();
                    if (vent == null || vent.getX() != p.getX() || vent.getZ() != p.getZ()) continue;
                    int floor = pipeFloor(level, p.getX(), p.getZ(), vent.getY(), p.getY());
                    if (floor == Integer.MIN_VALUE) continue;
                    out.add(new NaturalPipe.Laid(pipeCourse(level, p, floor), pipeSkin(level, p.getX(), p.getZ())));
                }
            }
        }
        return out;
    }

    /** Seats a mineral water line with no spring yet, as a quake does; it bores up and grows a spring over days. */
    public static BlockPos seedSourceAt(ServerLevel level, int x, int z, int groundY) {
        // Capped at the stages a spring grows through, as it always was: never a giant's line.
        return place(level, new BlockPos(x, groundY, z), groundY,
                Math.min(HotSpringShape.MAX_STAGE, 5 + SiteDice.of(level).nextInt(3)));
    }

    /**
     * Puts the deep end of a spring in, well below anything that can disturb it.
     *
     * @param at     the surface point the line belongs to
     * @param groundY surface height there, which fixes how deep the line is seated
     */
    static BlockPos place(ServerLevel level, BlockPos at, int groundY, int maxStage) {
        return place(level, at, groundY, maxStage, false);
    }

    /** The fewest blocks over the world's floor a deep source sits (DEEP_SPRINGS), and how many more at most. */
    static final int DEEP_FLOOR = 8, DEEP_SPREAD = 12;

    /** As above; {@code deep}: as deep as a geyser's water, a little over the world's floor (DEEP_SPRINGS). */
    static BlockPos place(ServerLevel level, BlockPos at, int groundY, int maxStage, boolean deep) {
        // Seated below the water table, since that is what feeds it: as deep as usual, or deeper under dry ground
        // where the table is far down. Pulled up where the world floor is close; refused only if it cannot sit
        // deeper than a quake digs.
        int table = com.jeladastudios.ftsgeology.hydrology.WaterTable.tableY(level, at.getX(), at.getZ());
        int y = Math.max(Math.min(groundY - SOURCE_DEPTH, table - 20), level.getMinBuildHeight() + 5);
        if (deep) {
            int j = (int) (SeedHash.rand01(SeedHash.hash(level.getSeed(), at.getX(), at.getZ(), 0xDEE9L)) * (DEEP_SPREAD + 1));
            y = Math.min(y, level.getMinBuildHeight() + DEEP_FLOOR + Math.min(DEEP_SPREAD, j));
        }
        if (groundY - y < MIN_SOURCE_DEPTH) return null;           // too shallow a world here
        BlockPos src = new BlockPos(at.getX(), y, at.getZ());
        BlockState existing = level.getBlockState(src);
        if (existing.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(existing)) return null;

        // Full of water under a spring (SPRING_PIPES): an air layer at its top took the pipe's water under Flowing Fluids.
        if (chambers()) {
            NaturalChamber.build(level, src, ModBlocks.SPRING_SOURCE.get().defaultBlockState(), 2, 3, pipes() ? 3 : 2);
        } else {
            buildReservoir(level, src, ModBlocks.SPRING_SOURCE.get().defaultBlockState(), 2, 3, pipes());
        }
        if (level.getBlockEntity(src) instanceof SpringSourceBlockEntity be) {
            be.setMaxStage(maxStage);
        }
        return src;
    }

    /**
     * The reservoir under a geothermal feature: rock floor, solid magma heat bed, a walled body of water
     * and a natural rock cap. A spring and a geyser share it; a geyser's conduit is simply constricted.
     */
    static void buildReservoir(ServerLevel level, BlockPos core, BlockState coreBlock,
                               int rad, int chamberH) {
        buildReservoir(level, core, coreBlock, rad, chamberH, false);
    }

    /** As above; {@code full}: water to the chamber's top, no air over it (a spring's, SPRING_PIPES). */
    static void buildReservoir(ServerLevel level, BlockPos core, BlockState coreBlock,
                               int rad, int chamberH, boolean full) {
        int waterDepth = full ? chamberH : Math.max(1, chamberH - 1);

        // Containment floor, then a SOLID magma bed. Fluid lava would mix with the chamber water
        // into cobblestone, or drain away into a cave, and take the heat with it.
        fillLayer(level, core.below(2), rad + 1, Blocks.DEEPSLATE);
        fillLayer(level, core.below(1), rad, Blocks.MAGMA_BLOCK);
        MagmaSealing.sealSlab(level, core.below(1), rad);

        // Core level: a rock ring keeping the heat off the water, with the core in the middle.
        fillLayer(level, core, rad, Blocks.DEEPSLATE);
        level.setBlock(core, coreBlock, FLAGS);

        // The water itself, walled so it cannot leak into a cave alongside.
        for (int dy = 1; dy <= chamberH; dy++) {
            fillLayer(level, core.above(dy), rad, dy <= waterDepth ? Blocks.WATER : Blocks.AIR);
            ringWall(level, core.above(dy), rad + 1);
        }
    }

    /** Lays the microbial colour bands around a finished pool. Called by the spring line. */
    public static void paintRings(ServerLevel level, List<BlockPos> pool, int cx, int cz, int waterY, int stage) {
        paintThermalRings(level, pool, cx, cz, waterY, stage);
    }

    /**
     * Strips the canopy off a spring site. The site is taken outright near the pool; further out more
     * trees are spared, whole, decided by a smooth field so a tree is never half cleared.
     */
    public static void clearCanopy(ServerLevel level, int cx, int cz, int radius) {
        double solid = radius * 0.5;
        it.unimi.dsi.fastutil.longs.LongOpenHashSet stripped = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet trunks = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double dist = Math.sqrt((double) dx * dx + (double) dz * dz);
                if (dist > radius) continue;
                int gx = cx + dx, gz = cz + dz;
                int g = TerrainProbe.groundY(level, gx, gz);
                if (g == Integer.MIN_VALUE) continue;

                // The further out, the likelier a whole tree survives.
                double out = Mth.clamp((dist - solid) / Math.max(1.0, radius - solid), 0.0, 1.0);
                if (dist > solid && spareField(gx, gz) < out) continue;
                stripped.add(columnKey(gx, gz));

                // Walk only as high as something stands here; a huge mushroom counts.
                int top = Math.min(g + 40, level.getHeight(Heightmap.Types.WORLD_SURFACE, gx, gz));
                for (int y = g + 1; y <= top; y++) {
                    BlockPos p = new BlockPos(gx, y, gz);
                    BlockState s = level.getBlockState(p);
                    if (s.isAir()) continue;
                    if (!TerrainProbe.isTreePart(s) && !TerrainProbe.isVegetation(s)) break;   // something real: stop
                    // A log wall, a crop, a hedge or a sapling somebody set.
                    if (com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, p)) break;
                    if (s.is(net.minecraft.tags.BlockTags.LOGS) || s.is(Blocks.MUSHROOM_STEM)) trunks.add(columnKey(gx, gz));
                    int flags = com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers.airFlags(s);
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), flags);
                    // A carpet or another mod's layer on the crown, which the walk would stop at, left hanging.
                    TerrainProbe.dropUnheldAbove(level, p, flags);
                }
            }
        }
        TerrainProbe.dropLooseBoughs(level, trunks);
        // The crowns of the trees cut here, over the columns left standing round them.
        int reach = TerrainProbe.LEAF_REACH + (wide() ? BOUGH_SPAN : 0);
        it.unimi.dsi.fastutil.longs.LongOpenHashSet looked = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (long t : trunks) {
            int tx = (int) (t >> 32), tz = (int) t;
            for (int ox = -reach; ox <= reach; ox++) {
                for (int oz = -reach; oz <= reach; oz++) {
                    long k = columnKey(tx + ox, tz + oz);
                    if (stripped.contains(k) || !looked.add(k)) continue;
                    TerrainProbe.dropLooseCrowns(level, tx + ox, tz + oz);
                }
            }
        }
    }

    /** How much farther out than a game tree's crown the leaves of a big tree's boughs hang. */
    static final int BOUGH_SPAN = 6;

    /** Whether the world has the big trees, whose crowns are looked for farther out. */
    static boolean wide() {
        return com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.BIG_TREES);
    }

    private static long columnKey(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /**
     * A smooth 0..1 field used to decide whether a tree is spared, coherent over roughly twenty
     * blocks so a whole tree lands on one side of the threshold.
     */
    static double spareField(int x, int z) {
        double n = Math.sin(x * 0.17) * Math.cos(z * 0.21)
                + 0.5 * Math.sin((x + z) * 0.09)
                + 0.35 * Math.sin((x - z) * 0.29);
        return Mth.clamp((n + 1.85) / 3.7, 0.0, 1.0);
    }

    /**
     * The microbial colour bands around a pool. Each temperature range has its own pigmented mats, so the
     * rings are a thermometer, as at Grand Prismatic. Widths are rolled per spring and edges wobble. The mats
     * keep to the flat apron; up a bank behind the pool the same rings show as stained, altered ground.
     */
    static void paintThermalRings(ServerLevel level, List<BlockPos> pool,
                                          int cx, int cz, int waterY, int stage) {
        if (pool.isEmpty()) return;
        // A caldera's floor takes no soil of the mod's: see ThermalBiomes.isCaldera.
        boolean bare = com.jeladastudios.ftsgeology.tectonics.ThermalBiomes.isCaldera(level, cx, cz);

        // Outward from the water: sinter shelf, a narrow green fringe, yellow, orange, and brown at the dry
        // edge. Older springs have more bands; a young one has only its own deposit.
        int[] band = {
                1 + SiteDice.of(level).nextInt(2),   // the sinter shelf
                stage >= 2 ? 1 + SiteDice.of(level).nextInt(2) : 0,   // green, the shallow fringe
                stage >= 3 ? 2 + SiteDice.of(level).nextInt(3) : 0,   // yellow
                stage >= 4 ? 2 + SiteDice.of(level).nextInt(3) : 0,   // orange
                stage >= 4 ? 2 + SiteDice.of(level).nextInt(4) : 0,   // brown, coolest and driest
        };
        int bandReach = 0;
        for (int b : band) bandReach += b;
        // Past the last mat, a sterile halo of poisoned crust that thins into the ground.
        int halo = stage >= 4 ? 5 + SiteDice.of(level).nextInt(6) : 0;
        int reach = bandReach + halo;
        double phase = SiteDice.of(level).nextDouble() * Math.PI * 2;

        int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE;
        int minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        for (BlockPos p : pool) {
            minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
            minZ = Math.min(minZ, p.getZ()); maxZ = Math.max(maxZ, p.getZ());
        }

        for (int x = minX - reach; x <= maxX + reach; x++) {
            for (int z = minZ - reach; z <= maxZ + reach; z++) {
                double nearest = Double.MAX_VALUE;
                for (BlockPos p : pool) {
                    double dx = x - p.getX(), dz = z - p.getZ();
                    nearest = Math.min(nearest, dx * dx + dz * dz);
                }
                double d = Math.sqrt(nearest);
                if (d < 0.9) continue;                       // that is the pool itself

                // Irregular edges, so the rings are not a bullseye.
                double ang = Math.atan2(z - cz, x - cx);
                double wobble = 1.0 + 0.28 * Math.sin(3 * ang + phase)
                        + 0.15 * Math.sin(5 * ang - phase);
                double scaled = d / Math.max(0.4, wobble);
                Block b = bandFor(scaled, band);
                // Past the last mat: the sterile halo, thinning out into the countryside.
                boolean inHalo = false;
                if (b == null) {
                    double out = (scaled - bandReach) / halo;   // 0 at the brown edge, 1 outside
                    if (out < 0.0 || out > 1.0) continue;
                    // Thins outward, so the crust breaks up instead of drawing another ring.
                    if (SiteDice.of(level).nextDouble() > 1.0 - out) continue;
                    b = haloBlock(SiteDice.of(level), bare);
                    inHalo = true;
                }

                int g = StepClear.bareY(level, x, z);
                if (g == Integer.MIN_VALUE) continue;
                int flat = inHalo ? 4 : 2;
                if (g - waterY < -flat) continue;
                // Mats keep to the flat apron, since they live in the film of water running off it. Up a bank no
                // water runs, and steam and acid stain the ground instead: bleached white, sulfur yellow, iron
                // orange and red, as on the walls of the Grand Canyon of the Yellowstone. Thinning with height.
                boolean bank = g - waterY > flat;
                if (bank) {
                    int rise = g - waterY;
                    if (rise > BANK_REACH
                            || SiteDice.of(level).nextDouble() < (rise - flat) / (double) (BANK_REACH - flat + 1)) continue;
                    b = altered(b, SiteDice.of(level), bare);
                }
                // Never paint the floor under standing water, such as a neighbouring pool's bed.
                if (!level.getBlockState(new BlockPos(x, g + 1, z)).getFluidState().isEmpty()) continue;
                BlockPos p = new BlockPos(x, g, z);
                BlockState s = level.getBlockState(p);
                if (s.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(s)) continue;
                if (!s.getFluidState().isEmpty()) continue;
                StepClear.clear(level, x, g, z, 2);
                level.setBlock(p, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, p, b.defaultBlockState()), FLAGS);
                if (bank) stainStepFace(level, x, g, z, b);
            }
        }
    }

    /**
     * How far above the water line the stained ground climbs a bank. Ten blocks of orange, red and brown terracotta
     * up every bank made a basin a patchwork of twenty kinds of block; a basin floor is white and grey with the
     * colour kept to the water's edge.
     */
    private static final int BANK_REACH = 4;

    /** A band's colour as hydrothermally altered ground instead of a mat: bleached white, a little sulfur yellow. */
    static Block altered(Block band, net.minecraft.util.RandomSource rng, boolean bare) {
        if (band == ModBlocks.SINTER.get()) return rng.nextBoolean() ? Blocks.CALCITE : Blocks.WHITE_TERRACOTTA;
        if (band == ModBlocks.MICROBIAL_MAT_GREEN.get() || band == ModBlocks.MICROBIAL_MAT_YELLOW.get()) {
            int r = rng.nextInt(3);
            return r == 0 ? (bare ? Blocks.GRAVEL : Blocks.COARSE_DIRT) : r == 1 ? Blocks.YELLOW_TERRACOTTA : ModBlocks.SINTER_CRUST.get();
        }
        if (band == ModBlocks.MICROBIAL_MAT_ORANGE.get() || band == ModBlocks.MICROBIAL_MAT_BROWN.get()) {
            int r = rng.nextInt(4);
            return r == 0 && !bare ? Blocks.COARSE_DIRT : r < 3 ? Blocks.GRAVEL : ModBlocks.SINTER_CRUST.get();
        }
        return band;
    }

    /**
     * On a bank of one-block steps the face of each step shows too. Where a neighbour stands two or more
     * lower, the block under the stained top takes the same colour, so the bank is not striped with soil.
     */
    private static void stainStepFace(ServerLevel level, int x, int g, int z, Block b) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            int n = StepClear.bareY(level, x + d.getStepX(), z + d.getStepZ());
            if (n == Integer.MIN_VALUE || n > g - 2) continue;
            BlockPos under = new BlockPos(x, g - 1, z);
            BlockState s = level.getBlockState(under);
            if (s.isAir() || !s.getFluidState().isEmpty() || s.is(Blocks.BEDROCK)
                    || EruptionHandler.isPlayerPlaced(s)) return;
            level.setBlock(under, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, under, b.defaultBlockState()), FLAGS);
            return;
        }
    }

    /** Halo crust: pale, dry, broken ground made of existing blocks; in a caldera ({@code bare}) no soil among it. */
    static Block haloBlock(net.minecraft.util.RandomSource rng, boolean bare) {
        int r = rng.nextInt(10);
        if (r < 2) return bare ? Blocks.GRAVEL : Blocks.COARSE_DIRT;
        if (r < 5) return Blocks.GRAVEL;
        if (r < 8) return ModBlocks.SINTER.get();
        return Blocks.TUFF;
    }

    /** Which band a given distance from the water falls in, or null past the last one. */
    static Block bandFor(double d, int[] band) {
        double edge = band[0];
        if (d <= edge) return ModBlocks.SINTER.get();
        edge += band[1];
        if (d <= edge) return ModBlocks.MICROBIAL_MAT_GREEN.get();
        edge += band[2];
        if (d <= edge) return ModBlocks.MICROBIAL_MAT_YELLOW.get();
        edge += band[3];
        if (d <= edge) return ModBlocks.MICROBIAL_MAT_ORANGE.get();
        edge += band[4];
        if (d <= edge) return ModBlocks.MICROBIAL_MAT_BROWN.get();
        return null;
    }
}
