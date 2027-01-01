// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.BasaltLayerBlock;
import com.jeladastudios.ftsgeology.block.VolcanicAshBlock;
import com.jeladastudios.ftsgeology.compat.DynamicTreesFelling;
import com.jeladastudios.ftsgeology.compat.FlowingFluidsRivers;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.Collapse;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.quake.QuakeQuiet;
import com.jeladastudios.ftsgeology.quake.ShakingDamage;
import com.jeladastudios.ftsgeology.quake.Structural;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.Diagnostics;
import com.jeladastudios.ftsgeology.util.Loaded;
import com.jeladastudios.ftsgeology.volcano.lahar.LaharLaw;
import com.jeladastudios.ftsgeology.volcano.lahar.LaharModel;
import com.jeladastudios.ftsgeology.volcano.lahar.MudRule;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

/**
 * One lahar in a world (round 409): the mud of {@link LaharModel}, run by the lava flows' grid, written as blocks of mud
 * and settled into a deposit. {@link Lahars} starts, ticks and saves them.
 *
 * <h2>What the mud runs over</h2>
 * Each block column is read once, as the mud comes to it: its ground under the plants, the snow, the loose ash and the
 * trees' leaves. A half step is ground half a block high and comes back if the mud passes on. A trunk stands and the
 * mud goes round it, unless it is knocked down ({@code eruptionsFellTrees}). Shallow water is run through on its bed and
 * put back as it was once the mud has gone by; water deeper than {@link #WADE} blocks is where the mud ends. What
 * players or villages built is never written into: a whole block of it is ground the mud can only run over once it is
 * deep enough, anything else a wall. With {@code laharsBreakBuilds} the mud's push is held against such a wall's
 * strength and the weak ones come down.
 *
 * <h2>What it leaves</h2>
 * Once the source is dry and nothing moves, six tenths of the mud are left lying as a deposit in whole blocks
 * ({@link MudRule#offset}); the rest was water. Where it lay in water the river carries it off, but for a
 * deposit that cuts the river in two: it stays as a dam ({@link #dam}). The
 * mud dries after some days ({@code laharDryDays}) into coarse dirt, dirt and gravel.
 *
 * <h2>Nothing floats</h2>
 * Mud is only ever written from a column's ground up and taken from its top down. A plant or snow on a block that goes
 * goes with it; a column with something newer standing on it (a player's block, rubble) is left as high as it is.
 * Columns out of the loaded ground wait for it, and are saved.
 */
public final class Lahar {

