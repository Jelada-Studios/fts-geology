// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;

/** Physical side effects of a volcano, as stateless helpers; {@code VolcanoCoreBlockEntity} owns the cycle. */
public final class VolcanoEruption {

    private VolcanoEruption() {}

    /**
     * Pre-eruption warning: a low rumble from the crater. The black smoke that goes with it is drawn
     * by the client from the state the core sends - see ClientEruptions.
     */
    public static void rumble(ServerLevel level, BlockPos summit, long time) {
        if (time % 40L == 0L) {
            level.playSound(null, summit, SoundEvents.AMBIENT_BASALT_DELTAS_MOOD.value(), SoundSource.BLOCKS,
                    1.5f, 0.4f);
        }
    }

    /** Per-tick eruption spectacle: fire fountain particles, the odd bomb, ambient roar. */
    public static void tickEruption(ServerLevel level, BlockPos summit, int magnitude, int craterR, int eruptionTicks) {
        tickEruption(level, summit, summit, magnitude, craterR, eruptionTicks, EruptionStyle.VULCANIAN, true);
    }

    /**
     * The same by the volcano's style (EruptionStyle): a style that bursts throws its bombs in its bursts
     * ({@link #burst}); one that does not (a shield's fountain) drops a clot of spatter by its vent now and then, while
     * {@code bombs} (its eruption's budget of them is not spent). {@code mouth}: where in its crater it erupts
     * ({@link CraterMouth}); the clots and the ash come from there.
     *
     * @return whether a clot was thrown
     */
    public static boolean tickEruption(ServerLevel level, BlockPos summit, BlockPos mouth, int magnitude, int craterR,
                                       int eruptionTicks, EruptionStyle style, boolean bombs) {
        // The fountain, the smoke column and the booms are the client's, from the state the core sends; see ClientEruptions.

        boolean clot = bombs && !style.bursts() && eruptionTicks % SPATTER_EVERY == 0;
        if (clot) throwBomb(level, summit, mouth, magnitude, craterR, style.reach, style.ordinal());
        // The ground round the summit, out past where its bombs come down, for the clients to hide the trails behind.
        SummitGround.erupting(level, summit, bombReach(magnitude, craterR, style.reach));

        // Ash by its style: a fountain of lava lays next to none.
        if (level.random.nextDouble() < style.ashChance()) ashfall(level, mouth, magnitude);
        if (eruptionTicks % 100 == 0) com.jeladastudios.ftsgeology.advancement.GeologyTrigger.awardNear(level, summit.getX(), summit.getZ(), 200, "eruption");
        // The mountain shakes while it is going off, and much less far out than a quake does: an
        // eruption is felt on its own slopes, not across a county.
        if (eruptionTicks % 5 == 0) {
            com.jeladastudios.ftsgeology.network.ModNetwork.shakeNear(level,
                    summit.getX(), summit.getZ(), 40 + magnitude * 6.0,
                    (float) ((0.35f + magnitude / 22.0f) * style.shake), 20);
        }
        return clot;
    }

    /** Ticks between the clots of spatter a lava fountain drops by its vent. */
    private static final int SPATTER_EVERY = 100;

    /**
     * One burst of a volcano that erupts in bursts: its bombs thrown together, near for a Strombolian burst and far for a
     * Vulcanian blast, and the mountain jolted. The client draws and sounds it from the core's count of them.
     * {@code mouth}: where in the crater it goes off ({@link CraterMouth}).
     */
    public static void burst(ServerLevel level, BlockPos summit, BlockPos mouth, int magnitude, int craterR, EruptionStyle style, int n) {
        for (int i = 0; i < n; i++) throwBomb(level, summit, mouth, magnitude, craterR, style.reach, style.ordinal());
        com.jeladastudios.ftsgeology.network.ModNetwork.shakeNear(level, summit.getX(), summit.getZ(), 60 + magnitude * 8.0,
                (float) ((0.6f + magnitude / 18.0f) * style.shake), 14);
    }

    // === Ash ================================================================

    private static final int ASH_SAMPLES = 16, ASH_FAR_SAMPLES = 2;

    /** Lava, the model's under its crust too: it swallows the ash and the bombs that fall on it. */
    private static final java.util.function.Predicate<BlockState> MELT = com.jeladastudios.ftsgeology.block.MoltenLavaBlock::melt;

