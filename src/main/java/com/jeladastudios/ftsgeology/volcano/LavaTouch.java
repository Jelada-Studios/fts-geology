// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.volcano.lava.LavaHeat;
import com.jeladastudios.ftsgeology.volcano.lava.PillowRule;
import com.jeladastudios.ftsgeology.volcano.lava.TreeFill;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

/**
 * What one lava flow does to what its molten columns touch (round 341, plan step 6, the smallest part of the
 * interactions design): plants beside it wither away, snow beside it melts a layer at a time, wood and leaves beside it
 * light after the time its heat takes (at most four fires a second), and where it meets water it is quenched into a
 * rind of rock in a hiss of steam.
 *
 * <h2>Driven by the flow, never by a scan</h2>
 * Nothing here looks round the world on its own (design section 1). When {@link LavaFlow} writes a column's lava higher
 * than it stood, it asks {@link #scan} about the four blocks beside each new level, one under the lowest to one over the
 * highest (and, where the one under is air, down to three more for water): at most a few dozen block reads for each
 * column the front enters, none for a column that only thins or crusts. What is found goes into three small queues with the game tick it is due; {@link #tick} works them off a few
 * at a time, at most {@link #JOBS} jobs and {@link #BUDGET_NANOS} a tick, so a forest edge or a snowfield costs no more
 * than a bare slope, the effects only come a little later.
 *
 * <h2>The rules</h2>
 * <ul>
 *   <li><b>Plants</b> (grass, flowers, ferns, saplings, crops) beside a molten column go to air after 1 to 3 seconds,
 *       with a wisp of smoke; the lava's own column takes its plants as it is written. Leaves set to stay (a hedge)
 *       beside it stay where fires may not start, and wither only where a fire could start but the land is not ready.</li>
 *   <li><b>The rim</b> (round 406): grass, dirt and their half steps within a seeded one to three columns of the molten
 *       lava ({@link com.jeladastudios.ftsgeology.volcano.lava.ScorchRule}, the fissure's rule) turn to coarse dirt and
 *       the plants on them go, three seconds after the lava came, each column once a flow; what a player placed is
 *       left. A few of the lava's columns a tick, in the time the other jobs leave.</li>
 *   <li><b>Trees</b> (round 355): a natural tree the lava touches, at its trunk or its crown or a leaf it covers, goes
 *       whole after the time the lava's heat takes to light it, fires or no fires: {@link TreeFill} finds its logs
 *       and its own natural leaves, and they go over about three seconds (longer when many burn at once: the work keeps to its time), crown first, in flame and smoke with the crackle
 *       of fire, the snow on it and the vines on it falling with them. The trunk gone, the lava runs in where it
 *       stood. Trees start burning at most four a second with the fires (one bucket), at most 24 at once. Logs with
 *       built wood against them, logs with no crown of natural leaves, a tree in a structure: never taken (and lit
 *       as before where fires may start).</li>
 *   <li><b>Snow</b>: a snow layer beside a molten column loses a layer every half second while the lava stands there; a
 *       snow block or powder snow standing beside it first turns to seven layers. Since round 385 that includes snow
 *       that is the ground itself (a snowy mountain's riser), where its top is open: it melts layer by layer and then
 *       the snow block under it, down to the lava's foot, and the model reads that column's ground again. No melt water is left: the water a snowfield gives is for the lahar of a later step.</li>
 *   <li><b>Fire</b>: a burnable block beside a molten column (a trunk, leaves, planks) lights after the time the
 *       lava's heat takes ({@link LavaHeat#ignitionTicks}): fire is set in the air beside it, at most four a second a
 *       flow, only with {@code eruptionsStartFires} and the game rule {@code doFireTick} on, and only where the land
 *       round it is loaded and ticking (as the caldera's current lights its fires). If the lava next to it has set or
 *       gone by then, the block is left. Nothing a player placed is lit, cleared or melted.</li>
 *   <li><b>Water</b>: water beside a molten column (sea, lake, river, a waterlogged block) is a wall the model already
 *       does not enter; the column is marked quenched, and {@link LavaFlow} then writes it as a rind of cooling basalt
 *       rather than glowing lava, setting to basalt with one block in four of obsidian on top. The water's face is
 *       never written, so the flow makes no new land; only the floor of still water beside it (sea, lake) gets pillow
 *       lava, a row or two of lobes under one block of water at least ({@link PillowRule}, round 395). The shore steams: a puff of cloud and the
 *       hiss of lava meeting water, in turn from every contact zone of 8 by 8 columns along the shore, for as long as
 *       lava or its warm crust stands against water there (round 420).</li>
 * </ul>
 */
final class LavaTouch {

    /** Jobs worked off a tick at most, and the time they may take (design 11.1). */
    static final int JOBS = 64;
    static final long BUDGET_NANOS = 250_000L;
    /** Fires a flow may light a second. */
    static final int IGNITIONS_A_SECOND = 4;
    /** The most blocks each queue holds; what is found past that is left as it is. */
    static final int MOST_PLANTS = 1024, MOST_FIRES = 512, MOST_SNOW = 128;
    /** The most shore zones a flow keeps steaming. */
    static final int MOST_ZONES = 96;
    /**
     * Game ticks between two steam puffs of one zone (the heartbeat of design 3.4, item 2): every half second since
     * round 394 (round 2, T6), so a shore where lava meets water steams on, many clouds drifting with the wind, rather
     * than a wisp every two seconds.
     */
    static final int STEAM_GAP = 10;
    /** Game ticks between two smoke wisps of one zone. */
    static final int SMOKE_GAP = 10;
    /** Particle packets a tick at most, all kinds together. */
    static final int PUFFS_A_TICK = 8;

    private static final int[] SX = {1, -1, 0, 0}, SZ = {0, 0, 1, -1};
    private static final Direction[] TOWARD = {Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH};

    private final ServerLevel level;
    private final LavaFlow flow;
    private final Queue plants = new Queue(MOST_PLANTS), fires = new Queue(MOST_FIRES), snow = new Queue(MOST_SNOW);
    /** Every block put in a queue once: each is dealt with once a flow. */
    private final LongOpenHashSet seen = new LongOpenHashSet();
    /** Shore zones steaming, in the order they came: the places in each where lava and water met last. */
    private final it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<Contacts> shore =
            new it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap<>();
    /** The zones in the order they take their turn at steaming, and whose turn it is. */
    private long[] turns = new long[0];
    private int turn;
    private final LavaHeat.Tokens tokens = new LavaHeat.Tokens(IGNITIONS_A_SECOND);
    private final LavaHeat.Puffs steam = new LavaHeat.Puffs(STEAM_GAP), smoke = new LavaHeat.Puffs(SMOKE_GAP);
    private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(), n = new BlockPos.MutableBlockPos();
    private int puffsLeft;
    /** Lava columns that have yet to scorch the ground round them, in the order they came, and when each is due. */
    private final it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue rims = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
    private final it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue rimsDue = new it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue();
    /** Ground columns the heat has come to: each is looked at once a flow. */
    private final LongOpenHashSet rimDone = new LongOpenHashSet();
    /** Lava columns whose round is looked at in a tick, at most, and the most that wait. */
    static final int RIMS_A_TICK = 8, MOST_RIMS = 8192;
    long rimScorched, rimLooked;