    public static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            new ResourceLocation(GeysersMod.MODID, "lahar"));

    enum Phase { RUN, SETTLE, WET }

    /** The deepest water the mud runs through on its bed, blocks. */
    static final int WADE = 6;
    /** How far under a column's top its ground is looked for. */
    private static final int LOOK_DOWN = 40;
    /** Ticks between two looks of the model's mud against the blocks written, and between two looks at what stands in it. */
    private static final int REFRESH = 4, HAZARD = 10;
    /** The longest a lahar runs, and how long nothing must have changed before it is taken to have stopped, ticks. */
    static final int LONGEST = 12_000, STILL = 200;
    /**
     * Once its source is dry it is taken to have stopped when, over {@link #STILL} ticks, fewer than one in this many of
     * its columns changed, or when it has crept on for this long: the last of it creeps for a quarter of an hour.
     */
    private static final int FEW = 50, CREEPS = 1600;
    /** The depth mud keeps at the edge of the loaded ground: the rest runs on out of it. */
    private static final double EDGE = 1.0;
    /** Columns waiting to be written at which the mud holds, so that what is seen keeps up with it. */
    private static final int BACKLOG = 6000;
    /** The share of the trunks in its way that deep fast mud takes. */
    private static final float FELLED = 0.5f;
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState(), MUD = Blocks.MUD.defaultBlockState();

    /** A column the mud has come to. */
    static final class Col {
        /** The block its lowest mud goes into: over whole ground, or the one a half step is in. */
        int y0;
        /** Eighths of {@link #y0} that are ground: 0, or a half step's. */
        byte base;
        /** Blocks of mud written, those to be written, and the most there is room for under what stands over it. */
        short shown, want, room = Short.MAX_VALUE;
        boolean queued, held, stained;
        /** The deepest mud that stood over it, blocks. */
        float peak;
        /** The half step in {@link #y0}, or null; the water over the ground from {@link #y0} up, or null. */
        BlockState under;
        BlockState[] wet;

        double top() {
            return y0 + base / 8.0;
        }
    }

    /** What is built in one chunk, read once per lahar. */
    private record Built(LongSet placed, List<BoundingBox> pieces) {}

    final ServerLevel level;
    final int id, x, z;
    /** What it set out with; the seconds its source runs. */
    final double volume, seconds;
    Phase phase = Phase.RUN;
    /** Game time it started, and, once it has settled, when its mud dries. */
    long startedAt, dryAt;
    private final long seed;
    private LaharModel model;
    /** Source volume and seconds run by earlier runs of the server, and volume taken up on the way. */
    private double spent, spentSeconds, picked;
    private boolean pickedFull;
    /** Whether what lies across rivers has been looked at ({@link #dam}). */
    private boolean dammed;

    final Long2ObjectOpenHashMap<Col> cols = new Long2ObjectOpenHashMap<>();
    private final LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
    /** Columns to be written whose chunk has gone; columns of ground not loaded when the mud came to them. */
    private final LongArrayList away = new LongArrayList();
    private final LongOpenHashSet waiting = new LongOpenHashSet();
    /** Trunks and builds beside the mud, looked at in turn. */
    private final LongArrayList trunks = new LongArrayList(), walls = new LongArrayList();
    private int trunkAt, wallAt;
    private final LongArrayList opened = new LongArrayList();
    private final Long2ObjectOpenHashMap<double[]> taken = new Long2ObjectOpenHashMap<>();
    private final Long2ObjectOpenHashMap<Built> built = new Long2ObjectOpenHashMap<>();
    /** The settled columns still to dry, and where the last look stopped. */
    private LongArrayList drying;
    private int dryIndex;

    private int ticks, changed, changedBefore, lookedAt, dryTick;
    private double lost;
    /** Columns whose leaves may have lost the trunk that held them, once trees went down. */
    private final LongArrayFIFOQueue crowns = new LongArrayFIFOQueue();
    private int minX, maxX, minY, maxY, minZ, maxZ;
    int columns, blocks, plants, felled, broken, hit;
    private long nanos, worst;
    private int steps;
    private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

    Lahar(ServerLevel level, int id, int x, int z, double volume) {
        this.level = level;
        this.id = id;
        this.x = x;
        this.z = z;
        this.volume = volume;
        this.seconds = LaharLaw.sourceSeconds(volume);
        this.startedAt = level.getGameTime();
        this.seed = level.getSeed() ^ net.minecraft.util.Mth.getSeed(x, id, z);
        this.minX = this.maxX = x;
        this.minZ = this.maxZ = z;
        this.minY = Integer.MAX_VALUE;
        this.maxY = Integer.MIN_VALUE;
    }

    private static long key(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    private static int kx(long k) {
        return (int) (k >> 32);
    }

    private static int kz(long k) {
        return (int) k;
    }

    // ------------------------------------------------------------------ the ground

    /** Whether mud can be put down at a column at all, asked before a lahar is started there. */
    static boolean groundAt(ServerLevel level, int x, int z) {
        return !Double.isNaN(new Lahar(level, 0, x, z, 0.0).ground(x, z));
    }

    /** The top of a column's ground for the model; NaN where the mud cannot stand. */
    private double ground(int x, int z) {
        Col c = cols.get(key(x, z));
        if (c != null) return c.top();
        if (!PyroclasticFlow.ticking(level, x, z) || !Loaded.chunk(level, x >> 4, z >> 4)) {
            waiting.add(key(x, z));
            return Double.NaN;
        }
        if (QuakeQuiet.isQuiet(level, x, z)) return Double.NaN;
        c = read(x, z);
        if (c == null) return Double.NaN;
        cols.put(key(x, z), c);
        minY = Math.min(minY, c.y0);
        maxY = Math.max(maxY, c.y0);
        return c.top();
    }

    /** Reads a column (see the class comment); null where it is a wall. */
    private Col read(int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1;
        int floor = Math.max(level.getMinBuildHeight(), y - LOOK_DOWN);
        Built b = builtIn(x >> 4, z >> 4);
        BlockState[] water = null;
        int waterTop = 0, deep = 0;
        // What stands on the ground without blocking motion, a player's torch or crop, is over the height map's top.
        for (int up = y + 1; up <= y + 2; up++) {
            BlockState s = level.getBlockState(m.set(x, up, z));
            if (!s.isAir() && b.placed().contains(m.asLong())) return null;
        }
        for (; y >= floor; y--) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir()) {
                if (water != null) return null;
                continue;
            }
            boolean own = b.placed().contains(m.asLong()) || inside(b.pieces(), x, y, z) && Collapse.built(level, s, m, b.placed(), b.pieces(), false);
            if (own) {
                walls.add(key(x, z));
                if (water != null || !whole(s)) return null;
                return col(y + 1, 0, null);
            }
            if (s.getFluidState().is(FluidTags.WATER) || s.is(Blocks.ICE) && overWater(x, y, z)) {
                if (water == null) {
                    water = new BlockState[WADE];
                    waterTop = y;
                }
                if (deep == WADE) return null;
                // A water plant is torn out: its water comes back without it.
                water[deep++] = s.getBlock() instanceof LiquidBlock || s.is(Blocks.ICE) ? s : s.getFluidState().createLegacyBlock();
                continue;
            }
            if (!s.getFluidState().isEmpty()) return null;
            if (FelledTrees.standing(s)) {
                trunks.add(key(x, z));
                return null;
            }
            // Another mod's tree or a huge mushroom: its trunk is a wall. A bough or a cap over the ground stays, and
            // the mud has only the room under it.
            if (s.is(Blocks.MUSHROOM_STEM) || DynamicTreesFelling.isTreeBlock(s) && !DynamicTreesFelling.isRooty(s)) return null;
            if (s.is(ModBlocks.VOLCANIC_ASH.get()) && water == null) {
                // The ash goes with the mud; a half step that lies under it is the ground, and is there when the mud is not.
                BlockState step = VolcanicAshBlock.less(s, 8, level.getBlockState(m.set(x, y - 1, z)));
                m.set(x, y, z);
                if (halfStep(step)) return col(y, 4, step);
            }
            if (loose(s) || TerrainProbe.isTreePart(s)) continue;
            if (water != null) {
                if (!whole(s)) return null;
                BlockState[] up = new BlockState[deep];
                for (int i = 0; i < deep; i++) up[i] = water[deep - 1 - i];
                Col c = col(waterTop - deep + 1, 0, null);
                c.wet = up;
                return c;
            }
            if (halfStep(s)) return col(y, 4, s);
            if (s.is(ModBlocks.BASALT_LAYER.get()) && s.getValue(BasaltLayerBlock.LAYERS) < 8) {
                return col(y, s.getValue(BasaltLayerBlock.LAYERS), s);
            }
            return whole(s) ? col(y + 1, 0, null) : null;
        }
        return null;
    }

    private static Col col(int y0, int base, BlockState under) {
        Col c = new Col();
        c.y0 = y0;
        c.base = (byte) base;
        c.under = under;
        return c;
    }

    private static boolean halfStep(BlockState s) {
        return s.getBlock() instanceof SlabBlock && s.getValue(SlabBlock.TYPE) == SlabType.BOTTOM && s.getFluidState().isEmpty();
    }

    /** Whether a block fills its space well enough for mud to lie on it (farmland, a path and mud itself do). */
    private boolean whole(BlockState s) {
        if (s.isCollisionShapeFullBlock(level, m)) return true;
        if (s.hasBlockEntity()) return false;
        VoxelShape v = s.getCollisionShape(level, m);
        return !v.isEmpty() && v.max(Direction.Axis.Y) >= 0.85 && v.min(Direction.Axis.X) <= 0.01 && v.max(Direction.Axis.X) >= 0.99
                && v.min(Direction.Axis.Z) <= 0.01 && v.max(Direction.Axis.Z) >= 0.99;
    }

    /** What the mud takes along and never counts as ground: plants, snow, loose ash, leaves, fallen logs, fire. */
    private static boolean loose(BlockState s) {
        return TerrainProbe.isVegetation(s) || s.is(ModBlocks.VOLCANIC_ASH.get()) || s.is(Blocks.SNOW) || s.is(Blocks.POWDER_SNOW)
                || s.is(BlockTags.LEAVES) || s.is(BlockTags.FIRE) || FelledTrees.lain(s);
    }

    /** Whether the ice at a place lies on water; {@link #m} is left there. */
    private boolean overWater(int x, int y, int z) {
        boolean water = level.getBlockState(m.set(x, y - 1, z)).getFluidState().is(FluidTags.WATER);
        m.set(x, y, z);
        return water;
    }

    /** Takes what grew or lay on a block that is gone or buried: snow, plants of any height. Vines hang by their sides. */
    private void clearOver(int x, int y, int z) {
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 0; i < 20 && y + i < level.getMaxBuildHeight(); i++) {
            BlockState s = level.getBlockState(p.set(x, y + i, z));
            if (s.isAir() || s.is(BlockTags.LEAVES) || s.is(Blocks.VINE) || !loose(s) || !gives(s, p)) return;
            takeUp(x, z, s);
            level.setBlock(p, AIR, FlowingFluidsRivers.airFlags(s));
        }
    }

    private static boolean inside(List<BoundingBox> boxes, int x, int y, int z) {
        for (BoundingBox b : boxes) if (b.isInside(x, y, z)) return true;
        return false;
    }

    private Built builtIn(int cx, int cz) {
        long k = ChunkPos.asLong(cx, cz);
        Built b = built.get(k);
        if (b == null) {
            LevelChunk chunk = level.getChunk(cx, cz);
            b = new Built(PlayerBuilt.inChunk(level, cx, cz), ShakingDamage.structureBoxes(level, chunk, level.getMinBuildHeight()));
            built.put(k, b);
        }
        return b;
    }

    // ------------------------------------------------------------------ the tick

    /** The model, put together on first use: anew, or from what a save kept ({@link #load}). */
    private LaharModel model() {
        if (model != null) return model;
        model = new LaharModel(this::ground, seed, x, z, Math.max(0.0, volume - spent), Math.max(1.0, seconds - spentSeconds));
        if (saved != null) {
            for (int i = 0; i < saved.length; i += 2) {
                model.restore(kx(saved[i]), kz(saved[i]), Double.longBitsToDouble(saved[i + 1]));
            }
            saved = null;
        }
        return model;
    }

    private long[] saved;

    /** Volume that has come out of the source or been taken up on the way in this run of the server alone. */
    private double poured() {
        return Math.min(volume, spent + sourceOut());
    }

    private double sourceOut() {
        return model == null ? 0.0 : LaharModel.poured(Math.max(0.0, volume - spent), Math.max(1.0, seconds - spentSeconds), model.time());
    }

    double total() {
        return volume + picked;
    }

    boolean done() {
        return phase == Phase.WET && (drying == null || drying.isEmpty());
    }

    /** Runs a tick of it until the deadline; false when it is over and gone. */
    boolean tick(long deadline, int writes) {
        long from = System.nanoTime();
        ticks++;
        if (!away.isEmpty() && ticks % 100 == 0) {
            for (int i = 0; i < away.size(); i++) queue.enqueue(away.getLong(i));
            away.clear();
        }
        for (int i = 0; i < 8 && !crowns.isEmpty(); i++) {
            long k = crowns.dequeueLong();
            if (Loaded.near(level, kx(k), kz(k), TerrainProbe.LEAF_REACH)) TerrainProbe.dropLooseCrowns(level, kx(k), kz(k));
        }
        switch (phase) {
            case RUN -> run(deadline, writes);
            case SETTLE -> {
                write(deadline, writes);
                if (queue.isEmpty() && (away.isEmpty() || !dammed)) {
                    if (!dammed) dam();
                    else wetFrom(level.getGameTime());
                }
            }
            case WET -> {
                if (level.getGameTime() >= dryAt) dry(deadline, writes);
            }
        }
        long took = System.nanoTime() - from;
        nanos += took;
        worst = Math.max(worst, took);
        return !done();
    }

    private void run(long deadline, int writes) {
        LaharModel model = model();
        // Held while its blocks lag behind it, or while much of it lies on ground that is not loaded any more.
        if (queue.size() < BACKLOG && away.size() < BACKLOG / 2) {
            if (model.stepPart(deadline)) {
                steps++;
                between(model);
            }
        }
        write(deadline, writes);
        if (ticks % HAZARD == 0) hazard(model);
        if (ticks % 30 == 1) sound(model);
        if (model.sourceDry() && dryTick == 0) dryTick = lookedAt = ticks;
        boolean still = false;
        if (dryTick > 0 && ticks - lookedAt >= STILL) {
            still = changed - changedBefore < Math.max(1, columns / FEW) || ticks - dryTick >= CREEPS;
            changedBefore = changed;
            lookedAt = ticks;
        }
        if ((still || dryTick > 0 && model.still() || ticks > LONGEST) && !model.midSubstep()) settle();
    }

    /** What has to wait until no substep is under way: ground read anew, mud taken up, the blocks held against the mud. */
    private void between(LaharModel model) {
        for (int i = 0; i < opened.size(); i++) {
            int ox = kx(opened.getLong(i)), oz = kz(opened.getLong(i));
            if (cols.containsKey(opened.getLong(i))) continue;
            double top = ground(ox, oz);
            if (Double.isNaN(top)) continue;
            model.opened(ox, oz, top);
            model.unblock(ox, oz);
        }
        opened.clear();
        for (var e : taken.long2ObjectEntrySet()) model.add(kx(e.getLongKey()), kz(e.getLongKey()), e.getValue()[0]);
        taken.clear();
        if (!waiting.isEmpty() && steps % 40 == 0) {
            long[] ask = waiting.toLongArray();
            int asked = 0;
            for (long k : ask) {
                if (!PyroclasticFlow.ticking(level, kx(k), kz(k))) continue;
                waiting.remove(k);
                model.unblock(kx(k), kz(k));
                if (++asked >= 512) break;
            }
        }
        if (steps % REFRESH == 0) {
            for (long k : waiting) {
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    int nx = kx(k) + d.getStepX(), nz = kz(k) + d.getStepZ();
                    if (cols.containsKey(key(nx, nz))) lost += model.drain(nx, nz, EDGE);
                }
            }
            model.visit(this::refresh);
        }
    }

    private void refresh(int cx, int cz, double face, double[] tops) {
        for (int i = 0; i < 4; i++) {
            if (Double.isNaN(tops[i])) continue;
            long k = key(cx + (i & 1), cz + (i >> 1));
            Col c = cols.get(k);
            if (c == null || c.held) continue;
            c.peak = Math.max(c.peak, (float) (face - tops[i]));
            int want = Math.min(c.room, MudRule.blocks(c.base / 8.0, face - tops[i], c.shown));
            c.want = (short) want;
            if (want != c.shown && !c.queued) {
                c.queued = true;
                queue.enqueue(k);
            }
        }
    }

    // ------------------------------------------------------------------ blocks

    private void write(long deadline, int most) {
        int start = blocks;
        while (!queue.isEmpty() && blocks - start < most) {
            long k = queue.dequeueLong();
            Col c = cols.get(k);
            if (c == null) continue;
            if (!Loaded.chunk(level, kx(k) >> 4, kz(k) >> 4)) {
                away.add(k);
                continue;
            }
            c.queued = false;
            put(kx(k), kz(k), c);
            if (System.nanoTime() > deadline && blocks > start) break;
        }
    }

    /** Brings a column's mud to what is wanted: from the top down, or from the ground up. */
    private void put(int x, int z, Col c) {
        if (!c.held && c.want != c.shown) lay(x, z, c);
        if (phase == Phase.SETTLE && c.shown == 0 && c.wet == null && c.peak >= MudRule.GONE_UNDER && !c.stained) stain(x, z, c);
    }

    /**
     * Ground the mud ran over and left nothing on: its plants are gone and its turf is torn off, so a lahar's way down a
     * steep slope, where it leaves little, is a bare brown strip and not a scatter of single blocks of mud.
     */
    private void stain(int x, int z, Col c) {
        c.stained = true;
        int y = c.under != null ? c.y0 : c.y0 - 1;
        clearOver(x, y + 1, z);
        BlockState s = level.getBlockState(m.set(x, y, z)), to = null;
        if (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.DIRT)) to = Blocks.COARSE_DIRT.defaultBlockState();
        else if (s.is(ModBlocks.GRASS_SLAB.get()) || s.is(ModBlocks.DIRT_SLAB.get())) {
            to = ModBlocks.COARSE_DIRT_SLAB.get().defaultBlockState().setValue(SlabBlock.TYPE, s.getValue(SlabBlock.TYPE));
        }
        if (to == null || PlayerBuilt.contains(level, m) || !level.getBlockState(m.set(x, y + 1, z)).isAir()) return;
        level.setBlock(m.set(x, y, z), to, QUIET);
        com.jeladastudios.ftsgeology.volcano.preview.ScorchedLand.scorched(level, x, z);
        blocks++;
    }

    private void lay(int x, int z, Col c) {
        int was = c.shown;
        if (c.want < c.shown) {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            // Something newer on it than what it was written under: it is left as high as it is.
            if (c.shown < c.room) {
                BlockState on = level.getBlockState(p.set(x, c.y0 + c.shown, z));
                if (!on.isAir() && !on.getFluidState().is(FluidTags.WATER) && (!loose(on) || PlayerBuilt.contains(level, p))) {
                    c.held = true;
                    return;
                }
            }
            if (c.shown < c.room) clearOver(x, c.y0 + c.shown, z);
            while (c.shown > c.want) {
                int y = c.y0 + c.shown - 1;
                BlockState s = level.getBlockState(p.set(x, y, z));
                if (!s.is(Blocks.MUD) || PlayerBuilt.contains(level, p)) {
                    c.held = true;
                    break;
                }
                BlockState back = c.shown == 1 && c.under != null ? c.under : c.wet != null && c.shown <= c.wet.length ? c.wet[c.shown - 1] : AIR;
                level.setBlock(p, back, QUIET);
                blocks++;
                c.shown--;
            }
        } else {
            while (c.shown < c.want) {
                int y = c.y0 + c.shown;
                if (y >= level.getMaxBuildHeight() - 1) {
                    c.room = c.shown;
                    break;
                }
                m.set(x, y, z);
                BlockState s = level.getBlockState(m);
                boolean step = c.shown == 0 && c.under != null && s == c.under;
                if (!step && !gives(s, m)) {
                    c.room = c.shown;
                    break;
                }
                takeUp(x, z, s);
                if (!s.getFluidState().isEmpty()) level.setBlock(m, AIR, FlowingFluidsRivers.airFlags(s));
                level.setBlock(m, MUD, QUIET);
                blocks++;
                c.shown++;
            }
            // A plant or a drift of snow standing over the topmost block written has lost its ground.
            if (c.shown > was) clearOver(x, c.y0 + c.shown, z);
            if (was == 0 && c.shown > 0) columns++;
            if (c.want > c.room) c.want = c.room;
        }
        if (was != c.shown) {
            changed++;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minZ = Math.min(minZ, z);
            maxZ = Math.max(maxZ, z);
        }
    }

    /** Whether the mud takes a block's place: nothing a player or the world built. */
    private boolean gives(BlockState s, BlockPos p) {
        if (s.isAir()) return true;
        if (s.hasBlockEntity() || PlayerBuilt.contains(level, p)) return false;
        if (s.getFluidState().is(FluidTags.WATER)) return s.getBlock() instanceof LiquidBlock || TerrainProbe.isVegetation(s) || s.canBeReplaced()
                || s.is(BlockTags.UNDERWATER_BONEMEALS) || s.is(Blocks.SEAGRASS) || s.is(Blocks.TALL_SEAGRASS) || s.is(Blocks.KELP) || s.is(Blocks.KELP_PLANT);
        if (!s.getFluidState().isEmpty()) return false;
        if (s.is(Blocks.ICE)) return true;
        if (!loose(s) && !s.canBeReplaced()) return false;
        return !s.is(BlockTags.LOGS) || !inside(builtIn(p.getX() >> 4, p.getZ() >> 4).pieces(), p.getX(), p.getY(), p.getZ());
    }

    /** Ash and snow the mud runs over go into it, up to {@link LaharLaw#BULKED_MOST} times what it set out with. */
    private void takeUp(int x, int z, BlockState s) {
        if (s.isAir()) return;
        plants++;
        double v = s.is(ModBlocks.VOLCANIC_ASH.get()) ? LaharLaw.mudOf(VolcanicAshBlock.fallen(s) / 8.0)
                : s.is(Blocks.SNOW) ? 0.3 * s.getValue(net.minecraft.world.level.block.SnowLayerBlock.LAYERS) / 8.0 : 0.0;
        if (v <= 0.0 || pickedFull || phase != Phase.RUN) return;
        if (picked + v > (LaharLaw.BULKED_MOST - 1.0) * volume) {
            pickedFull = true;
            return;
        }
        picked += v;
        taken.computeIfAbsent(key(x, z), k -> new double[1])[0] += v;
    }

    // ------------------------------------------------------------------ what stands in it

    private void hazard(LaharModel model) {
        carry(model);
        if (GeyserConfig.ERUPTIONS_FELL_TREES.get()) {
            for (int i = 0; i < 24 && !trunks.isEmpty(); i++) {
                trunkAt = (trunkAt + 1) % trunks.size();
                long k = trunks.getLong(trunkAt);
                double[] at = beside(model, kx(k), kz(k));
                if (at == null || at[0] < 0.8 || at[1] < 1.0) continue;
                trunks.set(trunkAt, trunks.getLong(trunks.size() - 1));
                trunks.removeLong(trunks.size() - 1);
                if (level.random.nextFloat() >= FELLED || !Loaded.near(level, kx(k), kz(k), 16)) continue;
                int y = (int) Math.floor(at[2]);
                for (int dy = -1; dy <= 2; dy++) {
                    m.set(kx(k), y + dy, kz(k));
                    if (!FelledTrees.standing(level.getBlockState(m))) continue;
                    if (FelledTrees.fell(level, m.immutable(), kx(k) + 0.5 - at[3], kz(k) + 0.5 - at[4], level.random) > 0) {
                        felled++;
                        opened.add(k);
                        for (int dx = -6; dx <= 6; dx++) for (int dz = -6; dz <= 6; dz++) crowns.enqueue(key(kx(k) + dx, kz(k) + dz));
                    }
                    break;
                }
            }
        }
        if (GeyserConfig.LAHARS_BREAK_BUILDS.get()) {
            for (int i = 0; i < 32 && !walls.isEmpty(); i++) {
                wallAt = (wallAt + 1) % walls.size();
                long k = walls.getLong(wallAt);
                Col on = cols.get(k);
                if (on != null && on.shown > 0) continue;
                double[] at = beside(model, kx(k), kz(k));
                if (at == null || at[0] < 0.5 || !Loaded.near(level, kx(k), kz(k), 2)) continue;
                if (push(kx(k), kz(k), at)) {
                    walls.set(wallAt, walls.getLong(walls.size() - 1));
                    walls.removeLong(walls.size() - 1);
                    cols.remove(k);
                    opened.add(k);
                }
            }
        }
    }

    /**
     * The mud beside a column that is not in it: how deep, how fast, how high its face stands, and which way it goes
     * there ({@code 3, 4}, towards the column); null where there is none.
     */
    private double[] beside(LaharModel model, int x, int z) {
        double[] best = null;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = x + d.getStepX(), nz = z + d.getStepZ();
            Col c = cols.get(key(nx, nz));
            if (c == null) continue;
            double h = model.depth(nx, nz);
            if (h < 0.3 || best != null && best[0] >= h) continue;
            best = new double[] {h, model.speed(nx, nz), c.top() + 0.01, -d.getStepX(), -d.getStepZ(), c.top() + h};
        }
        return best;
    }

    /** Holds the mud's push against a built column; true where its weakest block in the mud gave, and it came down. */
    private boolean push(int x, int z, double[] at) {
        double kPa = LaharLaw.push(at[0], at[1]);
        Built b = builtIn(x >> 4, z >> 4);
        int low = (int) Math.floor(at[2]), high = (int) Math.floor(at[5]);
        for (int y = low; y <= high; y++) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            if (s.isAir() || !s.getFluidState().isEmpty() || !Collapse.built(level, s, m, b.placed(), b.pieces(), false)) continue;
            if (!LaharLaw.breaks(Structural.strength(s), kPa)) continue;
            // It goes, and what stands on it with it; what is left hanging beside it Collapse sweeps once all is down.
            for (int up = y; up < y + 24; up++) {
                BlockPos p = new BlockPos(x, up, z);
                BlockState t = level.getBlockState(p);
                if (t.isAir()) break;
                if (!Collapse.built(level, t, p, b.placed(), b.pieces(), false)) break;
                Collapse.down(level, p, t, at[3], at[4], false);
                broken++;
            }
            return true;
        }
        return false;
    }

    /** Whoever is in the mud is lifted onto it, carried along and hurt by the faster and the deeper mud. */
    private void carry(LaharModel model) {
        if (minY > maxY) return;
        AABB box = new AABB(minX - 1, minY - 2, minZ - 1, maxX + 2, maxY + 24, maxZ + 2);
        DamageSource source = null;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, box, LivingEntity::isAlive)) {
            int ex = e.getBlockX(), ez = e.getBlockZ();
            Col c = cols.get(key(ex, ez));
            if (c == null || c.shown == 0 || e instanceof Player p && (p.isSpectator() || p.isCreative() && p.getAbilities().flying)) continue;
            double face = c.y0 + c.shown - 0.125;
            if (e.getY() > face + 1.2 || e.getY() < c.y0 - 1.5) continue;
            double h = model.depth(ex, ez), v = model.speed(ex, ez);
            if (e.getY() < face - 0.05) {
                if (e instanceof ServerPlayer p) p.connection.teleport(p.getX(), face, p.getZ(), p.getYRot(), p.getXRot());
                else e.setPos(e.getX(), face, e.getZ());
            }
            if (v < 0.5 || h < 0.4) continue;
            double gx = faceAt(model, ex - 2, ez, face) - faceAt(model, ex + 2, ez, face), gz = faceAt(model, ex, ez - 2, face) - faceAt(model, ex, ez + 2, face);
            double g = Math.hypot(gx, gz);
            if (g > 0.05) {
                double push = Math.min(0.5, 0.06 * v);
                e.push(gx / g * push, 0.02, gz / g * push);
                e.hurtMarked = true;
            }
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 20, 1, false, false));
            if (h < 0.8 || v < 1.5) continue;
            if (source == null) {
                source = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DAMAGE));
            }
            if (e.hurt(source, (float) Math.min(3.0, 0.25 * v * Math.min(2.0, h)))) hit++;
        }
    }

    private double faceAt(LaharModel model, int x, int z, double none) {
        Col c = cols.get(key(x, z));
        return c == null ? none : c.top() + model.depth(x, z);
    }

    private void sound(LaharModel model) {
        // A roar like a train at the mud's own place nearest each player, by game sounds alone.
        for (ServerPlayer p : level.players()) {
            int px = p.getBlockX(), pz = p.getBlockZ();
            if (px < minX - 48 || px > maxX + 48 || pz < minZ - 48 || pz > maxZ + 48) continue;
            for (int i = 0; i < 12; i++) {
                int sx = px + level.random.nextInt(65) - 32, sz = pz + level.random.nextInt(65) - 32;
                Col c = cols.get(key(sx, sz));
                if (c == null || c.shown == 0 || model.speed(sx, sz) < 1.0) continue;
                level.playSound(null, sx, c.y0 + 1, sz, SoundEvents.MUD_BREAK, SoundSource.BLOCKS, 2.5f, 0.5f);
                level.playSound(null, sx, c.y0 + 1, sz, SoundEvents.GRAVEL_FALL, SoundSource.BLOCKS, 3.0f, 0.5f);
                break;
            }
        }
    }

    // ------------------------------------------------------------------ setting

    /** The mud has stopped: what is left of it once its water has run out is worked out, and written. */
    void settle() {
        if (phase != Phase.RUN) return;
        LaharModel model = model();
        long[] keys = cols.keySet().toLongArray();
        double[] left = new double[keys.length];
        double total = 0.0;
        boolean dams = GeyserConfig.LAHARS_DAM_RIVERS.get();
        for (int i = 0; i < keys.length; i++) {
            Col c = cols.get(keys[i]);
            double h = model.depth(kx(keys[i]), kz(keys[i]));
            // In water nothing is left, the river carries it off, unless it stands over it and may dam it. A sheet too
            // thin to have been seen leaves nothing.
            if (c.wet != null) {
                double lies = LaharLaw.DEPOSIT_SHARE * h;
                if (dams && lies >= c.wet.length - 0.5) left[i] = -Math.max(c.wet.length + 1, Math.round(lies));
                continue;
            }
            if (h < MudRule.GONE_UNDER) continue;
            left[i] = LaharLaw.DEPOSIT_SHARE * h;
            total += left[i];
            if (left[i] >= MudRule.LEAST) left[i] += c.base / 8.0;
            if (left[i] >= MudRule.LEAST) total += c.base / 8.0;
        }
        double offset = MudRule.offset(left, keys.length, total);
        queue.clear();
        away.clear();
        int lie = 0;
        for (int i = 0; i < keys.length; i++) {
            Col c = cols.get(keys[i]);
            int n = Math.min(c.room, left[i] < 0.0 ? (int) -left[i] : MudRule.left(left[i], offset));
            // Never more than stood there, but for one block where the mud was too thin to be written.
            c.want = (short) Math.min(n, Math.max(1, c.shown));
            // The ground under it dug out since: nothing is left hanging over the hole.
            int cx = kx(keys[i]), cz = kz(keys[i]);
            if (c.want > 0 && Loaded.chunk(level, cx >> 4, cz >> 4) && level.getBlockState(m.set(cx, c.y0 - 1, cz)).isAir()) c.want = 0;
            c.queued = c.want != c.shown || c.wet == null && c.peak >= MudRule.GONE_UNDER;
            if (c.queued) queue.enqueue(keys[i]);
            if (c.want > 0) lie++;
        }
        phase = Phase.SETTLE;
        Diagnostics.info("lahar {} from {} {} stopped after {} s: {} m3 and {} taken up on the way, {} run on out of the loaded ground, {} columns under mud, {} keep some, {} blocks written, {} trees down, {} built blocks down, {} hits; {} ms a tick, {} at worst",
                id, x, z, ticks / 20, Math.round(volume), Math.round(picked), Math.round(lost), columns, lie, blocks, felled, broken, hit,
                String.format(java.util.Locale.ROOT, "%.2f", nanos / 1e6 / Math.max(1, ticks)), String.format(java.util.Locale.ROOT, "%.1f", worst / 1e6));
        this.model = null;
        trunks.clear();
        walls.clear();
        waiting.clear();
        built.clear();
        taken.clear();
    }

    /**
     * What lies across a river is held against it once it is written: where it cuts the river in two it stays, as a dam
     * the river fills behind ({@link com.jeladastudios.ftsgeology.hydrology.Reservoirs#natural}); all other mud in water
     * is carried off.
     */
    private void dam() {
        dammed = true;
        Long2IntOpenHashMap tops = new Long2IntOpenHashMap(), beds = new Long2IntOpenHashMap(), waters = new Long2IntOpenHashMap();
        LongArrayList inWater = new LongArrayList();
        for (var e : cols.long2ObjectEntrySet()) {
            Col c = e.getValue();
            if (c.shown == 0) continue;
            tops.put(e.getLongKey(), c.y0 + c.shown - 1);
            beds.put(e.getLongKey(), c.y0);
            if (c.wet == null) continue;
            inWater.add(e.getLongKey());
            waters.put(e.getLongKey(), c.y0 + c.wet.length - 1);
        }
        if (inWater.isEmpty()) return;
        LongSet stays = com.jeladastudios.ftsgeology.hydrology.Reservoirs.natural(level, tops, beds, waters);
        int stood = 0;
        for (int i = 0; i < inWater.size(); i++) {
            long k = inWater.getLong(i);
            if (stays.contains(k)) {
                stood++;
                continue;
            }
            Col c = cols.get(k);
            c.want = 0;
            if (!c.queued) queue.enqueue(k);
            c.queued = true;
        }
        Diagnostics.info("lahar {}: {} columns in water, {} of them stand as a dam", id, inWater.size(), stood);
    }

    private void wetFrom(long now) {
        phase = Phase.WET;
        cols.long2ObjectEntrySet().removeIf(e -> e.getValue().shown == 0);
        cols.trim();
        drying = new LongArrayList(cols.keySet());
        dryAt = now + Math.round(GeyserConfig.LAHAR_DRY_DAYS.get() * 24_000.0);
    }

    /** The mud dries into a coarse deposit, a few columns a tick, those not loaded when they are. */
    private void dry(long deadline, int most) {
        int start = blocks;
        for (int looked = 0; looked < 512 && !drying.isEmpty() && blocks - start < most; looked++) {
            if (dryIndex >= drying.size()) dryIndex = 0;
            long k = drying.getLong(dryIndex);
            int x = kx(k), z = kz(k);
            if (!Loaded.chunk(level, x >> 4, z >> 4)) {
                dryIndex++;
                continue;
            }
            Col c = cols.remove(k);
            drying.set(dryIndex, drying.getLong(drying.size() - 1));
            drying.removeLong(drying.size() - 1);
            if (c != null) {
                for (int i = 0; i < c.shown; i++) {
                    m.set(x, c.y0 + i, z);
                    if (!level.getBlockState(m).is(Blocks.MUD) || PlayerBuilt.contains(level, m)) continue;
                    level.setBlock(m, deposit(x, c.y0 + i, z, i == c.shown - 1), QUIET);
                    blocks++;
                }
            }
            if (System.nanoTime() > deadline) break;
        }
    }

    /**
     * What a dried deposit is made of: coarse dirt and gravel in patches a few blocks wide, some plain dirt on top the
     * grass can come back over, and here and there a boulder.
     */
    private BlockState deposit(int x, int y, int z, boolean top) {
        double patch = 0.55 * roll(x >> 2, y >> 1, z >> 2, 1) + 0.45 * roll(x, y, z, 2);
        if (roll(x, y, z, 3) < 0.006) return Blocks.ANDESITE.defaultBlockState();
        if (patch < 0.36) return Blocks.GRAVEL.defaultBlockState();
        return top && patch > 0.66 ? Blocks.DIRT.defaultBlockState() : Blocks.COARSE_DIRT.defaultBlockState();
    }

    private double roll(int x, int y, int z, int salt) {
        long h = seed + salt * 0x9E3779B97F4A7C15L ^ x * 0xBF58476D1CE4E5B9L ^ z * 0x94D049BB133111EBL ^ y * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 30;
        h *= 0xBF58476D1CE4E5B9L;
        h ^= h >>> 27;
        h *= 0x94D049BB133111EBL;
        h ^= h >>> 31;
        return (h >>> 11) / (double) (1L << 53);
    }

    // ------------------------------------------------------------------ what it says of itself

    int moving() {
        return model == null ? 0 : model.awake();
    }

    int queued() {
        return queue.size() + away.size();
    }

    int reach() {
        return (int) Math.max(Math.max(maxX - x, x - minX), Math.max(maxZ - z, z - minZ));
    }

    double meanMs() {
        return nanos / 1e6 / Math.max(1, ticks);
    }

    double worstMs() {
        return worst / 1e6;
    }

    int age() {
        return ticks;
    }

    // ------------------------------------------------------------------ saving

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("Id", id);
        t.putInt("X", x);
        t.putInt("Z", z);
        t.putDouble("Volume", volume);
        t.putString("Phase", phase.name());
        t.putLong("Started", startedAt);
        t.putLong("DryAt", dryAt);
        t.putInt("Ticks", ticks);
        t.putDouble("Spent", poured());
        t.putDouble("SpentSeconds", Math.min(seconds, spentSeconds + (model == null ? 0.0 : model.time())));
        t.putDouble("Picked", picked);
        t.putBoolean("Dammed", dammed);
        t.putInt("Columns", columns);
        t.putIntArray("Box", new int[] {minX, maxX, minY, maxY, minZ, maxZ});
        int n = cols.size();
        long[] keys = new long[n];
        int[] ys = new int[n], peaks = new int[n];
        byte[] base = new byte[n], shown = new byte[n], want = new byte[n], flags = new byte[n];
        it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap<BlockState> palette = new it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap<>();
        palette.defaultReturnValue(-1);
        it.unimi.dsi.fastutil.ints.IntArrayList states = new it.unimi.dsi.fastutil.ints.IntArrayList();
        LongArrayList mud = new LongArrayList();
        int i = 0;
        for (var e : cols.long2ObjectEntrySet()) {
            Col c = e.getValue();
            keys[i] = e.getLongKey();
            ys[i] = c.y0;
            base[i] = c.base;
            shown[i] = (byte) Math.min(127, c.shown);
            want[i] = (byte) Math.min(127, c.want);
            int count = c.wet != null ? c.wet.length : c.under != null ? 1 : 0;
            flags[i] = (byte) ((c.held ? 1 : 0) | (c.wet != null ? 2 : 0) | count << 2);
            if (c.wet != null) for (BlockState s : c.wet) states.add(index(palette, s));
            else if (c.under != null) states.add(index(palette, c.under));
            peaks[i] = Math.round(c.peak * 100.0f);
            if (phase == Phase.RUN && model != null && (kx(keys[i]) & 1) == 0 && (kz(keys[i]) & 1) == 0) mudOf(mud, kx(keys[i]), kz(keys[i]));
            i++;
        }
        // A cell whose lowest corner is a wall is found by its other columns.
        if (phase == Phase.RUN && model != null) {
            for (long k : keys) {
                int cx = kx(k) & ~1, cz = kz(k) & ~1;
                if (cols.containsKey(key(cx, cz)) || k != firstOf(cx, cz)) continue;
                mudOf(mud, cx, cz);
            }
        } else if (saved != null) {
            mud = new LongArrayList(saved);
        }
        t.putLongArray("Cols", keys);
        t.putIntArray("Y", ys);
        t.putIntArray("Peak", peaks);
        t.putByteArray("Base", base);
        t.putByteArray("Shown", shown);
        t.putByteArray("Want", want);
        t.putByteArray("Flags", flags);
        t.putIntArray("States", states.toIntArray());
        t.putLongArray("Mud", mud.toLongArray());
        ListTag names = new ListTag();
        for (BlockState s : palette.keySet()) names.add(NbtUtils.writeBlockState(s));
        t.put("Palette", names);
        return t;
    }

    private static int index(it.unimi.dsi.fastutil.objects.Object2IntLinkedOpenHashMap<BlockState> palette, BlockState s) {
        int i = palette.getInt(s);
        if (i < 0) palette.put(s, i = palette.size());
        return i;
    }

    private long firstOf(int cx, int cz) {
        for (int i = 1; i < 4; i++) {
            long k = key(cx + (i & 1), cz + (i >> 1));
            if (cols.containsKey(k)) return k;
        }
        return Long.MIN_VALUE;
    }

    private void mudOf(LongArrayList into, int x, int z) {
        double h = model.cellDepth(x, z);
        if (h <= 0.0) return;
        into.add(key(x, z));
        into.add(Double.doubleToLongBits(h));
    }

    static Lahar load(ServerLevel level, CompoundTag t) {
        Lahar f = new Lahar(level, t.getInt("Id"), t.getInt("X"), t.getInt("Z"), t.getDouble("Volume"));
        try {
            f.phase = Phase.valueOf(t.getString("Phase"));
        } catch (IllegalArgumentException e) {
            f.phase = Phase.WET;
        }
        f.startedAt = t.getLong("Started");
        f.dryAt = t.getLong("DryAt");
        f.ticks = t.getInt("Ticks");
        f.columns = t.getInt("Columns");
        f.spent = t.getDouble("Spent");
        f.spentSeconds = t.getDouble("SpentSeconds");
        f.picked = t.getDouble("Picked");
        f.dammed = t.getBoolean("Dammed");
        int[] box = t.getIntArray("Box");
        if (box.length == 6) {
            f.minX = box[0];
            f.maxX = box[1];
            f.minY = box[2];
            f.maxY = box[3];
            f.minZ = box[4];
            f.maxZ = box[5];
        }
        HolderLookup<Block> blocks = level.holderLookup(Registries.BLOCK);
        ListTag names = t.getList("Palette", 10);
        BlockState[] palette = new BlockState[names.size()];
        for (int i = 0; i < palette.length; i++) palette[i] = NbtUtils.readBlockState(blocks, names.getCompound(i));
        long[] keys = t.getLongArray("Cols");
        int[] ys = t.getIntArray("Y"), peaks = t.getIntArray("Peak"), states = t.getIntArray("States");
        byte[] base = t.getByteArray("Base"), shown = t.getByteArray("Shown"), want = t.getByteArray("Want"), flags = t.getByteArray("Flags");
        int s = 0;
        for (int i = 0; i < keys.length && i < ys.length && i < flags.length; i++) {
            int count = flags[i] >> 2 & 7;
            BlockState[] held = new BlockState[count];
            for (int j = 0; j < count; j++) held[j] = s < states.length && states[s] < palette.length ? palette[states[s++]] : AIR;
            Col c = col(ys[i], base[i], (flags[i] & 2) == 0 && count == 1 ? held[0] : null);
            if ((flags[i] & 2) != 0) c.wet = held;
            c.shown = shown[i];
            if (i < peaks.length) c.peak = peaks[i] / 100.0f;
            c.want = want[i];
            c.held = (flags[i] & 1) != 0;
            f.cols.put(keys[i], c);
            if (c.want != c.shown && !c.held && f.phase != Phase.WET) {
                c.queued = true;
                f.queue.enqueue(keys[i]);
            }
        }
        f.saved = t.getLongArray("Mud");
        if (f.phase == Phase.WET) f.drying = new LongArrayList(f.cols.keySet());
        return f;
    }
}
