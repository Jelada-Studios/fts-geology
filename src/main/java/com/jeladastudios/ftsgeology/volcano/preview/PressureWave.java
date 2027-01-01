// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.VolcanicAshBlock;
import com.jeladastudios.ftsgeology.compat.DynamicTreesFelling;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.quake.ShakingDamage;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.volcano.AshCasts;
import com.jeladastudios.ftsgeology.volcano.FelledTrees;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.TorchBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraftforge.common.Tags;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * An eruption's pressure wave going over the land: what stands on it thrown down and stripped by the overpressure the
 * front has there ({@link BlastDamage}), and whoever it passes thrown outwards.
 *
 * <p>The front runs from the main blast on (CalderaTimeline.waveFront). Each chunk in a player's view it has run past
 * is gone over once, a stage at a time: its trunks are found, those that give way laid down away from the vent, the
 * leaves, plants, snow and turf taken a column at a time from the top, and what then hangs in the air of a felled
 * tree's crown let go. The work stops wherever it is when the tick's time is up ({@link #BUDGET}) and goes on from
 * there in the next, so one chunk of thick forest costs no more in a tick than a bare one. Land not loaded as the front
 * goes by is given the same later, by the aftermath ({@link #sweep}).</p>
 *
 * <p>What is taken where is a place's own lot (BlastDamage.lot), not a roll: the same chunk comes out the same whether
 * it is gone over live, later, or a second time after a stop half way.</p>
 *
 * <p>It works from the sky down and stops at the first thing it does not know for a plant or a tree: the ground, a roof,
 * water. So nothing under the ground, under water or indoors is touched, and nothing a player placed. A volcano's
 * blast has no fireball's flash, and nothing is set alight.</p>
 */
public final class PressureWave {

    /** The time a tick may take over the land, nanoseconds: with the last tree or column begun, under 2 ms. */
    private static final long BUDGET = 1_600_000L;
    /** The players' views are looked through for chunks the front has reached every so many ticks. */
    private static final int LOOK_EVERY = 10;
    /** Chunks put back in a tick for want of their neighbours, at most: the rest of the queue waits for the next tick. */
    private static final int PUT_BACK_MOST = 16;
    /** How far down from the top a column is followed, blocks: a tall tree on a slope. */
    private static final int DEPTH = 72;
    /** Blocks are changed without waking those beside them, which would load the next chunk at an edge. */
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    /** Each kind of thing has lots of its own (BlastDamage.lot). */
    private static final int LOT_TREE = 11, LOT_LEAF = 23, LOT_PLANT = 37, LOT_TURF = 41, LOT_FITTING = 53, LOT_ASH = 67;
    /** Ash no deeper than this many layers is swept away. */
    private static final int LOOSE_ASH = 4;

    private static final Map<CalderaPreviewPacket, State> STATES = new HashMap<>();

    /** A running scene's wave: the chunks waiting, those taken in, and the one being worked. */
    private static final class State {
        final LongArrayFIFOQueue waiting = new LongArrayFIFOQueue();
        final LongOpenHashSet taken = new LongOpenHashSet();
        Chunk at;
        /** Chunks done, and the time the wave took in all and in its dearest tick, for the log. */
        int done, ticks;
        long spent, dearest;
    }

    private PressureWave() {}

    static void forget(CalderaPreviewPacket scene) {
        State s = STATES.remove(scene);
        if (s != null && s.done > 0) {
            GeysersMod.LOGGER.info("Pressure wave from {}: {} chunks gone over, {} ms a tick in {} ticks, {} ms at the most",
                    scene.origin().toShortString(), s.done, String.format(java.util.Locale.ROOT, "%.2f", s.spent / 1e6 / s.ticks),
                    s.ticks, String.format(java.util.Locale.ROOT, "%.2f", s.dearest / 1e6));
        }
    }

    static void forgetAll() {
        STATES.clear();
    }

    private static BlastDamage damage(EruptionProfile p) {
        return new BlastDamage(p.shockFell(), p.shockStrip(), p.shockReach());
    }

    /** A tick of a running eruption's wave. */
    static void tick(ServerLevel level, CalderaPreviewPacket scene) {
        EruptionProfile profile = scene.profile();
        long since = level.getGameTime() - scene.startTick() - profile.ignition();
        if (since < 0 || profile.shockReach() <= 0) return;
        double ox = scene.origin().getX() + 0.5, oz = scene.origin().getZ() + 0.5;
        BlastDamage damage = damage(profile);
        long began = System.nanoTime();
        double front = CalderaTimeline.waveFront(since / 20.0), before = CalderaTimeline.waveFront((since - 1) / 20.0);
        if (before < damage.reach()) pass(level, damage, ox, oz, before, front, profile.shockHurt());
        State state = STATES.computeIfAbsent(scene, s -> new State());
        if (since % LOOK_EVERY == 0) look(level, scene, state, damage, ox, oz, front);
        boolean busy = state.at != null || !state.waiting.isEmpty();
        work(level, scene, state, damage, ox, oz);
        if (busy) {
            long took = System.nanoTime() - began;
            state.ticks++;
            state.spent += took;
            state.dearest = Math.max(state.dearest, took);
        }
    }

    /** Takes in the chunks of the players' views that the front has run past and that have not had it. */
    private static void look(ServerLevel level, CalderaPreviewPacket scene, State state, BlastDamage damage, double ox,
                             double oz, double front) {
        int view = level.getServer().getPlayerList().getViewDistance();
        for (ServerPlayer player : level.players()) {
            ChunkPos at = player.chunkPosition();
            if (nearest(at.x, at.z, ox, oz) > damage.reach() + view * 23) continue;
            for (int cx = at.x - view; cx <= at.x + view; cx++) {
                for (int cz = at.z - view; cz <= at.z + view; cz++) {
                    if (Math.hypot(cx * 16 + 8 - ox, cz * 16 + 8 - oz) > front || nearest(cx, cz, ox, oz) > damage.reach()) continue;
                    long key = ChunkPos.asLong(cx, cz);
                    if (state.taken.contains(key) || !level.hasChunk(cx, cz)) continue;
                    state.taken.add(key);
                    if (!CalderaAftermath.has(level, scene, cx, cz, CalderaAftermath.SHOCK)) state.waiting.enqueue(key);
                }
            }
        }
    }

    /** The distance from the vent to the nearest point of a chunk. */
    private static double nearest(int cx, int cz, double ox, double oz) {
        double x = Math.max(cx * 16, Math.min(cx * 16 + 16, ox)), z = Math.max(cz * 16, Math.min(cz * 16 + 16, oz));
        return Math.hypot(x - ox, z - oz);
    }

    /** Goes on with the land until the tick's time is up. */
    private static void work(ServerLevel level, CalderaPreviewPacket scene, State state, BlastDamage damage, double ox,
                             double oz) {
        long until = System.nanoTime() + BUDGET;
        int putBack = 0;
        while (System.nanoTime() < until) {
            if (state.at == null) {
                if (state.waiting.isEmpty()) return;
                long key = state.waiting.dequeueLong();
                int cx = ChunkPos.getX(key), cz = ChunkPos.getZ(key);
                if (!level.hasChunk(cx, cz)) {
                    // Gone before its turn: taken in again when it is back in view, or left to the aftermath.
                    state.taken.remove(key);
                    continue;
                }
                if (!CalderaAftermath.ringLoaded(level, cx, cz)) {
                    state.waiting.enqueue(key);
                    if (++putBack >= Math.min(PUT_BACK_MOST, state.waiting.size())) return;
                    continue;
                }
                state.at = new Chunk(level, damage, cx, cz, ox, oz);
            }
            Chunk chunk = state.at;
            if (!CalderaAftermath.ringLoaded(level, chunk.cx, chunk.cz)) {
                // Let go half way. Begun again later, it comes out as it would have.
                state.taken.remove(ChunkPos.asLong(chunk.cx, chunk.cz));
                state.at = null;
                continue;
            }
            if (!chunk.goOn(until)) return;
            CalderaAftermath.mark(level, scene, chunk.cx, chunk.cz, CalderaAftermath.SHOCK);
            state.done++;
            state.at = null;
        }
    }

    /** One chunk as the wave leaves it, all at once: for land loaded after the front had gone by (CalderaAftermath). */
    static void sweep(ServerLevel level, int cx, int cz, double ox, double oz, EruptionProfile profile) {
        new Chunk(level, damage(profile), cx, cz, ox, oz).goOn(Long.MAX_VALUE);
    }

    /** Which way from the vent a place lies, as the one of the four sides nearest to it. */
    private static Direction outward(double dx, double dz) {
        return Direction.getNearest(dx, 0, dz);
    }

    /** One chunk being gone over, and how far that has come. */
    private static final class Chunk {
        private final ServerLevel level;
        private final BlastDamage damage;
        final int cx, cz;
        private final double ox, oz;
        private final LongSet built;
        private final boolean felling = GeyserConfig.ERUPTIONS_FELL_TREES.get();
        private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        /** The feet of the trunks that go down. */
        private final List<BlockPos> falling = new ArrayList<>();
        private int stage, next, felled;

        Chunk(ServerLevel level, BlastDamage damage, int cx, int cz, double ox, double oz) {
            this.level = level;
            this.damage = damage;
            this.cx = cx;
            this.cz = cz;
            this.ox = ox;
            this.oz = oz;
            this.built = PlayerBuilt.inChunk(level, cx, cz);
        }

        private double psi(int x, int z) {
            return damage.psi(Math.hypot(x + 0.5 - ox, z + 0.5 - oz));
        }

        /** Goes on until {@code until} (System.nanoTime); whether it is done. */
        boolean goOn(long until) {
            while (stage < 5) {
                int count = switch (stage) {
                    case 0 -> 1;
                    case 2 -> falling.size();
                    case 4 -> felled > 0 ? 256 : 0;
                    default -> 256;
                };
                while (next < count) {
                    int x = cx * 16 + (next & 15), z = cz * 16 + (next >> 4);
                    switch (stage) {
                        case 0 -> fittings();
                        case 1 -> trunk(x, z);
                        case 2 -> fell(falling.get(next));
                        case 3 -> strip(x, z);
                        default -> TerrainProbe.dropLooseCrowns(level, x, z);
                    }
                    next++;
                    if (until != Long.MAX_VALUE && System.nanoTime() >= until) return false;
                }
                stage++;
                next = 0;
            }
            return true;
        }

        /** Notes the tree standing on a column, if it is one that goes down. */
        private void trunk(int x, int z) {
            if (!felling) return;
            double down = BlastDamage.treesDown(psi(x, z));
            if (down < 0.002) return;
            int ground = TerrainProbe.groundY(level, x, z);
            if (ground == Integer.MIN_VALUE || !log(x, ground + 1, z)) return;
            // A trunk two logs thick stands or falls as one: its lot is its north-western log's.
            int rx = x, rz = z;
            if (log(rx - 1, ground + 1, rz)) rx--;
            if (log(rx, ground + 1, rz - 1)) rz--;
            if (BlastDamage.lot(rx, 0, rz, LOT_TREE) < down) falling.add(new BlockPos(x, ground + 1, z));
        }

        /** Whether a block is the foot of a tree: an upright log with its bark on, or a branch of Dynamic Trees. */
        private boolean log(int x, int y, int z) {
            BlockState s = level.getBlockState(m.set(x, y, z));
            return FelledTrees.standing(s) && !ShakingDamage.stripped(s) || DynamicTreesFelling.isBranch(s);
        }

        private void fell(BlockPos foot) {
            double dx = foot.getX() + 0.5 - ox, dz = foot.getZ() + 0.5 - oz;
            if (DynamicTreesFelling.isBranch(level.getBlockState(foot))) {
                if (!built.contains(foot.asLong()) && DynamicTreesFelling.fell(level, foot, outward(dx, dz).getOpposite())) felled++;
            } else if (FelledTrees.fell(level, foot, ox, oz, level.getRandom()) > 0) {
                felled++;
            }
        }

        /** Takes a column's leaves, plants, snow and turf, from the sky down to its ground, a roof or water. */
        private void strip(int x, int z) {
            double psi = psi(x, z);
            if (psi <= BlastDamage.FAINT) return;
            double leaves = BlastDamage.leavesOff(psi);
            boolean plants = BlastDamage.lot(x, 0, z, LOT_PLANT) < BlastDamage.plantsOff(psi);
            int top = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            // The light thing left lying last, which goes too if the leaf under it does; and whether a bough went.
            int lying = Integer.MIN_VALUE;
            boolean open = true, bough = false;
            for (int y = top; y > top - DEPTH && y > level.getMinBuildHeight(); y--) {
                BlockState s = level.getBlockState(m.set(x, y, z));
                if (s.isAir()) continue;
                if (built.contains(m.asLong())) return;
                if (s.is(BlockTags.LEAVES)) {
                    if (s.getFluidState().isEmpty() && BlastDamage.patchy(x, y, z, 3, LOT_LEAF) < leaves) {
                        clear(x, y, z);
                        if (lying == y + 1) clear(x, y + 1, z);
                        bough = true;
                    } else {
                        open = false;
                    }
                    continue;
                }
                if (!s.getFluidState().isEmpty()) return;
                if (TerrainProbe.isVegetation(s)) {
                    // A vine goes with the bough it hung from.
                    if (plants || bough && s.getBlock() instanceof VineBlock) clear(x, y, z);
                    else lying = y;
                    continue;
                }
                if (TerrainProbe.isTreePart(s) || FelledTrees.lain(s)) {
                    open = false;
                    continue;
                }
                if (s.is(ModBlocks.VOLCANIC_ASH.get()) && VolcanicAshBlock.fallen(s) <= LOOSE_ASH
                        && BlastDamage.patchy(x, y, z, 9, LOT_ASH) < 1.6 * leaves) {
                    // A thin ash of an earlier eruption goes before the leaves do, and what stays lies in patches, not in
                    // single blocks; a deep one stays, and shields the turf. A half step under it is there again.
                    BlockState left = VolcanicAshBlock.less(s, 8, level.getBlockState(m.set(x, y - 1, z)));
                    level.setBlock(m.set(x, y, z), left, QUIET);
                    continue;
                }
                turf(x, y, z, s, psi, open, lying == y + 1);
                return;
            }
        }

        /** The ground itself: open grass torn down to its soil, and no longer white where its snow is gone. */
        private void turf(int x, int y, int z, BlockState s, double psi, boolean open, boolean covered) {
            if (covered) return;
            // A slope's grass half step is torn as the grass beside it is; left out, the steps stood green in lines along
            // the slope's contours.
            BlockState slab = s.is(Blocks.GRASS_BLOCK) ? null : com.jeladastudios.ftsgeology.volcano.LavaDress.scorchedSlab(s);
            if (slab != null) {
                if (open && BlastDamage.patchy(x, 0, z, 3, LOT_TURF) < BlastDamage.turfTorn(psi)) level.setBlock(m.set(x, y, z), slab, QUIET);
                return;
            }
            if (!s.is(Blocks.GRASS_BLOCK)) return;
            if (open && BlastDamage.patchy(x, 0, z, 3, LOT_TURF) < BlastDamage.turfTorn(psi)) {
                level.setBlock(m.set(x, y, z), Blocks.COARSE_DIRT.defaultBlockState(), QUIET);
            } else if (s.getValue(SnowyDirtBlock.SNOWY)) {
                level.setBlock(m.set(x, y, z), s.setValue(SnowyDirtBlock.SNOWY, false), QUIET);
            }
        }

        private void clear(int x, int y, int z) {
            level.setBlock(m.set(x, y, z), Blocks.AIR.defaultBlockState(), QUIET);
        }

        /**
         * What breaks of buildings, only with calderaShockBreaksBuilds on: the glass, doors, fences and lights of what
         * players built, and of the villages and the like the world did.
         */
        private void fittings() {
            if (!GeyserConfig.CALDERA_SHOCK_BREAKS_BUILDS.get() || nearest(cx, cz, ox, oz) > damage.strip()) return;
            for (long at : built) fitting(m.set(at));
            for (BoundingBox b : ShakingDamage.structureBoxes(level, level.getChunk(cx, cz), level.getSeaLevel() - 8)) {
                for (int x = Math.max(b.minX(), cx * 16); x <= Math.min(b.maxX(), cx * 16 + 15); x++) {
                    for (int z = Math.max(b.minZ(), cz * 16); z <= Math.min(b.maxZ(), cz * 16 + 15); z++) {
                        for (int y = b.minY(); y <= b.maxY(); y++) fitting(m.set(x, y, z));
                    }
                }
            }
        }

        private void fitting(BlockPos.MutableBlockPos at) {
            BlockState s = level.getBlockState(at);
            if (s.isAir() || !(s.is(Tags.Blocks.GLASS) || s.is(Tags.Blocks.GLASS_PANES) || s.is(BlockTags.DOORS)
                    || s.is(BlockTags.FENCES) || s.is(BlockTags.FENCE_GATES) || s.is(BlockTags.WOOL_CARPETS)
                    || s.getBlock() instanceof TorchBlock || s.getBlock() instanceof LanternBlock)) return;
            if (BlastDamage.lot(at.getX(), at.getY(), at.getZ(), LOT_FITTING)
                    >= BlastDamage.fittingsBroken(psi(at.getX(), at.getZ()))) return;
            BlockPos gone = at.immutable();
            level.destroyBlock(gone, false);
            PlayerBuilt.unmark(level, gone);
        }
    }

    /** Throws and hurts whoever the front went by between {@code from} and {@code to} blocks out, this tick. */
    private static void pass(ServerLevel level, BlastDamage damage, double ox, double oz, double from, double to, double hurt) {
        List<LivingEntity> met = new ArrayList<>();
        for (Entity e : level.getAllEntities()) {
            if (!(e instanceof LivingEntity body) || !body.isAlive() || body.isSpectator()) continue;
            double r = Math.hypot(body.getX() - ox, body.getZ() - oz);
            if (r < from || r >= to || damage.psi(r) <= BlastDamage.FAINT) continue;
            if (body instanceof ArmorStand && !GeyserConfig.CALDERA_SHOCK_BREAKS_BUILDS.get()) continue;
            met.add(body);
        }
        for (LivingEntity body : met) {
            // Down a mine the wave goes by overhead.
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, body.getBlockX(), body.getBlockZ());
            if (body.getY() < top - 4 && AshCasts.underGround(level, body, top)) continue;
            double dx = body.getX() - ox, dz = body.getZ() - oz, r = Math.max(0.5, Math.hypot(dx, dz));
            double psi = damage.psi(r), shove = BlastDamage.shove(psi) * Math.min(1, Math.sqrt(hurt));
            if (!(body instanceof ServerPlayer player && player.getAbilities().flying)) {
                body.push(dx / r * shove, 0.1 + 0.25 * shove, dz / r * shove);
                body.hurtMarked = true;
            }
            float blow = (float) (BlastDamage.blow(psi) * hurt);
            if (blow < 0.5f) continue;
            AshCasts.caught(body);
            body.hurt(level.damageSources().explosion(null, null), blow);
        }
    }
}