    /**
     * Ash settling out of the column onto the ground downwind, as layers of
     * {@link com.jeladastudios.ftsgeology.block.VolcanicAshBlock}. A lobe on the wind's side rather
     * than a ring, so the deposit shows which way the wind blew.
     */
    private static void ashfall(ServerLevel level, BlockPos summit, int magnitude) {
        if (!GeyserConfig.VOLCANIC_ASHFALL.get()) return;

        double[] wind = windNow(level, summit);
        double reach = com.jeladastudios.ftsgeology.network.EruptionPacket.ashReach(magnitude);

        // Enough columns a call that a minute-long eruption visibly greys the ground downwind, and the last few for a
        // bare dusting past that, half as far out again.
        for (int n = 0; n < ASH_SAMPLES + ASH_FAR_SAMPLES; n++) {
            // Distance is square-root biased so the samples spread evenly over the disc rather than
            // piling up at the middle; the thinning below is what puts the weight near the vent.
            double d = reach * Math.sqrt(n < ASH_SAMPLES ? level.random.nextDouble() : 1.0 + 1.25 * level.random.nextDouble());

            // Any bearing, weighted by how well it lines up with the wind, so the lobe has no hard edge.
            double a = level.random.nextDouble() * Math.PI * 2;
            double dirX = Math.cos(a), dirZ = Math.sin(a);
            double align = dirX * wind[0] + dirZ * wind[1];             // -1 upwind, +1 downwind
            double lobe = 0.12 + 0.88 * Math.pow((align + 1.0) * 0.5, 2.2);

            int x = summit.getX() + (int) Math.round(dirX * d);
            int z = summit.getZ() + (int) Math.round(dirZ * d);

            // Thins out with distance as well: solid near the vent, patchy at the edge.
            double thin = d <= reach ? 1.0 - (d / reach) * 0.85 : 0.15 * (1.0 - (d - reach) / (reach * 0.5));
            if (level.random.nextDouble() > thin * lobe) continue;
            if (!com.jeladastudios.ftsgeology.util.Loaded.around(level, new BlockPos(x, level.getSeaLevel(), z))) continue;
            if (com.jeladastudios.ftsgeology.quake.QuakeQuiet.isQuiet(level, x, z)) continue;

            // Not into the crater the column comes out of.
            double sx = x - summit.getX(), sz = z - summit.getZ();
            if (sx * sx + sz * sz < 12 * 12) continue;

            int g = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, x, z);
            if (g == Integer.MIN_VALUE) continue;
            if (com.jeladastudios.ftsgeology.worldgen.TerrainProbe.hasFluidAbove(level, x, z)) continue;

            BlockPos ground = new BlockPos(x, g, z);
            BlockState under = level.getBlockState(ground);
            if (under.is(Blocks.BEDROCK) || !under.getFluidState().isEmpty()) continue;
            // Not onto a live flow or a lava lake, its crust neither: ash melts there.
            if (MELT.test(under) || under.is(Blocks.MAGMA_BLOCK)) continue;

            // Ash already lying here reads as the ground, so the fall deepens that layer rather than the cell
            // above it, where a thin layer cannot hold more.
            settle(level, under.is(com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get())
                    ? ground : ground.above());
        }
    }

    /**
     * Adds one layer of ash to a column, up to a full block. It settles on the ground rather than
     * replacing it, so grass lives, the cone stays basalt and repeated eruptions deepen the deposit.
     *
     * <p>A field under the fall is lost, as farms downwind of Pinatubo and Mount St. Helens were: the crop is
     * buried, and once the ash is a few layers deep the tilled soil under it goes back to dirt. Shovelled off,
     * the ground can be tilled and sown again.</p>
     */
    private static boolean settle(ServerLevel level, BlockPos at) {
        // On melt nothing is laid, by whatever fall it came down in (round 416).
        if (MELT.test(level.getBlockState(at.below()))) return false;
        BlockState here = level.getBlockState(at);
        BlockState ash = com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get()
                .defaultBlockState();
        BlockState below = level.getBlockState(at.below());
        boolean field = below.getBlock() instanceof net.minecraft.world.level.block.FarmBlock;
        if (field && !GeyserConfig.ASHFALL_BURIES_CROPS.get()) return false;

        if (here.is(ash.getBlock())) {
            int layers = here.getValue(
                    com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS);
            if (layers >= 8) return false;                 // as deep as it goes
            layDown(level, at, TfcCompat.translate(level, at, here.setValue(
                    com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS, layers + 1)));
            if (field && layers + 1 >= FIELD_LOST_LAYERS) {
                net.minecraft.world.level.block.FarmBlock.turnToDirt(null, below, level, at.below());
            }
            AshFall.fell(level, at.getX(), at.getZ());
            AshLoad.layered(level, at, layers + 1);
            return true;
        }
        // Ash falls through a tuft of grass, or a crop, and buries it; it does not stack on top of it.
        if (!here.isAir() && !com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isVegetation(here)) return false;
        // A trodden path is buried as the game itself buries one under a block: it goes back to dirt, the ash on it.
        if (below.is(Blocks.DIRT_PATH)) {
            level.setBlock(at.below(), TfcCompat.translate(level, at.below(), Blocks.DIRT.defaultBlockState()), 2);
        }
        if (buryStep(level, at.below(), below, here, ash)) {
            AshFall.fell(level, at.getX(), at.getZ());
            return true;
        }
        if (!ash.canSurvive(level, at)) return false;
        // Over a plant the block must hear of it, or the top half of a tall one stays in the air.
        if (here.isAir()) layDown(level, at, TfcCompat.translate(level, at, ash));
        else level.setBlock(at, TfcCompat.translate(level, at, ash), 2);
        AshFall.fell(level, at.getX(), at.getZ());
        AshLoad.layered(level, at, 1);
        return true;
    }

    /**
     * The first ash on one of the slope's half steps (round 406): the step goes under it, its place taken by ash as deep
     * as the step and a layer over, which keeps the step for when the ash is gone ({@link
     * com.jeladastudios.ftsgeology.block.AshStep}). No ash lies on a half block, and a slope under the ash kept every step bare and green.
     * What grew on it goes with it. A slab a player laid is left, and stays bare; so is a geyser's own cone, washed at every
     * eruption, and a slab that lies on something other than the block it is cut from, which could not be told again. The
     * half steps of a spring's crust and its mats are found again by their colour, the block under them.
     */
    private static boolean buryStep(ServerLevel level, BlockPos step, BlockState slab, BlockState over, BlockState ash) {
        if (!(slab.getBlock() instanceof net.minecraft.world.level.block.SlabBlock)
                || !com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs.on()
                || !com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs.isStep(slab, level.getBlockState(step.below()))
                || com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, step)
                || com.jeladastudios.ftsgeology.eruption.GeyserCone.holds(level, step, slab)) return false;
        if (!over.isAir()) level.setBlock(step.above(), Blocks.AIR.defaultBlockState(), 2);
        level.setBlock(step, TfcCompat.translate(level, step, ash.setValue(
                        com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS, com.jeladastudios.ftsgeology.block.AshStep.LAYERS + 1)
                .setValue(com.jeladastudios.ftsgeology.block.VolcanicAshBlock.STEP,
                        com.jeladastudios.ftsgeology.block.AshStep.of(LavaDress.id(slab)))), 2);
        return true;
    }

    /**
     * Sets a layer of ash and tells the clients. The usual way also has every mob on the server look over its path for
     * each block that changes shape: nine tenths of what a pyroclastic flow cost the server, for a layer of ash no mob's
     * path minds.
     */
    private static void layDown(ServerLevel level, BlockPos at, BlockState state) {
        level.setBlock(at, state, net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE);
        level.getChunkSource().blockChanged(at);
    }

    /**
     * Lays {@code layers} layers of ash on a column whose ground is at {@code groundY}: onto ash already lying there,
     * and on up over a full block of it. Returns how many went down.
     */
    public static int layAsh(ServerLevel level, int x, int groundY, int z, int layers) {
        net.minecraft.world.level.block.Block block = com.jeladastudios.ftsgeology.registry.ModBlocks.VOLCANIC_ASH.get();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos(x, groundY, z);
        int laid = 0;
        for (int i = 0; i < layers && m.getY() < level.getMaxBuildHeight() - 2; i++) {
            BlockState g = level.getBlockState(m);
            while (g.is(block) && g.getValue(com.jeladastudios.ftsgeology.block.VolcanicAshBlock.LAYERS) >= 8) {
                m.move(0, 1, 0);
                g = level.getBlockState(m);
            }
            boolean onto = g.is(block);
            BlockPos at = onto ? m.immutable() : m.above();
            if (!settle(level, at)) break;
            laid++;
            // A half step under it has turned to ash itself: the next layer goes on that.
            if (!onto && !level.getBlockState(m).is(block)) m.move(0, 1, 0);
        }
        return laid;
    }

    /** Layers of ash over a field at which its tilled soil is lost. */
    private static final int FIELD_LOST_LAYERS = 3;

    /**
     * The wind an eruption's ash goes with now: the weather's own over the summit (weather.Atmosphere), as long as a
     * unit vector in a steady wind of four blocks a second and up, shorter in a lighter one, so the lobe of ash
     * rounds out as the air goes still. It was the mountain's prevailing wind every time, whatever was blowing; that
     * one is still what the generated tephra fan lies by (VolcanoGround), the mountain's eruptions over the ages.
     */
    public static double[] windNow(ServerLevel level, BlockPos summit) {
        double[] w = com.jeladastudios.ftsgeology.weather.Atmosphere.wind(level, summit.getX(), summit.getZ());
        double speed = Math.hypot(w[0], w[1]) * 20.0;
        if (speed < 1e-6) return new double[]{0.0, 0.0};
        double k = Math.min(1.0, speed / STEADY_WIND) / (speed / 20.0);
        return new double[]{w[0] * k, w[1] * k};
    }

    /** A wind this strong, blocks a second, carries an eruption's ash off in a full lobe. */
    private static final double STEADY_WIND = 4.0;

    /** This mountain's prevailing wind as a unit vector, derived from its position so it never changes. */
    public static double[] wind(BlockPos summit) {
        long h = summit.getX() * 0x9E3779B97F4A7C15L ^ summit.getZ() * 0xC2B2AE3D27D4EB4FL;
        h ^= h >>> 29; h *= 0xBF58476D1CE4E5B9L; h ^= h >>> 32;
        double a = ((h >>> 11) / (double) (1L << 53)) * Math.PI * 2.0;
        return new double[]{ Math.cos(a), Math.sin(a) };
    }

    /** Once per second while erupting: well lava up the crater so it spills down the mountain. */
    public static boolean spillLava(ServerLevel level, BlockPos summit) {
        // True only when lava was put out, so the core can hold the flow to a budget.
        if (!level.getBlockState(summit).isAir()) return false;
        level.setBlock(summit, TfcCompat.translate(level, summit, Blocks.LAVA.defaultBlockState()), 3);
        level.scheduleTick(summit, Fluids.LAVA, 5);
        return true;
    }

    /** How far past the crater's rim bombs reach, per unit of magnitude beyond six, at the default reach. */
    private static final double BOMB_REACH = 2.5;
    /** The most ticks a bomb is flown for when its throw is worked out; a falling block gives up at 600. */
    private static final int BOMB_FLIGHT = 300;

    /**
     * Hurls a volcanic bomb: one block of basalt thrown out over the crater's rim, to come down on the flanks and lie
     * where it lands. Most fall within a crater's width or two of the rim, the odd one far down the mountain.
     */
    public static void throwBomb(ServerLevel level, BlockPos summit, int magnitude, int craterR) {
        throwBomb(level, summit, magnitude, craterR, 1.0);
    }

    /** The same, its reach past the rim {@code reach} times as far (EruptionStyle). */
    public static void throwBomb(ServerLevel level, BlockPos summit, int magnitude, int craterR, double reach) {
        throwBomb(level, summit, magnitude, craterR, reach, com.jeladastudios.ftsgeology.network.VolcanoBombPacket.NO_STYLE);
    }

    /**
     * How far from the vent a volcano's bombs come down at the most, blocks: past the crater's rim by its magnitude, the
     * configured reach and its style's ({@code reach}).
     */
    public static double bombReach(int magnitude, int craterR, double reach) {
        return craterR + 4 + Math.max(3.0, BOMB_REACH * (6 + magnitude) * GeyserConfig.VOLCANO_BOMB_REACH.get() * reach);
    }

    /** The same, thrown by an eruption of this style (EruptionStyle's ordinal, or VolcanoBombPacket.NO_STYLE). */
    public static void throwBomb(ServerLevel level, BlockPos summit, int magnitude, int craterR, double reach, int style) {
        throwBomb(level, summit, summit, magnitude, craterR, reach, style);
    }

    /**
     * The same, thrown out of the crater's own {@code mouth} ({@link CraterMouth}), which need not lie in the middle of
     * the crater round {@code summit}: where it comes down is picked round the crater, and the throw is worked out from
     * the mouth to there, over the rim on that way.
     */
    public static void throwBomb(ServerLevel level, BlockPos summit, BlockPos mouth, int magnitude, int craterR, double reach, int style) {
        double inner = craterR + 4;
        double outer = bombReach(magnitude, craterR, reach);
        double d = inner + (outer - inner) * Math.pow(level.random.nextDouble(), 1.5);
        double a = level.random.nextDouble() * Math.PI * 2;
        int tx = summit.getX() + (int) Math.round(Math.cos(a) * d);
        int tz = summit.getZ() + (int) Math.round(Math.sin(a) * d);
        if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, new BlockPos(tx, summit.getY(), tz))) return;
        int tg = com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level, tx, tz);
        if (tg == Integer.MIN_VALUE) return;

        // Thrown so as to come down on the target: the rise decides how long it flies, and the push out is what covers
        // the distance over that time, as a falling block flies -- pulled down, then slowed by the air, every tick.
        // Thrown high enough to clear the crater's rim on its way: from a vent at the foot of a funnel, a low throw hit the
        // funnel's wall and fell back in.
        BlockPos from = mouth.above(2);
        // Out of the lake's face where it stands that high: the throw empties the cell it starts from.
        for (int i = 0; i < 8 && level.getFluidState(from).is(net.minecraft.tags.FluidTags.LAVA); i++) from = from.above();
        // None through what a player built over the vent: the game takes the block there away without a word.
        BlockState over = level.getBlockState(from);
        if (!over.isAir() && (over.is(Blocks.BEDROCK) || over.hasBlockEntity()
                || com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(over)
                || com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, from))) return;
        int offX = mouth.getX() - summit.getX(), offZ = mouth.getZ() - summit.getZ();
        double dx = Math.cos(a), dz = Math.sin(a);
        if (offX != 0 || offZ != 0) {
            double tox = Math.cos(a) * d - offX, toz = Math.sin(a) * d - offZ;
            d = Math.max(1.0, Math.hypot(tox, toz));
            dx = tox / d;
            dz = toz / d;
        }
        // The rim on its way: the ground from a little inside the crater's circle to a little outside it, in blocks
        // from where it is thrown.
        int[] band = BombFlight.rimBand(offX, offZ, dx, dz, Math.max(1, craterR - 4), craterR + 6);
        int rim = Integer.MIN_VALUE;
        for (int r = band[0]; r <= band[1]; r++) {
            rim = Math.max(rim, com.jeladastudios.ftsgeology.worldgen.TerrainProbe.groundY(level,
                    mouth.getX() + (int) Math.round(dx * r), mouth.getZ() + (int) Math.round(dz * r)));
        }
        for (double rise = 0.9 + level.random.nextDouble() * 0.6; rise <= BOMB_RISE; rise += 0.1) {
            int ticks = BombFlight.ticksToGround(from.getY(), tg + 1.0, rise, BOMB_FLIGHT);
            if (ticks < 0) continue;
            double push = d / BombFlight.carry(ticks);
            if (!BombFlight.clears(from.getY(), rise, push, band[0], band[1], rim + 2, BOMB_FLIGHT)) continue;
            // Thrown where nothing moves, it would hang in the air over the crater: none is thrown there.
            if (!level.isPositionEntityTicking(from)) return;
            FallingBlockEntity bomb = FallingBlockEntity.fall(level, from, Blocks.BASALT.defaultBlockState());
            // Where it cannot lie as a block (on a slab, in deep snow, past the falling block's time) it shatters: it
            // came back as an item, and an eruption's hundreds of bombs left the flanks strewn with them. On ash it
            // sinks in and lies there (AshPlacing).
            bomb.dropItem = false;
            bomb.setDeltaMovement(new Vec3(dx * push, rise, dz * push));
            bomb.setHurtsEntities(3.0f, 12);
            bomb.hurtMarked = true;
            Flying flying = new Flying(summit, level.getGameTime() + ticks, tg + 1.0, magnitude, style);
            IN_FLIGHT.put(bomb, flying);
            // Told to the clients near enough to see it, which fly it and draw its trail themselves.
            tell(level, bomb, flying);
            THROWN++;
            return;
        }
    }

    /** The hardest a bomb is thrown up, in blocks a tick. */
    private static final double BOMB_RISE = 3.0;

    /**
     * A bomb in the air: the vent it came from, the game tick it is expected down and the height it comes down at, its
     * eruption's magnitude and style for the size of its smoke, and the players it has been told to.
     */
    private static final class Flying {
        final BlockPos summit;
        final long landsAt;
        final double landY;
        final int size, style;
        final it.unimi.dsi.fastutil.ints.IntOpenHashSet told = new it.unimi.dsi.fastutil.ints.IntOpenHashSet(4);

        Flying(BlockPos summit, long landsAt, double landY, int size, int style) {
            this.summit = summit;
            this.landsAt = landsAt;
            this.landY = landY;
            this.size = size;
            this.style = style;
        }
    }

    /** Bombs in the air, held here to tell of their flight: FallingBlockEntity offers no hook. */
    private static final java.util.Map<FallingBlockEntity, Flying> IN_FLIGHT = new java.util.LinkedHashMap<>();

    /**
     * A player gone to another level or respawned: no bomb counted as told to them, so one still in the air is told
     * again if they are near it (and its summit's ground first, SummitGround.forgetPlayer).
     */
    public static void forgetPlayer(net.minecraft.server.level.ServerPlayer player) {
        int id = player.getId();
        for (Flying f : IN_FLIGHT.values()) f.told.remove(id);
    }

    /** A world closed: the bombs still in its air let go. */
    public static void forgetBombs() {
        IN_FLIGHT.clear();
        BOMB_TICK.clear();
    }

    /**
     * Tells a bomb's flight as it stands now (where it is, what it carries, how much longer it is expected to fly) to
     * every player within {@link #BOMB_SEEN} of it not yet told: as it is thrown, and every second after to whoever has
     * come near. A player near who has not had the summit's ground is sent that first (SummitGround).
     */
    private static void tell(ServerLevel level, FallingBlockEntity b, Flying f) {
        com.jeladastudios.ftsgeology.network.ModNetwork.sendBombNear(level, b.getX(), b.getY(), b.getZ(), BOMB_SEEN, () -> {
            Vec3 v = b.getDeltaMovement();
            return com.jeladastudios.ftsgeology.network.VolcanoBombPacket.launch(b.getId(), b.getX(), b.getY(), b.getZ(),
                    v.x, v.y, v.z, (int) Math.max(1, f.landsAt - level.getGameTime()), f.landY, f.size, f.style);
        }, f.told, p -> SummitGround.offer(level, f.summit, p));
    }

    /** Tells every player a bomb was told to how it ended (VolcanoBombPacket's LANDED, MELTED or LOST), and where. */
    private static void ended(ServerLevel level, FallingBlockEntity b, Flying f, byte how) {
        if (f.told.isEmpty()) return;
        com.jeladastudios.ftsgeology.network.VolcanoBombPacket packet =
                com.jeladastudios.ftsgeology.network.VolcanoBombPacket.end(how, b.getId(), b.getX(), b.getY(), b.getZ());
        for (net.minecraft.server.level.ServerPlayer p : level.players()) {
            if (f.told.contains(p.getId())) com.jeladastudios.ftsgeology.network.ModNetwork.sendTo(p, packet);
        }
    }

    /**
     * Every tick while bombs are in the air, eruption or not: a bomb about to come down in lava sinks into it instead of
     * setting there as a block, or a crater lake filled up with its own bombs; the whistle of one on its way down; the
     * thud of one landing; and the clients told of each one's flight and of its end. Its smoke and fire are the
     * clients' own (ClientVolcanoBombs), drawn from what they are told: sent as particles, a trail showed through every
     * hill the game had not drawn itself.
     */
    public static void tickBombs(ServerLevel level) {
        if (IN_FLIGHT.isEmpty()) return;
        // Every volcano core in the world calls this each tick; once is enough.
        Long last = BOMB_TICK.put(level.dimension(), level.getGameTime());
        if (last != null && last == level.getGameTime()) return;
        boolean melt = GeyserConfig.VOLCANO_BOMBS_MELT_IN_LAVA.get();
        for (java.util.Iterator<java.util.Map.Entry<FallingBlockEntity, Flying>> it = IN_FLIGHT.entrySet().iterator(); it.hasNext(); ) {
            java.util.Map.Entry<FallingBlockEntity, Flying> e = it.next();
            FallingBlockEntity b = e.getKey();
            Flying f = e.getValue();
            if (b.level() != level) continue;
            if (!b.isAlive() || b.isRemoved()) {
                it.remove();
                // Gone with its chunk, or to another world, it has not come down: no thud where nobody is.
                net.minecraft.world.entity.Entity.RemovalReason why = b.getRemovalReason();
                if (why != null && why != net.minecraft.world.entity.Entity.RemovalReason.KILLED
                        && why != net.minecraft.world.entity.Entity.RemovalReason.DISCARDED) {
                    ended(level, b, f, com.jeladastudios.ftsgeology.network.VolcanoBombPacket.LOST);
                    continue;
                }
                ended(level, b, f, com.jeladastudios.ftsgeology.network.VolcanoBombPacket.LANDED);
                // Where it could not lie as a block it would have shattered to nothing: set it on the nearest firm spot.
                settleBomb(level, b.blockPosition());
                landed(level, b.position());
                LANDED++;
                LANDED_AT += Math.hypot(b.getX() - f.summit.getX() - 0.5, b.getZ() - f.summit.getZ() - 0.5);
                continue;
            }
            if (melt && headsIntoLava(level, b)) {
                level.sendParticles(ParticleTypes.LAVA, b.getX(), b.getY(), b.getZ(), 10, 0.4, 0.2, 0.4, 0.1);
                level.playSound(null, b.blockPosition(), SoundEvents.LAVA_POP, SoundSource.BLOCKS, 1.5f, 0.7f);
                ended(level, b, f, com.jeladastudios.ftsgeology.network.VolcanoBombPacket.MELTED);
                b.discard();
                it.remove();
                MELTED++;
                continue;
            }
            // Whoever has come near since it was thrown, once a second.
            if ((level.getGameTime() + b.getId()) % 20 == 0) tell(level, b, f);
            // Its whistle once it is on its way down.
            if (b.getDeltaMovement().y < WHISTLE_FALL && !b.getPersistentData().getBoolean(WHISTLED)) {
                b.getPersistentData().putBoolean(WHISTLED, true);
                level.playSound(null, b.getX(), b.getY(), b.getZ(), com.jeladastudios.ftsgeology.registry.ModSounds.CALDERA_BOMB_WHISTLE.get(),
                        SoundSource.BLOCKS, 2.0f, 1.2f + level.random.nextFloat() * 0.2f);
            }
        }
    }

    /**
     * How far off a player is told of a bomb, to see its fire and the dust of its landing, blocks. The game shows a
     * server's particles to 32 blocks: from further off a bomb was a block gliding through the air, and an eruption threw
     * nothing that looked dangerous. 192 while its trail was sent as particles, a few packets a tick; told as two small
     * packets a bomb, twice as far.
     */
    public static final double BOMB_SEEN = 384.0;
    /** How fast a bomb has to be falling for its whistle to start, blocks a tick, and the mark of one that has whistled. */
    private static final double WHISTLE_FALL = -0.45;
    private static final String WHISTLED = "fts_whistled";

    /** The tick each dimension's bombs were last gone through: the game time is the same in all of them. */
    private static final java.util.Map<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>, Long> BOMB_TICK =
            new java.util.HashMap<>();

    /** Bombs thrown, sunk in lava and landed, and how far from their vent all the landed ones came down, for the log. */
    private static long THROWN, MELTED, LANDED, SETTLED;
    private static double LANDED_AT;

    public static String bombSummary() {
        return String.format(java.util.Locale.ROOT, "bombs: %d thrown, %d sank in lava, %d landed %.0f blocks out on average, %d set beside where they fell",
                THROWN, MELTED, LANDED, LANDED == 0 ? 0.0 : LANDED_AT / LANDED, SETTLED);
    }

    /**
     * Whether a bomb passes through lava before its next tick is over. Looked for along the whole way it is about to
     * move and a block under it, since a fast bomb goes through a shallow lake and sets on its floor in a single tick.
     * A crusted plate of a lake is lava to it (round 416): a bomb goes through a skin, and lay on it as a block.
     */
    private static boolean headsIntoLava(ServerLevel level, FallingBlockEntity b) {
        Vec3 p = b.position(), v = b.getDeltaMovement().add(0, -0.04, 0);
        int steps = 1 + (int) Math.ceil(v.length() * 2);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int i = 0; i <= steps; i++) {
            double f = i / (double) steps;
            at.set(p.x + v.x * f, p.y + v.y * f, p.z + v.z * f);
            if (MELT.test(level.getBlockState(at))) return true;
        }
        at.set(p.x + v.x, p.y + v.y - 1, p.z + v.z);
        return v.y < 0 && MELT.test(level.getBlockState(at));
    }

    /**
     * A bomb that came down where it could not lie as a block was lost: on a slab, a path, deep snow or a fence, and
     * most often caught by the edge of a step or a crown with nothing under its own cell, when the game breaks a falling
     * block rather than set it down. More than half of an eruption's bombs went so (round 351), and the flanks kept
     * fewer than it threw, and none on the ground a player had built over. Set it instead on
     * the nearest spot within {@link #SETTLE_REACH} blocks where a block could stand: room (air, grass, a snow layer)
     * over firm ground, in a loaded chunk, where nobody stands. Nothing a player set is replaced, since only blocks the
     * game itself replaces are written over. Where it did come to lie, as basalt at its place, nothing is done.
     */
    private static void settleBomb(ServerLevel level, BlockPos at) {
        if (level.getBlockState(at).is(Blocks.BASALT)) return;
        BlockPos best = null;
        int bestD = Integer.MAX_VALUE;
        BlockPos.MutableBlockPos c = new BlockPos.MutableBlockPos();
        for (int dy = 1; dy >= -1; dy--) {
            for (int dx = -SETTLE_REACH; dx <= SETTLE_REACH; dx++) {
                for (int dz = -SETTLE_REACH; dz <= SETTLE_REACH; dz++) {
                    int d = BombFlight.settleCost(dx, dy, dz);
                    if (d >= bestD) continue;
                    c.set(at.getX() + dx, at.getY() + dy, at.getZ() + dz);
                    if (!com.jeladastudios.ftsgeology.util.Loaded.block(level, c)) continue;
                    net.minecraft.world.level.block.state.BlockState here = level.getBlockState(c);
                    if (!here.canBeReplaced() || !here.getFluidState().isEmpty()) continue;
                    BlockPos under = c.below();
                    if (MELT.test(level.getBlockState(under))) continue;
                    if (!level.getBlockState(under).isFaceSturdy(level, under, net.minecraft.core.Direction.UP)) continue;
                    // Not onto whoever stands there: a block set inside an animal or a player smothers it.
                    if (!level.isUnobstructed(Blocks.BASALT.defaultBlockState(), c,
                            net.minecraft.world.phys.shapes.CollisionContext.empty())) continue;
                    best = c.immutable();
                    bestD = d;
                }
            }
        }
        if (best == null) return;
        level.setBlock(best, Blocks.BASALT.defaultBlockState(), 3);
        SETTLED++;
    }

    /** How far to the side a bomb that could not lie where it came down may be set instead, blocks. */
    private static final int SETTLE_REACH = 2;

    /**
     * The thud of a bomb coming down: sparks and chips of rock thrown out, seen near by as the game shows any particle;
     * the crack of rock and a heavy thud, and the ground jolted for whoever stands within a few blocks. The dust and
     * the smoke that stands over the place, seen from as far as the bomb was, are the clients' (ClientVolcanoBombs),
     * hidden behind the hills in front of them.
     */
    private static void landed(ServerLevel level, Vec3 at) {
        level.sendParticles(ParticleTypes.LAVA, at.x, at.y + 0.3, at.z, 12, 0.5, 0.2, 0.5, 0.05);
        level.sendParticles(new net.minecraft.core.particles.BlockParticleOption(ParticleTypes.BLOCK, Blocks.BASALT.defaultBlockState()),
                at.x, at.y + 0.4, at.z, 24, 0.6, 0.3, 0.6, 0.2);
        BlockPos p = BlockPos.containing(at);
        level.playSound(null, p, SoundEvents.BASALT_BREAK, SoundSource.BLOCKS, 1.5f, 0.6f);
        // The game's own explosion, for a small eruption's bomb (the great eruptions' bombs keep their own sounds).
        level.playSound(null, p, SoundEvents.GENERIC_EXPLODE, SoundSource.BLOCKS,
                4.0f, 0.9f + level.random.nextFloat() * 0.2f);
        com.jeladastudios.ftsgeology.network.ModNetwork.shakeNear(level, p.getX(), p.getZ(), 20.0, 0.35f, 6);
    }

    /** Idle black smoke from a lava pool cell or a surface vent. */
    public static void smokeAt(ServerLevel level, BlockPos p) {
        level.sendParticles(ParticleTypes.LARGE_SMOKE,
                p.getX() + 0.5, p.getY() + 1.1, p.getZ() + 0.5, 2, 0.25, 0.15, 0.25, 0.01);
    }

    /** Idle smoke from a vent on the mountainside: fine and dark, a thin thread, not the lake's big puffs. */
    public static void ventSmokeAt(ServerLevel level, BlockPos p) {
        level.sendParticles(ParticleTypes.SMOKE,
                p.getX() + 0.5, p.getY() + 1.1, p.getZ() + 0.5, 6, 0.12, 0.2, 0.12, 0.015);
    }

    /** Seeps lava out of a surface vent during an eruption, with its own spatter and hiss. */
    public static void seepVent(ServerLevel level, BlockPos vent) {
        seepVent(level, vent, true);
    }

    /**
     * As {@link #seepVent(ServerLevel, BlockPos)}; with {@code pour} false the outlet only spits and smokes and lays
     * no vanilla lava (round 394, Y2: with {@code lavaFlowModel} on no lava spreads the vanilla way).
     */
    public static void seepVent(ServerLevel level, BlockPos vent, boolean pour) {
        boolean opened = pour && com.jeladastudios.ftsgeology.util.Loaded.near(level, vent.getX(), vent.getZ(), 1) && level.getBlockState(vent).isAir();
        if (opened) {
            level.setBlock(vent, TfcCompat.translate(level, vent, Blocks.LAVA.defaultBlockState()), 3);
            level.scheduleTick(vent, Fluids.LAVA, 5);
        }
        double x = vent.getX() + 0.5, y = vent.getY() + 1.0, z = vent.getZ() + 0.5;
        level.sendParticles(ParticleTypes.LAVA, x, y, z, opened ? 4 : 1, 0.3, 0.1, 0.3, 0.0);
        level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + 0.4, z, 3, 0.3, 0.3, 0.3, 0.02);
        if (opened) {
            level.playSound(null, vent, SoundEvents.LAVA_POP, SoundSource.BLOCKS, 0.8f, 0.6f);
        }
    }

    /** A puff of steam where a lava cell touches water, riding the {@link #coolScatteredLava} sweep. */
    private static void steamIfWet(ServerLevel level, BlockPos p) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
            if (!level.getBlockState(p.relative(d)).getFluidState()
                    .is(net.minecraft.tags.FluidTags.WATER)) continue;
            level.sendParticles(com.jeladastudios.ftsgeology.registry.ModParticles.LAVA_STEAM.get(),
                    p.getX() + 0.5, p.getY() + 1.0, p.getZ() + 0.5, 1, 0.4, 0.1, 0.4, 0.0);
            level.playSound(null, p, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 0.6f, 1.2f);
            return;
        }
    }

    /**
     * Clears a vent's fresh lava after the eruption and leaves the outlet open, since
     * {@link #seepVent} only fills air. Runoff around it petrifies in {@link #coolScatteredLava}.
     */
    public static void dryVent(ServerLevel level, BlockPos vent) {
        if (level.getBlockState(vent).getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) {
            level.setBlock(vent, TfcCompat.translate(level, vent, Blocks.AIR.defaultBlockState()), 3);
        }
    }

    /**
     * After an eruption, hardens spilled lava outside the crater while the crater lake stays molten. A flow becomes
     * a skin on the ground it ran over: the volcano never grows, lava above the original summit is drained, and
     * lava over air is left alone. Only the chunk sections whose palette holds lava or fire are looked through; what is
     * found is then cooled from the bottom of the box up and in the order of the box, because each cell's fate turns on
     * what the cells before it became: lava in a hollow sets on the lava that set under it, and a skin already left
     * counts toward the sheet beside it. Ground not in memory waits for a later sweep, the server does not wait for it.
     *
     * <p>Standing lava (a source) is the volcano's own only at its crater, its outlets and its seal ({@code near} blocks
     * round the summit, {@code keepVents}, {@code seal}): what runs from them is running lava. Any other source is a
     * player's or a cave's, and is left; see {@link #ownSource}.</p>
     *
     * @return the chunks that ground is in, so a caller can sweep again once they are in memory
     */
    public static long[] coolScatteredLava(ServerLevel level, BlockPos summit, int craterR, int reach,
                                         long[] keepVents, long[] molten, long[] seal, int near) {
        boolean anySource = sourcesSpread(level);
        it.unimi.dsi.fastutil.longs.LongOpenHashSet own = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        if (!anySource) {
            if (seal != null) for (long v : seal) own.add(v);
            // An outlet's lava stands in the cell over it (seepVent).
            if (keepVents != null) for (long v : keepVents) own.add(BlockPos.of(v).above().asLong());
        }
        int keep2 = (craterR + 1) * (craterR + 1);
        // The volcano's own outlets stay molten between eruptions, and so do the cells built as lava: summit pool,
        // caldera lake, fissure ponds, shapes a radius cannot express.
        it.unimi.dsi.fastutil.longs.LongOpenHashSet kept = new it.unimi.dsi.fastutil.longs.LongOpenHashSet(
                (keepVents == null ? 0 : keepVents.length) + (molten == null ? 0 : molten.length));
        if (keepVents != null) for (long v : keepVents) kept.add(v);
        if (molten != null) for (long v : molten) kept.add(v);

        int x0 = summit.getX() - reach, x1 = summit.getX() + reach, z0 = summit.getZ() - reach, z1 = summit.getZ() + reach;
        int y0 = summit.getY() - reach, y1 = summit.getY() + 6;
        it.unimi.dsi.fastutil.longs.LongArrayList found = new it.unimi.dsi.fastutil.longs.LongArrayList();
        it.unimi.dsi.fastutil.longs.LongOpenHashSet missed = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
        for (int cx = x0 >> 4; cx <= x1 >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= z1 >> 4; cz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    missed.add(net.minecraft.world.level.ChunkPos.asLong(cx, cz));
                    continue;
                }
                int xa = Math.max(x0 - (cx << 4), 0), xb = Math.min(x1 - (cx << 4), 15);
                int za = Math.max(z0 - (cz << 4), 0), zb = Math.min(z1 - (cz << 4), 15);
                for (int sy = y0 >> 4; sy <= y1 >> 4; sy++) {
                    int index = chunk.getSectionIndexFromSectionY(sy);
                    if (index < 0 || index >= chunk.getSections().length) continue;
                    net.minecraft.world.level.chunk.LevelChunkSection section = chunk.getSection(index);
                    if (section.hasOnlyAir() || !section.getStates().maybeHas(VolcanoEruption::cools)) continue;
                    int ya = Math.max(y0 - (sy << 4), 0), yb = Math.min(y1 - (sy << 4), 15);
                    for (int lz = za; lz <= zb; lz++) {
                        for (int lx = xa; lx <= xb; lx++) {
                            int x = (cx << 4) + lx, z = (cz << 4) + lz;
                            int dx = x - summit.getX(), dz = z - summit.getZ();
                            if (dx * dx + dz * dz <= keep2) continue; // leave the crater lake molten
                            for (int ly = ya; ly <= yb; ly++) {
                                BlockState lies = section.getBlockState(lx, ly, lz);
                                if (!cools(lies)) continue;
                                int y = (sy << 4) + ly;
                                if (kept.contains(BlockPos.asLong(x, y, z))) continue;
                                if (!anySource && lies.is(Blocks.LAVA) && lies.getFluidState().isSource()
                                        && !ownSource(dx, y - summit.getY(), dz, near)
                                        && !own.contains(BlockPos.asLong(x, y, z))) continue;
                                found.add((long) (z - z0) << 40 | (long) (y - y0) << 20 | (x - x0));
                            }
                        }
                    }
                }
            }
        }
        long[] order = found.toLongArray();
        java.util.Arrays.sort(order);
        for (long o : order) {
            BlockPos p = new BlockPos(x0 + (int) (o & 0xFFFFF), y0 + (int) (o >> 20 & 0xFFFFF), z0 + (int) (o >> 40));
            // Its neighbours are read and told, and one still on its way in would hold the server up.
            if (com.jeladastudios.ftsgeology.util.Loaded.around(level, p)) {
                coolCell(level, summit, p);
                continue;
            }
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                BlockPos q = p.relative(d);
                if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, q)) missed.add(net.minecraft.world.level.ChunkPos.asLong(q));
            }
        }
        return missed.toLongArray();
    }

    /**
     * Whether lava may come to stand as a source where no eruption put one: with Flowing Fluids, whose lava is all
     * counted alike, or with the game's lavaSourceConversion on. A sweep cannot tell the volcano's own then.
     */
    private static boolean sourcesSpread(ServerLevel level) {
        return FINITE_FLUIDS || level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_LAVA_SOURCE_CONVERSION);
    }

    private static final boolean FINITE_FLUIDS = net.minecraftforge.fml.ModList.get() != null
            && net.minecraftforge.fml.ModList.get().isLoaded("flowing_fluids");

    /**
     * Whether a source at this offset from the summit is the volcano's own: within {@code near} blocks of it to the
     * side, and no deeper than a little more than that.
     */
    static boolean ownSource(int dx, int dy, int dz, int near) {
        return dx * dx + dz * dz <= near * near && dy >= -(near + 8);
    }

    /** What a sweep has anything to do with. */
    private static boolean cools(BlockState s) {
        return s.is(Blocks.FIRE) || (!s.getFluidState().isEmpty() && s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA));
    }

    /** One cell of lava or fire a sweep came to. */
    private static void coolCell(ServerLevel level, BlockPos summit, BlockPos p) {
        BlockState here = level.getBlockState(p);
        // Any lava resting on solid ground, so a mid-air stream never becomes a spike. Fire it
        // started is put out, unless eruptionsStartFires lets the burn outlive the flow.
        if (here.is(Blocks.FIRE)) {
            // A player's fireplace burns on: fire on netherrack or the like that a player laid.
            BlockPos hearth = p.below();
            if (level.getBlockState(hearth).isFireSource(level, hearth, net.minecraft.core.Direction.UP)
                    && com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(level, hearth)) return;
            if (!GeyserConfig.ERUPTIONS_START_FIRES.get()) {
                level.setBlock(p, TfcCompat.translate(level, p, Blocks.AIR.defaultBlockState()), 2);
            }
            return;
        }
        if (!here.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)) return;
        // Quench steam wherever the flow has reached water. Sampled rather than fired on every
        // cell of every sweep, so a long shoreline hisses instead of turning white.
        if (level.random.nextInt(3) == 0) steamIfWet(level, p);
        BlockState below = level.getBlockState(p.below());
        if (below.isAir() || !below.getFluidState().isEmpty()) return;   // must rest on solid ground
        if (p.getY() > summit.getY()) {
            level.setBlock(p, TfcCompat.translate(level, p, Blocks.AIR.defaultBlockState()), 2); // drain it: never stack upward
            return;
        }
        // Lava that pooled in a hollow freezes where it lies.
        if (walledSides(level, p) >= 3) {
            com.jeladastudios.ftsgeology.util.Freeze.set(level, p, TfcCompat.translate(level, p, (level.random.nextInt(3) == 0
                    ? Blocks.TUFF : Blocks.BASALT).defaultBlockState()), 2);
            return;
        }
        // A stream over the surface leaves a skin, never a course laid on top: cooling in place combed a flank
        // with ridges one block high along every finger the flow split into. Only a sheet of lava leaves one:
        // a thread one block wide, which is what a flow splits into on the way down, scorches the ground and
        // is gone, or every eruption combed the flank again in tuff. The ground under a sheet turns to rock,
        // mostly tuff so the trace reads as baked ground rather than a black stripe; the volcano's own rock
        // takes a fresh crust.
        level.setBlock(p, TfcCompat.translate(level, p, Blocks.AIR.defaultBlockState()), 2);
        if (flowSides(level, p) < 2) return;
        if (below.is(Blocks.BEDROCK) || below.hasBlockEntity()
                || com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(below)) return;
        // A live volcano's own courses keep their glow: a crust is left as it is.
        if (below.is(com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get())) return;
        BlockState skin = ownRock(below)
                ? com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState()
                        .setValue(com.jeladastudios.ftsgeology.block.CoolingCrustBlock.AGES, true)
                : (level.random.nextInt(100) < 65 ? Blocks.TUFF : Blocks.BASALT).defaultBlockState();
        level.setBlock(p.below(), TfcCompat.translate(level, p.below(), skin), 2);
        BiomeScars.mark(level, p.getX(), p.getY() - 1, p.getZ());
    }

    /** How many of the four horizontal neighbours are solid: three or more and the cell is a hollow. */
    private static int walledSides(ServerLevel level, BlockPos p) {
        int n = 0;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockState s = level.getBlockState(p.relative(d));
            if (!s.isAir() && s.getFluidState().isEmpty()) n++;
        }
        return n;
    }

    /**
     * How many of the four horizontal neighbours are part of the flow: lava, or a skin already left this sweep. Two
     * or more and the cell is inside a sheet; fewer and it is a thread.
     */
    private static int flowSides(ServerLevel level, BlockPos p) {
        int n = 0;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos q = p.relative(d);
            if (level.getBlockState(q).getFluidState().is(net.minecraft.tags.FluidTags.LAVA)
                    || ownRock(level.getBlockState(q.below()))) n++;
        }
        return n;
    }

    /** Rock a volcano lays down itself, which a fresh flow crusts over rather than turning to more of it. */
    private static boolean ownRock(BlockState s) {
        return s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.BLACKSTONE) || s.is(Blocks.TUFF)
                || s.is(Blocks.MAGMA_BLOCK)
                || s.is(com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get());
    }

    /**
     * At eruption end, re-lines the summit crater at the summit's own Y: the cells built as lava refilled, and the
     * lava's open edges walled. A volcano saved before it kept that list gets the disc it always had instead: molten
     * inside the carved crater radius, cooled rock on the rim.
     */
    public static void formCrater(ServerLevel level, BlockPos summit, int craterR, long[] molten) {
        // Refill every cell built as lava, including a caldera's lake and a fissure's ponds. Basalt standing in one is a
        // bomb that set there before bombs sank, and melts back into the lake.
        boolean melt = GeyserConfig.VOLCANO_BOMBS_MELT_IN_LAVA.get();
        if (molten != null) {
            for (long key : molten) {
                BlockPos p = BlockPos.of(key);
                BlockState s = level.getBlockState(p);
                if (s.isAir() || (melt && s.is(Blocks.BASALT))) {
                    level.setBlock(p, TfcCompat.translate(level, p, Blocks.LAVA.defaultBlockState()), 3);
                }
            }
        }
        // With the list, the list is the crater. A round disc over a shield's lobed lake flooded the ground between
        // its lobes, rimless, and the lava ran down the flank after every eruption.
        if (molten == null || molten.length == 0) fillCraterDisc(level, summit, craterR);
        sealMoltenEdges(level, molten, summit, craterR + 1);
        // What ran off the summit and is no longer fed: a lake walled only now left its old overflow standing on the
        // flank, and running lava nothing feeds and nothing ticks stays where it is.
        int reach = craterR;
        if (molten != null) {
            for (long key : molten) {
                BlockPos p = BlockPos.of(key);
                reach = Math.max(reach, (int) Math.ceil(Math.hypot(p.getX() - summit.getX(), p.getZ() - summit.getZ())));
            }
        }
        drainRunningLava(level, summit, reach + DRAIN_PAST_LAKE, DRAIN_DEPTH);
    }

    /** How far past the summit's lava, and how far under it, running lava is drained at the end of an eruption. */
    private static final int DRAIN_PAST_LAKE = 24, DRAIN_DEPTH = 48;

    /**
     * Takes the running lava round a summit, within {@code radius} of it and from {@code depth} under it to a few blocks
     * over it. Only the chunk sections whose palette holds running lava are looked through.
     */
    private static void drainRunningLava(ServerLevel level, BlockPos summit, int radius, int depth) {
        int y0 = summit.getY() - depth, y1 = summit.getY() + 4;
        long r2 = (long) radius * radius;
        java.util.function.Predicate<BlockState> running = s -> s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA)
                && !s.getFluidState().isSource();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int cx = (summit.getX() - radius) >> 4; cx <= (summit.getX() + radius) >> 4; cx++) {
            for (int cz = (summit.getZ() - radius) >> 4; cz <= (summit.getZ() + radius) >> 4; cz++) {
                if (!com.jeladastudios.ftsgeology.util.Loaded.chunk(level, cx, cz)) continue;
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunk(cx, cz);
                for (int sy = y0 >> 4; sy <= y1 >> 4; sy++) {
                    int index = chunk.getSectionIndexFromSectionY(sy);
                    if (index < 0 || index >= chunk.getSections().length) continue;
                    net.minecraft.world.level.chunk.LevelChunkSection section = chunk.getSection(index);
                    if (section.hasOnlyAir() || !section.getStates().maybeHas(running)) continue;
                    for (int lx = 0; lx < 16; lx++) {
                        for (int lz = 0; lz < 16; lz++) {
                            int x = (cx << 4) + lx, z = (cz << 4) + lz;
                            long dx = x - summit.getX(), dz = z - summit.getZ();
                            if (dx * dx + dz * dz > r2) continue;
                            for (int ly = 0; ly < 16; ly++) {
                                int y = (sy << 4) + ly;
                                if (y < y0 || y > y1) continue;
                                if (!running.test(section.getBlockState(lx, ly, lz))) continue;
                                p.set(x, y, z);
                                level.setBlock(p, TfcCompat.translate(level, p, Blocks.AIR.defaultBlockState()), 3);
                            }
                        }
                    }
                }
            }
        }
    }

    /** The crater of a volcano saved without its list of lava cells: molten inside the radius, cooled rock on the rim. */
    private static void fillCraterDisc(ServerLevel level, BlockPos summit, int craterR) {
        int r = Math.max(1, craterR);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > r * r) continue;
                BlockPos p = summit.offset(dx, 0, dz);
                BlockState s = level.getBlockState(p);
                if (s.is(Blocks.BEDROCK)) continue;
                FluidState fs = s.getFluidState();
                if (d2 < (r - 1) * (r - 1)) {
                    // The whole floor inside the rim, air only, so basalt the eruption laid down stays.
                    if (fs.isEmpty()) level.setBlock(p, TfcCompat.translate(level, p, Blocks.LAVA.defaultBlockState()), 3);
                } else {
                    // rim: cooled volcanic rock, occasionally still smouldering
                    if (!s.isAir() && fs.isEmpty()) {
                        level.setBlock(p, TfcCompat.translate(level, p, (level.random.nextInt(3) == 0
                                ? Blocks.MAGMA_BLOCK : Blocks.BASALT).defaultBlockState()), 3);
                    }
                }
            }
        }
    }

    /**
     * Walls the lava of a volcano's summit where it stands open: beside each cell of it, a cell of air or plants, or
     * lava running out of it, that is not itself lava standing still becomes basalt. The lava is the cells it was built
     * with and, within {@code radius} of {@code summit} at the summit's own height, any other still lava there, which is
     * what the round crater disc of earlier eruptions left between a shield's lobes. A shield's lake lobed past the
     * square its summit was carved in was left without a rim there on the tall world's big shields, and the lake ran
     * down the flank; walled at the end of every eruption, one built that way holds after its next. Costs a look at
     * four neighbours a cell.
     */
    public static void sealMoltenEdges(ServerLevel level, long[] molten, BlockPos summit, int radius) {
        it.unimi.dsi.fastutil.longs.LongOpenHashSet cells = molten == null
                ? new it.unimi.dsi.fastutil.longs.LongOpenHashSet()
                : new it.unimi.dsi.fastutil.longs.LongOpenHashSet(molten);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                BlockPos p = summit.offset(dx, 0, dz);
                FluidState fs = level.getFluidState(p);
                if (fs.is(net.minecraft.tags.FluidTags.LAVA) && fs.isSource()) cells.add(p.asLong());
            }
        }
        if (cells.isEmpty()) return;
        BlockPos.MutableBlockPos n = new BlockPos.MutableBlockPos();
        for (long key : cells.toLongArray()) {
            BlockPos p = BlockPos.of(key);
            if (!level.getFluidState(p).is(net.minecraft.tags.FluidTags.LAVA)) continue;
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                n.setWithOffset(p, d);
                if (cells.contains(n.asLong())) continue;
                BlockState s = level.getBlockState(n);
                if (s.is(Blocks.BEDROCK) || com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(s)) continue;
                FluidState fs = s.getFluidState();
                boolean runningOut = fs.is(net.minecraft.tags.FluidTags.LAVA) && !fs.isSource();
                if (s.isAir() || com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isVegetation(s) || runningOut) {
                    level.setBlock(n, TfcCompat.translate(level, n, Blocks.BASALT.defaultBlockState()), 3);
                }
            }
        }
    }
}
