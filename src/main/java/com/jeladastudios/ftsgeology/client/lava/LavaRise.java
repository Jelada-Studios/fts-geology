// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client.lava;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.config.ClientConfig;
import com.jeladastudios.ftsgeology.fluid.MoltenLavaFluid;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The open lava of a flow rising on the client between the server's writes (round 399, the owner's finding L7: the flow
 * seemed to appear frame by frame rather than run). The game draws open lava as a fluid, at the height of the block's
 * eighths; each block the server writes higher (or a block of new lava) is drawn instead as a rise from the height it
 * showed before to its new one, over about the time the server takes between two writes of it ({@link RiseCurve}).
 *
 * <p>How. A changed block is heard of as the game hears of it ({@code LevelRenderer.blockChanged}, a mixin), on the
 * main thread: a molten fluid block whose height moved starts a rise. The fluid renderer, vanilla's and Embeddium's,
 * asks its height through a mixin ({@link #height}), on the threads that build the meshes too; it is read from a
 * concurrent map, and only for this mod's molten lava. While a rise runs, the sections it lies in (and the one beside
 * it, where it lies on a section's edge, for the corners shared with it) are built again each tick its drawn height has
 * moved {@link #BUILD_STEP} since they were last built for it, and once more at its end; at most {@link #SECTIONS_A_TICK} sections a tick, the rest the next. Only blocks within {@link #RANGE} of
 * the camera rise; further off a change is drawn at once, as before. A block whose fluid is gone, or no longer at the
 * rise's end, is drawn as it is.</p>
 *
 * <p><b>Crusts (round 400).</b> Most of a flow's front, and the skin thickening over its lava, are crusts: blocks drawn
 * by their model, not as a fluid, which still came in whole eighths. A crust now rises as open lava does: its model is
 * drawn squeezed upward from its foot to the rise's height ({@link #crustScale}, mixins on vanilla's and Embeddium's
 * block renderers), and while it stands under its own height a face beside it that its shape would hide is drawn all
 * the same ({@link #crustLow}).</p>
 *
 * <p>The drawn rise is the picture only: the block, its shape and what stands in it are the server's at once.</p>
 *
 * <p>With {@code lavaRiseLog} on, a line a second goes to the log (LAVA_RISE): the blocks of new lava that second (open
 * or crusted) and the most in one tick, the open blocks come and changed,
 * the largest step of the drawn height from one tick to the next (the most a frame shows it move, blocks), the rises
 * running, the sections built again for them and the frame rate.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class LavaRise {

    private LavaRise() {}

    /** Blocks off the camera within which a change rises; past it, it is drawn at once. */
    static final double RANGE = 128.0;
    /** Sections built again for rises in a tick, at most. */
    static final int SECTIONS_A_TICK = 24;
    /**
     * The least the drawn height must have moved since its section was last built for it to be built again, blocks; a
     * rise's end is always built. A slow rise is so built every few ticks, not every tick.
     */
    static final float BUILD_STEP = 1.0F / 32.0F;
    /** Ticks a finished rise is kept, for the time since its block last changed. */
    static final int KEEP_TICKS = 3 * RiseCurve.MAX_TICKS;

    /** One block's rise. Its numbers are final: the mesh threads read them. */
    static final class Rise {
        final float from, to;
        final double start;
        final int ticks;
        final boolean fresh;
        /** A crust's rise (round 400): its model drawn squeezed to the height, not its fluid. */
        final boolean crust;
        /** Main thread only: the height last built, and whether the build after its end has been asked for. */
        float built;
        boolean ended;

        Rise(float from, float to, double start, int ticks, boolean fresh, boolean crust) {
            this.crust = crust;
            this.from = from;
            this.to = to;
            this.start = start;
            this.ticks = ticks;
            this.fresh = fresh;
            this.built = from;
        }

        float at(double now) {
            return RiseCurve.at(from, to, now - start, ticks, fresh);
        }
    }

    private static final Map<Long, Rise> RISES = new ConcurrentHashMap<>();
    /** The client's own tick count: the rises' clock. Read by the mesh threads. */
    private static volatile double clock;
    private static long ticks;
    private static ClientLevel heardIn;
    private static final LongOpenHashSet DIRTY = new LongOpenHashSet();
    private static final LongOpenHashSet LEFT = new LongOpenHashSet();

    // What the log line tells, for the second gone.
    private static int came, changed, rebuilt, far, blocksCame, tickCame, burst;
    private static float stepMost;
    private static double stepSum;
    private static int stepN;
    // The same for the crusts (round 400): crust blocks come and changed, their largest step.
    private static int crustCame, crustChanged;
    private static float crustStepMost;

    private static boolean on() {
        return ClientConfig.LAVA_SMOOTH_RISE.get();
    }

    /**
     * The height the fluid renderer draws a molten lava block at, for its own height {@code own}: the rise's, while one
     * runs that ends at {@code own}.
     */
    public static float height(BlockPos pos, float own) {
        if (RISES.isEmpty()) return own;
        Rise r = RISES.get(pos.asLong());
        if (r == null || Math.abs(r.to - own) > 1.0E-4F) return own;
        return r.at(clock);
    }

    /** Whether no block rises now: the mixins' first look, so that they cost nothing then. */
    public static boolean idle() {
        return RISES.isEmpty();
    }

    /**
     * The share of its own height a crust of molten lava is drawn at (round 400): while it rises to the layers it has
     * now, the drawn height over them; 1 otherwise. The block's model is squeezed upward from its foot by this much.
     */
    public static float crustScale(BlockPos pos, BlockState state) {
        if (RISES.isEmpty() || !(state.getBlock() instanceof MoltenLavaBlock)) return 1.0F;
        if (state.getValue(MoltenLavaBlock.STAGE) == MoltenLavaBlock.OPEN) return 1.0F;
        Rise r = RISES.get(pos.asLong());
        float own = shapeHeight(state);
        if (r == null || !r.crust || Math.abs(r.to - own) > 1.0E-4F) return 1.0F;
        float h = r.at(clock);
        return h >= own ? 1.0F : Math.max(RiseCurve.FILM, h) / own;
    }

    /**
     * Whether a crust rising at {@code pos} is drawn under its own height now (round 400): a face beside it that its
     * full shape would hide is drawn all the same, or a slit would show through into the neighbour.
     */
    public static boolean crustLow(BlockPos pos) {
        Rise r = RISES.get(pos.asLong());
        return r != null && r.crust && !r.ended && r.to > r.from;
    }

    /** A molten block's height by its shape, blocks: its eighths, open or crusted. */
    static float shapeHeight(BlockState s) {
        return s.getValue(MoltenLavaBlock.LAYERS) / 8.0F;
    }

    /** Whether a fluid is the flow model's molten lava. */
    public static boolean molten(FluidState f) {
        return f.getType() instanceof MoltenLavaFluid;
    }

    /**
     * A block changed on the client (main thread): one of them is a molten lava block. Open lava rises as its fluid;
     * since round 400 a crust too, its model drawn squeezed ({@link #crustScale}): a crusted front comes as a film and
     * swells, a crust thickening by an eighth rises to it, as the open lava does.
     */
    public static void changed(BlockPos pos, BlockState old, BlockState now) {
        if (now.getBlock() instanceof MoltenLavaBlock && !(old.getBlock() instanceof MoltenLavaBlock)) {
            // Any block of new lava, open or crusted: the front's advance, for the log.
            blocksCame++;
            tickCame++;
        }
        long k = pos.asLong();
        if (now.getBlock() instanceof MoltenLavaBlock && !RISES.isEmpty()) {
            // Lava over a crust still rising (round 406): the crust is a whole block with lava on it now and is drawn at
            // its full height at once, or the new lava stood over a gap until the rise under it had ended.
            BlockPos under = pos.below();
            Rise b = RISES.get(under.asLong());
            if (b != null && b.crust && !b.ended) {
                RISES.remove(under.asLong());
                for (int sx = (pos.getX() - 1) >> 4; sx <= (pos.getX() + 1) >> 4; sx++) {
                    for (int sz = (pos.getZ() - 1) >> 4; sz <= (pos.getZ() + 1) >> 4; sz++) {
                        LEFT.add(SectionPos.asLong(sx, under.getY() >> 4, sz));
                    }
                }
            }
        }
        if (!(now.getBlock() instanceof MoltenLavaBlock)) {
            if (!RISES.isEmpty()) RISES.remove(k);
            return;
        }
        boolean crust = now.getValue(MoltenLavaBlock.STAGE) != MoltenLavaBlock.OPEN;
        float to = shapeHeight(now);
        boolean fresh;
        float oldH;
        if (old.getBlock() instanceof MoltenLavaBlock) {
            // Open or crusted before: from the height it had (a crust closing over open lava goes on from it).
            fresh = false;
            oldH = shapeHeight(old);
        } else if (old.isAir() || old.getCollisionShape(Minecraft.getInstance().level, pos).isEmpty()
                || old.is(net.minecraft.world.level.block.Blocks.SNOW)) {
            // New lava over the ground (air, a plant, snow): it comes as a film and swells.
            fresh = true;
            oldH = 0F;
        } else {
            // A rock lava runs over again: drawn as it is.
            if (!RISES.isEmpty()) RISES.remove(k);
            return;
        }
        Rise was = RISES.get(k);
        double t = clock;
        float shown = was != null && !RiseCurve.over(was.start, was.ticks, t) ? was.at(t) : Float.NaN;
        float from = RiseCurve.start(shown, oldH, to, fresh);
        if (crust) {
            if (fresh) crustCame++;
            else crustChanged++;
        } else if (fresh) came++;
        else changed++;
        Minecraft mc = Minecraft.getInstance();
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        boolean near = cam.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) < RANGE * RANGE;
        if (!on() || !near || !RiseCurve.eases(from, to)) {
            // Drawn at once: the whole change is one frame's step.
            if (was != null) RISES.remove(k);
            if (!near) far++;
            note(Math.abs(to - (fresh ? 0F : Float.isNaN(shown) ? oldH : shown)), crust);
            return;
        }
        int n = RiseCurve.ticks(was == null ? -1 : (long) Math.floor(t - was.start));
        RISES.put(k, new Rise(from, to, t, n, fresh, crust));
        // The first build of the rise is the game's own for this change, at the rise's start.
    }

    private static void note(float step, boolean crust) {
        if (step <= 0F) return;
        if (crust) {
            crustStepMost = Math.max(crustStepMost, step);
            return;
        }
        stepMost = Math.max(stepMost, step);
        stepSum += step;
        stepN++;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level != heardIn) {
            RISES.clear();
            LEFT.clear();
            heardIn = level;
        }
        if (level == null || mc.isPaused()) return;
        ticks++;
        burst = Math.max(burst, tickCame);
        tickCame = 0;
        double t = ticks;
        clock = t;
        if (!RISES.isEmpty() || !LEFT.isEmpty()) {
            DIRTY.clear();
            DIRTY.addAll(LEFT);
            LEFT.clear();
            Iterator<Map.Entry<Long, Rise>> it = RISES.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Long, Rise> e = it.next();
                Rise r = e.getValue();
                if (r.ended) {
                    if (t - r.start > KEEP_TICKS) it.remove();
                    continue;
                }
                float h = r.at(t);
                if (Math.abs(h - r.built) < BUILD_STEP && !RiseCurve.over(r.start, r.ticks, t)) continue;
                note(Math.abs(h - r.built), r.crust);
                r.built = h;
                if (RiseCurve.over(r.start, r.ticks, t)) r.ended = true;
                long p = e.getKey();
                int x = BlockPos.getX(p), y = BlockPos.getY(p), z = BlockPos.getZ(p);
                // Its section, and the one beside it on a section's edge (the corners there are shared).
                for (int sx = (x - 1) >> 4; sx <= (x + 1) >> 4; sx++) {
                    for (int sz = (z - 1) >> 4; sz <= (z + 1) >> 4; sz++) DIRTY.add(SectionPos.asLong(sx, y >> 4, sz));
                }
            }
            int n = 0;
            for (it.unimi.dsi.fastutil.longs.LongIterator s = DIRTY.iterator(); s.hasNext(); ) {
                long sec = s.nextLong();
                if (n >= SECTIONS_A_TICK) {
                    LEFT.add(sec);
                    continue;
                }
                mc.levelRenderer.setSectionDirty(SectionPos.x(sec), SectionPos.y(sec), SectionPos.z(sec));
                n++;
            }
            rebuilt += n;
        }
        if (ticks % 20 == 0) {
            if (ClientConfig.LAVA_RISE_LOG.get() && (blocksCame + came + changed + stepN + crustCame + crustChanged > 0 || !RISES.isEmpty() || CraterSmoke.near())) {
                GeysersMod.LOGGER.info(String.format(Locale.ROOT,
                        "LAVA_RISE t=%d on=%b blocks=%d burst=%d came=%d changed=%d far=%d step_max=%.4f step_mean=%.4f steps=%d rises=%d sections=%d fps=%d crust_came=%d crust_changed=%d crust_step_max=%.4f smoke=%d",
                        ticks / 20, on(), blocksCame, burst, came, changed, far, stepMost, stepN == 0 ? 0.0 : stepSum / stepN, stepN,
                        RISES.size(), rebuilt, mc.getFps(), crustCame, crustChanged, crustStepMost,
                        com.jeladastudios.ftsgeology.client.particle.CraterSmokeParticle.alive(level)));
            }
            came = changed = rebuilt = far = stepN = blocksCame = burst = crustCame = crustChanged = 0;
            stepMost = crustStepMost = 0F;
            stepSum = 0.0;
        }
    }
}