    // What status reports.
    long ignitions, plantsGone, plantsUnder, snowLayers, snowUnder, quenched, steamPuffs, smokePuffs;
    long firesLeft, noRoom, queueFull, scans, reads;
    /** Time in the scans and in the jobs, ns, since status last asked, and the worst tick of both together. */
    long iScan, iJobs, worst, worstScan, worstJobs;
    /**
     * Over the flow's whole life, never started again: the worst tick of scans and jobs together, the worst tree
     * find, ns, and the ticks whose scans and jobs together took more than {@link #OVER_NANOS}.
     */
    long worstEver, worstFind, ticksOver;
    /** The worst tree find's own reading and its structure check, ns; the finds made, and those over a quarter ms. */
    long worstFill, worstBuiltBy, slowFinds, finds;
    static final long OVER_NANOS = 500_000L;
    private long tickScan;

    LavaTouch(ServerLevel level, LavaFlow flow) {
        this.level = level;
        this.flow = flow;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private boolean firesOn() {
        return GeyserConfig.ERUPTIONS_START_FIRES.get() && level.getGameRules().getBoolean(GameRules.RULE_DOFIRETICK);
    }

    /**
     * Looks at the four blocks beside a molten column at levels {@code from..to} over its first lava block
     * {@code y0}, the column showing {@code stage}; queues what the lava will do to them. True where one of them is
     * water: the column is quenched.
     */
    boolean scan(int x, int z, int y0, int from, int to, int stage, long now) {
        long t0 = System.nanoTime();
        scans++;
        if (from < 0 && rims.size() < MOST_RIMS) {
            // Its first lava: the ground round it browns a little later (round 406).
            rims.enqueue(key(x, z));
            rimsDue.enqueue(now + com.jeladastudios.ftsgeology.volcano.lava.ScorchRule.AFTER);
        }
        boolean wet = false;
        boolean fire = firesOn();
        long src = key(x, z);
        for (int side = 0; side < 4; side++) {
            int sx = x + SX[side], sz = z + SZ[side];
            if (flow.molten(key(sx, sz))) continue; // lava beside lava
            if (!Loaded.at(level, sx, sz)) continue;
            for (int lv = from; lv <= to; lv++) {
                int y = y0 + lv;
                BlockState s = level.getBlockState(m.set(sx, y, sz));
                reads++;
                if (s.isAir()) {
                    // A drop beside the lava's foot: water a little way down it (a pond under a bank) quenches too.
                    if (lv == -1 && waterUnder(sx, y, sz, src, side)) wet = true;
                    continue;
                }
                // The ice of a frozen pond beside the lava melts at once, and the lava meets its water (round 394, round 2).
                if (s.is(Blocks.ICE) && level.getBlockState(n.set(sx, y - 1, sz)).getFluidState().is(FluidTags.WATER)) {
                    reads++;
                    level.setBlock(m, Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
                    icesMelted++;
                    wet = true;
                    shoreZone(sx, y, sz, src);
                    continue;
                }
                FluidState f = s.getFluidState();
                if (!f.isEmpty()) {
                    if (f.is(FluidTags.WATER)) {
                        wet = true;
                        shoreZone(sx, y, sz, src);
                        pillows(sx, y, sz, side);
                    }
                    continue;
                }
                boolean leaves = s.is(BlockTags.LEAVES);
                // Snow first: a snow layer is cover to TerrainProbe.isVegetation too, and it melts, it is not cleared.
                // A snow block melts only over a ground the model has read (an unread column's ground is not known:
                // the block may be the ground itself).
                // Snow that is the ground itself melts too where its top is open (round 385, LavaHeat.snowMelts).
                if (s.is(Blocks.SNOW) || (s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW))
                        && LavaHeat.snowMelts(lv, overGround(y, flow.groundTop(sx, sz)), open(sx, y + 1, sz))) {
                    add(snow, sx, y, sz, src, now + LavaHeat.SNOW_LAYER_TICKS);
                } else if (lv >= 0 && treeLike(s)) {
                    // A tree goes whole whether fires may start or not (round 355): after the heat's time, as wood lights.
                    heat(sx, y, sz, src, stage, leaves, now);
                } else if (leaves && fire && lv >= 0) {
                    if (burnable(s, side)) heat(sx, y, sz, src, stage, true, now);
                } else if (leaves ? fire : TerrainProbe.isVegetation(s)) {   // fires off: leaves beside it stay
                    add(plants, sx, y, sz, src, now + LavaHeat.plantTicks(stage, jitter(sx, y, sz)));
                } else if (fire && lv >= 0 && burnable(s, side)) {
                    heat(sx, y, sz, src, stage, false, now);
                }
            }
        }
        long took = System.nanoTime() - t0;
        iScan += took;
        tickScan += took;
        worstScan = Math.max(worstScan, took);
        return wet;
    }

    /** Down to {@link #DROP} blocks under an air block beside the lava: whether water lies there before ground. */
    private boolean waterUnder(int x, int y, int z, long src, int side) {
        for (int d = 1; d <= DROP; d++) {
            BlockState s = level.getBlockState(m.set(x, y - d, z));
            reads++;
            if (s.isAir()) continue;
            if (s.getFluidState().is(FluidTags.WATER)) {
                shoreZone(x, y - d, z, src);
                pillows(x, y - d, z, side);
                return true;
            }
            return false;
        }
        return false;
    }

    /** Water columns given their pillows (or looked at and left), so that each is looked at once. */
    private final LongOpenHashSet pillowed = new LongOpenHashSet();
    /** The most water columns a flow looks at for pillows, and how deep their water is followed up and down. */
    static final int PILLOW_COLUMNS_MOST = 1024, PILLOW_DEPTH = 8;
    long pillowBlocks, pillowColumns;

    /**
     * Pillow lava on the floor of the still water at {@code (x, y, z)} beside the lava, and on the floor of the column
     * beyond it, away from the shore (round 395, reserve Y3; {@link PillowRule}). Water that runs (a river, a falling
     * edge) and a floor with kelp or a block entity are left. Each lobe takes the water's place with the flags that
     * leave Flowing Fluids no water to move ({@link FlowingFluidsRivers#takeUpFlags()}), air first. A few dozen block
     * reads for each column, once a flow.
     */
    private void pillows(int x, int y, int z, int side) {
        for (int row = 0; row < PillowRule.ROWS; row++) {
            if (!pillowColumn(x + SX[side] * row, y, z + SZ[side] * row, row)) return;
        }
    }

    /** One water column's pillows; false where it is no still water (the row beyond it is then not looked at). */
    private boolean pillowColumn(int x, int y, int z, int row) {
        if (pillowed.size() >= PILLOW_COLUMNS_MOST || !pillowed.add(key(x, z)) || !Loaded.at(level, x, z)) return false;
        if (!stillWater(level.getBlockState(n.set(x, y, z)))) return false;
        int top = y, bed = y - 1;
        for (int d = 0; d < PILLOW_DEPTH && stillWater(level.getBlockState(n.set(x, top + 1, z))); d++) top++;
        BlockState floor = null;
        for (int d = 0; d < PILLOW_DEPTH; d++, bed--) {
            floor = level.getBlockState(n.set(x, bed, z));
            if (!stillWater(floor)) break;
        }
        reads += (top - y) + (y - bed) + 2;
        if (floor == null || stillWater(floor) || !floor.isSolid() || floor.hasBlockEntity()) return false;
        // A pool, a canal or a field's water stays clear (round 406): its floor or its side laid by a player, or
        // farmland beside it, as a small pond is asked (LavaFlow.pondFace), whatever lavaFillsPonds says.
        if (PlayerBuilt.contains(level, n.set(x, bed, z))) return false;
        for (int d = 0; d < 4; d++) {
            n.set(x + SX[d], y, z + SZ[d]);
            if (!Loaded.at(level, n)) continue;
            reads++;
            if (PlayerBuilt.contains(level, n) || level.getBlockState(n).is(Blocks.FARMLAND)) return false;
        }
        int high = PillowRule.high(top - bed, row, jitter(x, 0x0B57, z));
        pillowColumns++;
        int flags = FlowingFluidsRivers.takeUpFlags();
        for (int i = 1; i <= high; i++) {
            n.set(x, bed + i, z);
            if (PlayerBuilt.contains(level, n)) break;
            double h = jitter(x, bed + i, z);
            BlockState rock = h < 0.2 ? Blocks.OBSIDIAN.defaultBlockState()
                    : h < 0.6 ? Blocks.SMOOTH_BASALT.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
            level.setBlock(n, Blocks.AIR.defaultBlockState(), flags);
            level.setBlock(n, com.jeladastudios.ftsgeology.compat.tfc.TfcCompat.translate(level, n.immutable(), rock), flags);
            pillowBlocks++;
        }
        return true;
    }

    /** Still water a pillow may take the place of: a vanilla water source, or seagrass standing in one. */
    private static boolean stillWater(BlockState s) {
        return s.is(Blocks.WATER) && s.getFluidState().isSource() || s.is(Blocks.SEAGRASS);
    }

    /** How far down a drop beside the lava is looked at for water. */
    static final int DROP = 3;

    private boolean burnable(BlockState s, int side) {
        return s.isFlammable(level, m, TOWARD[side]);
    }

    private void heat(int x, int y, int z, long src, int stage, boolean thin, long now) {
        add(fires, x, y, z, src, now + LavaHeat.ignitionTicks(stage, thin, flow.clock(), jitter(x, y, z)));
    }

    private double jitter(int x, int y, int z) {
        long k = BlockPos.asLong(x, y, z) * 0x9E3779B97F4A7C15L;
        k ^= k >>> 29;
        k *= 0xBF58476D1CE4E5B9L;
        k ^= k >>> 32;
        return (k >>> 11) * 0x1.0p-53;
    }

    /** Whether the block at {@code (x, y, z)} is open over a snow block: air, or snow layers. */
    private boolean open(int x, int y, int z) {
        BlockState s = level.getBlockState(n.set(x, y, z));
        reads++;
        return s.isAir() || s.is(Blocks.SNOW);
    }

    /** Whether height {@code y} is at or over a column's model ground {@code top}; never for an unknown one. */
    static boolean overGround(int y, int top) {
        return top != Integer.MIN_VALUE && y >= top;
    }

    private void add(Queue q, int x, int y, int z, long src, long due) {
        long p = BlockPos.asLong(x, y, z);
        if (seen.contains(p)) return;
        if (PlayerBuilt.contains(level, m.set(x, y, z))) return;
        if (q.full()) {
            queueFull++;
            return;
        }
        seen.add(p);
        q.push(p, src, due);
    }

    /** A block the flow's own column covers as it is written: counted, with a wisp now and then. */
    void under(int x, int y, int z, BlockState was) {
        if (was.is(Blocks.SNOW)) {
            snowUnder += was.getValue(SnowLayerBlock.LAYERS);
        } else if (was.is(BlockTags.LEAVES) || TerrainProbe.isVegetation(was)) {
            plantsUnder++;
            puff(ParticleTypes.SMOKE, x, y, z, smoke, 3);
            // A crown's leaf the lava covers: the tree it hangs from goes, found from the leaves and logs round it.
            if (treeLike(was)) {
                long src = key(x, z), due = level.getGameTime() + LavaHeat.plantTicks(LavaHeat.OPEN, jitter(x, y, z));
                for (Direction d : Direction.values()) {
                    if (d == Direction.DOWN) continue;
                    n.set(x + d.getStepX(), y + d.getStepY(), z + d.getStepZ());
                    if (!Loaded.at(level, n)) continue;
                    reads++;
                    if (treeLike(level.getBlockState(n))) add(fires, n.getX(), n.getY(), n.getZ(), src, due);
                }
            }
        }
    }

    /** A block of a natural tree: a log not stripped, or leaves the game may rot (not set to stay). */
    static boolean treeLike(BlockState s) {
        if (s.is(BlockTags.LOGS)) return !stripped(s);
        return s.is(BlockTags.LEAVES) && !(s.hasProperty(LeavesBlock.PERSISTENT) && s.getValue(LeavesBlock.PERSISTENT));
    }

    /** A stripped log: wood a player worked (or a felled trunk), never a standing tree's. */
    static boolean stripped(BlockState s) {
        return BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().startsWith("stripped_");
    }

    /** Ice of frozen ponds melted beside the lava. */
    int icesMelted;

    /** A shore the flow's own quench made (water under its lava set to rock): it steams as a shore does. */
    void steamAt(int x, int y, int z, long src) {
        shoreZone(x, y, z, src);
    }

    private void shoreZone(int x, int y, int z, long src) {
        long zone = LavaHeat.zone(x, z);
        Contacts c = shore.get(zone);
        if (c == null) {
            // The shore moves on as the lava builds out: the zone that opened first is the likeliest to lie inland now.
            if (shore.size() >= MOST_ZONES) shore.removeFirst();
            shore.put(zone, c = new Contacts());
        }
        c.note(BlockPos.asLong(x, y, z), src, level.getGameTime());
    }

    /**
     * Where lava and water met in one shore zone, the last few places of it (round 420): a zone steamed at one place, the
     * last one found, though the lava had long built out past it.
     */
    private static final class Contacts {
        static final int KEPT = 6;
        final long[] at = new long[KEPT], src = new long[KEPT], came = new long[KEPT], hot = new long[KEPT];
        int n, next;

        void note(long place, long from, long now) {
            for (int i = 0; i < n; i++) {
                if (at[i] == place) {
                    src[i] = from;
                    hot[i] = now;
                    return;
                }
            }
            at[next] = place;
            src[next] = from;
            came[next] = hot[next] = now;
            next = (next + 1) % KEPT;
            n = Math.max(n, next == 0 ? KEPT : next);
        }

        void drop(int i) {
            n--;
            at[i] = at[n];
            src[i] = src[n];
            came[i] = came[n];
            hot[i] = hot[n];
            next = n % KEPT;
        }
    }

    /** Puffs of steam in ten ticks at the most, one a tick: as many as the shore's oldest zones used to send all at once. */
    static final int STEAMS_IN_TEN = 8;
    /** Zones asked for a puff at most, a tick. */
    private static final int ZONES_ASKED = 6;
    /** How long a place steams on after its lava has set, how long it counts as just reached, ticks. */
    private static final int WARM = 1800, JUST = 500;
    /** The share of their turns that a place of molten lava not just come, and one of set crust, take. */
    private static final double MOLTEN_TURNS = 0.6, CRUST_TURNS = 0.3;

    // ------------------------------------------------------------------ the jobs

    /** One game tick: the due jobs, the shore's steam. */
    void tick(long now) {
        long t0 = System.nanoTime();
        long end = t0 + BUDGET_NANOS;
        puffsLeft = PUFFS_A_TICK;
        int jobs = 0;
        // The trees burning first, in half the time: each block they take is a set with all its updates. Then plants
        // and snow, they cost a set each; fires behind, held by the bucket, and the trees still to be found.
        burns(now, t0 + BUDGET_NANOS / 2);
        jobs = plants(now, jobs, end);
        jobs = melts(now, jobs, end);
        jobs = lights(now, jobs, end);
        rims(now, end);
        if (now % 10 < STEAMS_IN_TEN && !shore.isEmpty()) steam(now);
        long took = System.nanoTime() - t0;
        iJobs += took;
        worstJobs = Math.max(worstJobs, took);
        worst = Math.max(worst, took + tickScan);
        worstEver = Math.max(worstEver, took + tickScan);
        if (took + tickScan > OVER_NANOS) ticksOver++;
        tickScan = 0L;
    }

    private boolean out(int jobs, long end) {
        return jobs >= JOBS || (jobs & 7) == 7 && System.nanoTime() >= end;
    }

    private int plants(long now, int jobs, long end) {
        while (!plants.empty() && plants.due() <= now && !out(jobs, end)) {
            jobs++;
            long p = plants.pos(), src = plants.src();
            plants.pop();
            if (!flow.molten(src)) continue;
            m.set(p);
            if (!Loaded.at(level, m)) continue;
            BlockState s = level.getBlockState(m);
            if (!s.getFluidState().isEmpty() || s.is(Blocks.SNOW) || !(s.is(BlockTags.LEAVES) || TerrainProbe.isVegetation(s))) continue;
            // A tall plant's other half goes with it (all updates); anything else quietly, its neighbours untouched.
            level.setBlock(m, Blocks.AIR.defaultBlockState(), s.getBlock() instanceof DoublePlantBlock ? Block.UPDATE_ALL
                    : FlowingFluidsRivers.airFlags(s));
            plantsGone++;
            puff(ParticleTypes.SMOKE, m.getX(), m.getY(), m.getZ(), smoke, 4);
        }
        return jobs;
    }

    /** The ground round the lava columns due, scorched ({@link LavaDress#scorchAt}, round 406). */
    private void rims(long now, long end) {
        for (int i = 0; i < RIMS_A_TICK && !rims.isEmpty() && rimsDue.firstLong() <= now; i++) {
            if (System.nanoTime() >= end) return;
            long src = rims.dequeueLong();
            rimsDue.dequeueLong();
            int x = (int) (src >> 32), z = (int) src;
            int foot = flow.groundTop(x, z), top = flow.lavaTop(x, z);
            if (foot == Integer.MIN_VALUE) continue;
            int reach = com.jeladastudios.ftsgeology.volcano.lava.ScorchRule.reach(x, z);
            boolean later = false;
            for (int dz = -reach; dz <= reach; dz++) {
                for (int dx = -reach; dx <= reach; dx++) {
                    if (com.jeladastudios.ftsgeology.volcano.lava.ScorchRule.within(dx, dz, reach)) later |= rim(x + dx, z + dz, foot, top);
                }
            }
            // Ground the lava was about to come over: looked at again, for where it ran off without, a green block was
            // left standing in the flow (round 409).
            if (later && rims.size() < MOST_RIMS) {
                rims.enqueue(src);
                rimsDue.enqueue(now + RIM_AGAIN);
            }
        }
    }

    /** Ticks until ground the lava was about to come over is looked at again. */
    private static final int RIM_AGAIN = 300;

    /** Scorches one column's ground; true where lava waits to be written there, so that it is to be asked again. */
    private boolean rim(int x, int z, int foot, int top) {
        long k = key(x, z);
        if (!rimDone.contains(k) && flow.awaitsLava(x, z)) return true;
        if (rimDone.contains(k) || flow.hadLava(x, z) || !Loaded.near(level, x, z, 1)) return false;
        int y = LavaDress.surface(level, x, z, m);
        reads += 2;
        // Up or down a bank it may be another column's lava that reaches it: asked again then.
        if (y != Integer.MIN_VALUE && !com.jeladastudios.ftsgeology.volcano.lava.ScorchRule.level(y, foot, top)) return false;
        rimDone.add(k);
        rimLooked++;
        if (y == Integer.MIN_VALUE || PlayerBuilt.contains(level, m.set(x, y, z))
                || PlayerBuilt.contains(level, m.set(x, y + 1, z)) || LavaFlows.owns(level, x, z) && !flow.owns(x, z)) return false;
        BlockState now = LavaDress.scorchAt(level, x, y, z, m);
        if (now == null) return false;
        rimScorched++;
        flow.stepScorched(x, z, now);
        return false;
    }

    private int melts(long now, int jobs, long end) {
        while (!snow.empty() && snow.due() <= now && !out(jobs, end)) {
            jobs++;
            long p = snow.pos(), src = snow.src();
            snow.pop();
            if (!flow.molten(src)) continue;
            m.set(p);
            if (!Loaded.at(level, m)) continue;
            BlockState s = level.getBlockState(m);
            int layers;
            if (s.is(Blocks.SNOW)) layers = s.getValue(SnowLayerBlock.LAYERS);
            else if (s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW)) layers = 8;
            else continue;
            // Snow that is the ground of a column the lava has come into since stays: it bears that lava now.
            if (layers == 8 && !overGround(m.getY(), flow.groundTop(m.getX(), m.getZ())) && flow.holdsLava(m.getX(), m.getZ())) {
                continue;
            }
            int left = LavaHeat.snowAfter(layers);
            BlockState to = left == 0 ? Blocks.AIR.defaultBlockState()
                    : Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, left);
            level.setBlock(m, to, FlowingFluidsRivers.airFlags(s));
            snowLayers++;
            puff(com.jeladastudios.ftsgeology.registry.ModParticles.LAVA_STEAM.get(), m.getX(), m.getY(), m.getZ(), smoke, 1);
            if (left > 0) {
                snow.push(p, src, now + LavaHeat.SNOW_LAYER_TICKS);
            } else {
                // Gone: snow that was the ground leaves its column lower; the model reads it again, and the snow
                // block under it melts on down to the lava's foot (round 385).
                int x = m.getX(), y = m.getY(), z = m.getZ();
                flow.reground(x, z);
                int foot = flow.groundTop((int) (src >> 32), (int) src);
                if (foot != Integer.MIN_VALUE && LavaHeat.snowMeltsOn(y, foot) && !snow.full()
                        && Loaded.at(level, n.set(x, y - 1, z)) && !PlayerBuilt.contains(level, n)) {
                    BlockState under = level.getBlockState(n);
                    if (under.is(Blocks.SNOW_BLOCK) || under.is(Blocks.POWDER_SNOW)) {
                        snow.push(BlockPos.asLong(x, y - 1, z), src, now + LavaHeat.SNOW_LAYER_TICKS);
                    }
                }
            }
        }
        return jobs;
    }

    private int lights(long now, int jobs, long end) {
        boolean on = firesOn();
        while (!fires.empty() && fires.due() <= now && !out(jobs, end)) {
            if (!tokens.any(now)) break; // the bucket is empty: the rest wait for it
            jobs++;
            long p = fires.pos(), src = fires.src();
            fires.pop();
            if (!flow.molten(src)) {
                firesLeft++;
                continue;
            }
            m.set(p);
            if (burning.contains(p)) continue; // its tree is going already
            if (Loaded.at(level, m)) {
                BlockState t = level.getBlockState(m);
                if (treeLike(t)) {
                    // A find reads a few hundred blocks: it starts only while the tick has time left, it counts as
                    // the jobs its reads come to, and the tick ends when it has run past the time.
                    if (System.nanoTime() >= end) {
                        fires.push(p, src, now);
                        break;
                    }
                    long reads0 = treeReads, f0 = System.nanoTime();
                    int why = burn(p, now);
                    long f1 = System.nanoTime();
                    worstFind = Math.max(worstFind, f1 - f0);
                    finds++;
                    if (f1 - f0 > 250_000L) slowFinds++;
                    jobs += 1 + (int) Math.min(JOBS, (treeReads - reads0) / READS_A_JOB);
                    if (f1 >= end) jobs = JOBS;
                    if (why == TreeFill.OK) {
                        tokens.take(now);
                        continue;
                    }
                    // No tree: leaves no log holds go as a plant would; a post or a tree against built wood is left
                    // to the fire rule below, as before.
                    if (why == TreeFill.NO_TREE && t.is(BlockTags.LEAVES)) {
                        level.setBlock(m, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        plantsGone++;
                        continue;
                    }
                }
            }
            if (!on) {
                firesLeft++;
                continue;
            }
            if (!fireSafe(m.getX() >> 4, m.getZ() >> 4)) {
                firesLeft++;
                continue;
            }
            BlockState s = level.getBlockState(m);
            if (!s.isFlammable(level, m, Direction.UP)) {
                firesLeft++;
                continue;
            }
            if (light(m)) {
                tokens.take(now);
                ignitions++;
            } else {
                noRoom++;
            }
        }
        return jobs;
    }

    /** Sets fire in the first air beside a burnable block where fire can stand; false where there is none. */
    private boolean light(BlockPos at) {
        for (Direction d : LIGHT_ORDER) {
            n.setWithOffset(at, d);
            if (!level.getBlockState(n).isAir()) continue;
            BlockState fire = BaseFireBlock.getState(level, n);
            if (!fire.canSurvive(level, n)) continue;
            level.setBlock(n, fire, Block.UPDATE_ALL);
            return true;
        }
        return false;
    }

    private static final Direction[] LIGHT_ORDER = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST,
            Direction.WEST, Direction.DOWN};

    /**
     * Fire only where the land round it is loaded and ticking: a fire placed is looked round by the game and by other
     * mods, and a block read in land not loaded makes the server load it there and then (as {@code
     * CalderaFallout.fireSafe}).
     */
    private boolean fireSafe(int cx, int cz) {
        if (!level.shouldTickBlocksAt(ChunkPos.asLong(cx, cz))) return false;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, cx + dx, cz + dz)) return false;
            }
        }
        return true;
    }

    /**
     * One puff of the shore's steam (round 420: one a tick, all along the shore in turn; until then eight at once every ten
     * ticks, always from the eight zones that had opened first, so the lava steamed where it had come in and nowhere
     * else). Every zone where lava touches water comes once a round, in no order; one the lava has just reached always
     * puffs, one where it lies longer or has a crust over it less often. A place whose water is gone is let go.
     */
    private void steam(long now) {
        for (int k = 0; k < ZONES_ASKED && puffsLeft > 0 && !shore.isEmpty(); k++) {
            if (turn >= turns.length) {
                turns = shore.keySet().toLongArray();
                it.unimi.dsi.fastutil.longs.LongArrays.shuffle(turns, SHUFFLE);
                turn = 0;
            }
            long zone = turns[turn++];
            Contacts c = shore.get(zone);
            if (c == null) continue;
            int i = place(c, now);
            if (i < 0) {
                if (c.n == 0) shore.remove(zone);
                continue;
            }
            double often = now - c.came[i] < JUST ? 1 : c.hot[i] == now ? MOLTEN_TURNS : CRUST_TURNS;
            if (level.random.nextDouble() > often || !steam.due(zone, now)) continue;
            m.set(c.at[i]);
            puffsLeft--;
            steamPuffs++;
            laze(m.getX() + 0.5, m.getY() + 1.0, m.getZ() + 0.5);
            if (level.random.nextInt(3) == 0) {
                level.playSound(null, m, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 1.5f,
                        0.6f + 0.4f * level.random.nextFloat());
            }
            return;
        }
    }

    private static final java.util.Random SHUFFLE = new java.util.Random();

    /** One of a zone's places that still steams, any of them, or -1; those that do no more are dropped. */
    private int place(Contacts c, long now) {
        for (int k = 0; k < Contacts.KEPT && c.n > 0; k++) {
            int i = level.random.nextInt(c.n);
            m.set(c.at[i]);
            if (!Loaded.at(level, m)) return -1;
            if (flow.molten(c.src[i])) c.hot[i] = now;
            // Water its lava set to rock at once boils for a moment; the rest steams only while there is water there.
            boolean wet = now - c.came[i] < 60 || level.getFluidState(m).is(FluidTags.WATER);
            if (wet && now - c.hot[i] < WARM) return i;
            c.drop(i);
        }
        return -1;
    }

    /** Players further than this from a shore get no laze plume, blocks. */
    static final int LAZE_RANGE = 192;

    /**
     * A puff of laze where lava meets water (round 389): steam rising off the shore. Lava entering water raises a white
     * plume seen from afar (Hawaii's ocean entries), so it is sent to every player within {@link #LAZE_RANGE} blocks
     * whatever their particle range.
     *
     * <p>Round 399 (the owner's wish of round 395): a few of the mod's own white steam puffs, long-lived and slow as a
     * campfire's smoke, on the wind, and nothing else. The burst of vanilla clouds, the clouds sent one by one and the
     * grey columns of signal smoke went: they made the shore a thick, speckled, grey and white wall. How many of the
     * puffs a client draws is its own setting ({@code lavaSteam}).</p>
     */
    private void laze(double x, double y, double z) {
        // On the wind (round 394, T6): every puff is given the wind's speed, so the steam leans and drifts downwind as it
        // rises instead of standing still over the shore.
        double[] w = com.jeladastudios.ftsgeology.weather.Atmosphere.wind(level, x, z);
        double wx = w[0], wz = w[1];
        for (net.minecraft.server.level.ServerPlayer p : level.players()) {
            double dx = p.getX() - x, dz = p.getZ() - z;
            if (dx * dx + dz * dz > (double) LAZE_RANGE * LAZE_RANGE) continue;
            for (int k = 0; k < STEAM_BILLOWS; k++) {
                double ox = (level.random.nextDouble() - 0.5) * 3.0, oz = (level.random.nextDouble() - 0.5) * 3.0;
                level.sendParticles(p, com.jeladastudios.ftsgeology.registry.ModParticles.LAVA_STEAM.get(), true,
                        x + ox, y + 0.2 + 0.6 * level.random.nextDouble(), z + oz, 0,
                        wx + (level.random.nextDouble() - 0.5) * 0.01, 0.05 + 0.04 * level.random.nextDouble(),
                        wz + (level.random.nextDouble() - 0.5) * 0.01, 1.0);
            }
        }
    }

    /** White steam puffs a laze puff sends on the wind (round 399: twelve, and no clouds or signal smoke). */
    static final int STEAM_BILLOWS = 12;

    private void puff(net.minecraft.core.particles.SimpleParticleType type, int x, int y, int z, LavaHeat.Puffs gap, int count) {
        if (puffsLeft <= 0 || !gap.due(LavaHeat.zone(x, z), level.getGameTime())) return;
        puffsLeft--;
        smokePuffs++;
        level.sendParticles(type, x + 0.5, y + 0.6, z + 0.5, count, 0.3, 0.2, 0.3, 0.01);
    }

    /** Zones steaming now. */
    int shoreZones() {
        return shore.size();
    }

    // ------------------------------------------------------------------ trees burning away (round 355, item L5)

    /**
     * Trees burning at once at most, the ticks one takes to go when the time allows, the blocks all of them take a
     * tick at most, and the blocks they take a tick however short of time (so that a tree always goes in the end).
     */
    static final int MOST_BURNS = 24, BURN_TICKS = 60, TREE_BLOCKS_A_TICK = 48, TREE_BLOCKS_AT_LEAST = 4;
    /** Block reads of a tree find that count as one job. */
    static final int READS_A_JOB = 32;
    /** Flame and smoke packets of the burning trees a tick at most; a burning tree puffs every third tick. */
    static final int TREE_PUFFS_A_TICK = 6, PUFF_EVERY = 3;

    /** One tree going: its blocks in the order they go, how far it has got, how many go a tick. */
    private static final class Burn {
        final long[] blocks;
        final int perTick;
        final long started;
        int next;

        Burn(long[] blocks, long started) {
            this.blocks = blocks;
            this.started = started;
            this.perTick = Math.max(1, (blocks.length + BURN_TICKS - 1) / BURN_TICKS);
        }
    }

    private final java.util.ArrayDeque<Burn> burns = new java.util.ArrayDeque<>();
    /** Every block of a tree taken or being taken: a tree is found once however many of its blocks the lava touches. */
    private final LongOpenHashSet burning = new LongOpenHashSet();
    private final BlockPos.MutableBlockPos w = new BlockPos.MutableBlockPos();
    /**
     * The blocks one find has read, by packed position: the kind in the low byte, a leaf's distance above it. A find
     * asks of the same block many times over (each log looks at the 26 round it), and reads it once.
     */
    private Long2IntOpenHashMap findSeen = new Long2IntOpenHashMap();
    /** The chunks one find has asked of: bit 1 loaded, bit 2 something a player placed in it. */
    private final Long2ByteOpenHashMap findChunks = new Long2ByteOpenHashMap();
    /** Whether each chunk holds a structure's reference, over the flow's life (structures do not come and go). */
    private final Long2ByteOpenHashMap structureChunks = new Long2ByteOpenHashMap();
    private static final int SEEN_NONE = -1;

    private int findChunk(int x, int z) {
        long ck = ChunkPos.asLong(x >> 4, z >> 4);
        byte b = findChunks.get(ck);
        if (b == 0) {
            boolean loaded = Loaded.at(level, x, z);
            b = (byte) (4 | (loaded ? 1 : 0) | (loaded && PlayerBuilt.anyIn(level, x >> 4, z >> 4) ? 2 : 0));
            findChunks.put(ck, b);
        }
        return b;
    }

    private final TreeFill.World world = new TreeFill.World() {
        @Override
        public int kind(int x, int y, int z) {
            long at = BlockPos.asLong(x, y, z);
            int seen = findSeen.get(at);
            if (seen != SEEN_NONE) return seen & 0xFF;
            int ch = findChunk(x, z);
            if ((ch & 1) == 0) return TreeFill.UNKNOWN;
            w.set(x, y, z);
            BlockState s = level.getBlockState(w);
            treeReads++;
            int k, d = 0;
            if (s.isAir()) {
                k = TreeFill.OTHER;
            } else {
                boolean log = s.is(BlockTags.LOGS), leaf = s.is(BlockTags.LEAVES);
                boolean placed = (ch & 2) != 0 && PlayerBuilt.contains(level, w);
                if (log || leaf) {
                    k = !treeLike(s) || placed ? TreeFill.BUILT : log ? TreeFill.LOG : TreeFill.LEAF;
                    if (leaf) d = s.hasProperty(LeavesBlock.DISTANCE) ? s.getValue(LeavesBlock.DISTANCE) : TreeFill.LEAF_REACH;
                } else {
                    k = builtWood(s) || placed ? TreeFill.BUILT : TreeFill.OTHER;
                }
            }
            findSeen.put(at, k | d << 8);
            return k;
        }

        @Override
        public int leafDistance(int x, int y, int z) {
            int seen = findSeen.get(BlockPos.asLong(x, y, z));
            if (seen != SEEN_NONE && (seen & 0xFF) == TreeFill.LEAF) return seen >>> 8;
            BlockState s = level.getBlockState(w.set(x, y, z));
            treeReads++;
            return s.hasProperty(LeavesBlock.DISTANCE) ? s.getValue(LeavesBlock.DISTANCE) : TreeFill.LEAF_REACH;
        }
    };

    /**
     * Whether a structure's piece or a player's block stands at a trunk's foot ({@code FelledTrees.built}); a chunk
     * with no structure's reference in it is asked of once over the flow's life, not at every tree.
     */
    private boolean builtBy(BlockPos p) {
        if (PlayerBuilt.contains(level, p)) return true;
        long ck = ChunkPos.asLong(p.getX() >> 4, p.getZ() >> 4);
        byte b = structureChunks.get(ck);
        if (b == 0) {
            b = level.structureManager().hasAnyStructureAt(p) ? (byte) 2 : (byte) 1;
            structureChunks.put(ck, b);
        }
        return b == 2 && FelledTrees.built(level, p);
    }

    // What status reports of the trees.
    long treesFound, treesGone, treeBlocks, treeBlocksLeft, treeReads;
    final long[] treesRefused = new long[6];
    long treesInStructures;

    /**
     * What a player builds of wood and the like, against which a log is a post or a beam: planks and their shapes,
     * doors, fences, glass, wool, beds, anything holding a block entity (a chest, a sign) but a wild bee nest.
     */
    private static boolean builtWood(BlockState s) {
        return s.is(BlockTags.PLANKS) || s.is(BlockTags.WOODEN_SLABS) || s.is(BlockTags.WOODEN_STAIRS)
                || s.is(BlockTags.WOODEN_FENCES) || s.is(BlockTags.FENCE_GATES) || s.is(BlockTags.WOODEN_DOORS)
                || s.is(BlockTags.WOODEN_TRAPDOORS) || s.is(BlockTags.WOODEN_PRESSURE_PLATES) || s.is(BlockTags.WOODEN_BUTTONS)
                || s.is(BlockTags.IMPERMEABLE) || s.is(BlockTags.WOOL) || s.is(BlockTags.BEDS) || s.is(BlockTags.WALL_SIGNS)
                || s.hasBlockEntity() && !s.is(Blocks.BEE_NEST); // a nest hangs on a natural trunk
    }

    /**
     * Finds the tree the block at {@code p} is part of and sets it burning away; {@link TreeFill#OK} when it does,
     * else why not (counted). A tree a structure stands round (a village's) is left too.
     */
    private int burn(long p, long now) {
        treesFound++;
        // Fresh memory for each find: what it read is let go with it, and a big one's table with it.
        if (findSeen.size() > 4096) findSeen = new Long2IntOpenHashMap();
        else findSeen.clear();
        findSeen.defaultReturnValue(SEEN_NONE);
        findChunks.clear();
        long d0 = System.nanoTime();
        TreeFill.Result r = TreeFill.find(world, BlockPos.getX(p), BlockPos.getY(p), BlockPos.getZ(p), TreeFill.CAP);
        worstFill = Math.max(worstFill, System.nanoTime() - d0);
        if (!r.ok()) {
            treesRefused[r.why]++;
            return r.why;
        }
        // The trunk's foot: no structure's piece round it (a village's tree, a ruin's beams).
        long foot = r.blocks[r.blocks.length - 1];
        w.set(TreeFill.x(foot), TreeFill.y(foot), TreeFill.z(foot));
        long d1 = System.nanoTime();
        boolean byStructure = builtBy(w);
        worstBuiltBy = Math.max(worstBuiltBy, System.nanoTime() - d1);
        if (byStructure) {
            treesInStructures++;
            treesRefused[TreeFill.BUILT_BY]++;
            return TreeFill.BUILT_BY;
        }
        if (burns.size() >= MOST_BURNS) {
            queueFull++;
            return TreeFill.TOO_BIG;
        }
        for (long b : r.blocks) burning.add(b); // packed as BlockPos packs
        burns.add(new Burn(r.blocks, now));
        // The roar of a tree catching, from its middle.
        long mid = r.blocks[r.blocks.length - 1 - r.logs / 2];
        level.playSound(null, w.set(TreeFill.x(mid), TreeFill.y(mid), TreeFill.z(mid)), SoundEvents.FIRE_AMBIENT,
                SoundSource.BLOCKS, 2.0f, 0.7f + 0.3f * level.random.nextFloat());
        return TreeFill.OK;
    }

    /**
     * One tick of the trees burning: each takes its share of blocks, crown first and trunk last, with flame and smoke
     * where they go and the crackle of fire; a trunk gone, the lava is let into the columns it stood in. Each block is
     * taken only while it is still the tree's (not cut, not built on since). Stops at {@code deadline} ({@link
     * System#nanoTime}), looked at every few blocks, once {@link #TREE_BLOCKS_AT_LEAST} have gone: with many trees
     * burning at once they take longer than three seconds, never more of the tick.
     */
    private void burns(long now, long deadline) {
        if (burns.isEmpty()) return;
        int left = TREE_BLOCKS_A_TICK, puffs = TREE_PUFFS_A_TICK, done = 0;
        var it = burns.iterator();
        while (it.hasNext() && left > 0) {
            Burn b = it.next();
            int take = Math.min(b.perTick, left);
            long lastSet = Long.MIN_VALUE;
            for (int i = 0; i < take && b.next < b.blocks.length; i++) {
                if (done >= TREE_BLOCKS_AT_LEAST && (done & 3) == 0 && System.nanoTime() >= deadline) {
                    left = 0;
                    break;
                }
                long p = b.blocks[b.next++];
                left--;
                done++;
                w.set(TreeFill.x(p), TreeFill.y(p), TreeFill.z(p));
                if (!Loaded.at(level, w)) {
                    treeBlocksLeft++;
                    continue;
                }
                BlockState s = level.getBlockState(w);
                if (!treeLike(s) || PlayerBuilt.contains(level, w)) {
                    treeBlocksLeft++;
                    continue;
                }
                // All updates: the snow on the crown and the vines on the trunk drop away with it, as they would.
                level.setBlock(w, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                treeBlocks++;
                lastSet = p;
                if (s.is(BlockTags.LOGS)) flow.groundFreed(w.getX(), w.getZ());
            }
            long age = now - b.started;
            if (lastSet != Long.MIN_VALUE && puffs > 0 && age % PUFF_EVERY == 0) {
                puffs--;
                double x = TreeFill.x(lastSet) + 0.5, y = TreeFill.y(lastSet) + 0.5, z = TreeFill.z(lastSet) + 0.5;
                level.sendParticles(age % (2 * PUFF_EVERY) == 0 ? ParticleTypes.FLAME : ParticleTypes.LARGE_SMOKE,
                        x, y, z, 6, 0.5, 0.5, 0.5, 0.02);
                smokePuffs++;
            }
            if (lastSet != Long.MIN_VALUE && age > 0 && age % 20 == 0) {
                level.playSound(null, w.set(TreeFill.x(lastSet), TreeFill.y(lastSet), TreeFill.z(lastSet)),
                        SoundEvents.FIRE_AMBIENT, SoundSource.BLOCKS, 1.5f, 0.8f + 0.3f * level.random.nextFloat());
            }
            if (b.next >= b.blocks.length) {
                treesGone++;
                it.remove();
            }
        }
    }

    /** Trees still burning away, and lava columns that have yet to scorch their rim. */
    int burning() {
        return burns.size() + rims.size();
    }

    /** Blocks waiting in the three queues. */
    int queued() {
        return plants.size + fires.size + snow.size;
    }

    /** The figures for the status line; the time sums start again. */
    String status(long ticks) {
        double n = Math.max(1L, ticks);
        String s = String.format(java.util.Locale.ROOT,
                "LAVA_TOUCH ignitions=%d firesLeft=%d noRoom=%d plants=%d plantsUnder=%d snowLayers=%d snowUnder=%d "
                        + "trees=%d treesGone=%d burning=%d treeBlocks=%d treeBlocksLeft=%d refused(none/built/big/bare/unloaded)="
                        + "%d/%d/%d/%d/%d inStructure=%d treeReads=%d "
                        + "rimScorched=%d rimLooked=%d rimsWaiting=%d quenched=%d pillowColumns=%d pillowBlocks=%d shoreZones=%d steamPuffs=%d smokePuffs=%d queued=%d full=%d scans=%d reads=%d "
                        + "mean=%.4f scan=%.4f jobs=%.4f worst=%.3f ms (one scan %.3f, jobs %.3f) "
                        + "worstEver=%.3f worstFind=%.3f ms ticksOver0.5=%d fill=%.3f builtBy=%.3f finds=%d slowFinds=%d",
                ignitions, firesLeft, noRoom, plantsGone, plantsUnder, snowLayers, snowUnder, treesFound, treesGone,
                burns.size(), treeBlocks, treeBlocksLeft, treesRefused[TreeFill.NO_TREE], treesRefused[TreeFill.BUILT_BY],
                treesRefused[TreeFill.TOO_BIG], treesRefused[TreeFill.BARE], treesRefused[TreeFill.NOT_LOADED],
                treesInStructures, treeReads, rimScorched, rimLooked, rims.size(), quenched, pillowColumns, pillowBlocks, shore.size(),
                steamPuffs, smokePuffs, queued(), queueFull, scans, reads, (iScan + iJobs) / 1e6 / n, iScan / 1e6 / n,
                iJobs / 1e6 / n, worst / 1e6, worstScan / 1e6, worstJobs / 1e6, worstEver / 1e6, worstFind / 1e6, ticksOver, worstFill / 1e6, worstBuiltBy / 1e6, finds, slowFinds);
        iScan = iJobs = worst = worstScan = worstJobs = 0L;
        return s;
    }

    /** Mean interaction cost a tick over the ticks given, ms, without starting the sums again. */
    double meanMs(long ticks) {
        return (iScan + iJobs) / 1e6 / Math.max(1L, ticks);
    }

    /**
     * A bounded queue of blocks with their source column and due tick, the soonest due first (a binary heap): a log
     * slow to catch at its head does not hold back the plants, the snow and the quicker fires behind it.
     */
    static final class Queue {
        final long[] pos, src, due;
        int size;

        Queue(int cap) {
            pos = new long[cap];
            src = new long[cap];
            due = new long[cap];
        }

        boolean full() {
            return size == pos.length;
        }

        boolean empty() {
            return size == 0;
        }

        void push(long p, long s, long d) {
            int i = size++;
            while (i > 0) {
                int up = (i - 1) >> 1;
                if (due[up] <= d) break;
                move(up, i);
                i = up;
            }
            pos[i] = p;
            src[i] = s;
            due[i] = d;
        }

        long pos() {
            return pos[0];
        }

        long src() {
            return src[0];
        }

        long due() {
            return due[0];
        }

        void pop() {
            int last = --size;
            if (last == 0) return;
            long p = pos[last], s = src[last], d = due[last];
            int i = 0;
            while (true) {
                int c = 2 * i + 1;
                if (c >= last) break;
                if (c + 1 < last && due[c + 1] < due[c]) c++;
                if (due[c] >= d) break;
                move(c, i);
                i = c;
            }
            pos[i] = p;
            src[i] = s;
            due[i] = d;
        }

        private void move(int from, int to) {
            pos[to] = pos[from];
            src[to] = src[from];
            due[to] = due[from];
        }
    }
}
