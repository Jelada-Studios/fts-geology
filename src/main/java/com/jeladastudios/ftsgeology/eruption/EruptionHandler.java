// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.eruption;

import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;

import com.jeladastudios.ftsgeology.blockentity.GeyserCoreBlockEntity;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.Tags;

/**
 * The physical side effects of a geyser eruption, as stateless helpers; {@link GeyserCoreBlockEntity}
 * owns the state. Every effect takes the live vent mouth, re-traced each second by
 * {@link VentPathfinder}, so effects follow wherever the water is currently getting out.
 */
public final class EruptionHandler {

    private EruptionHandler() {}


    /** Ceiling on the upward velocity any geyser gives an entity per tick, so overlapping vents cannot launch it. */
    private static final double MAX_UPDRAFT = PlugRules.MAX_LIVING_SPEED;


    // === Vent geometry ======================================================

    private static boolean isSoftRock(BlockState s) {
        return s.is(Blocks.GRAVEL) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.COBBLED_DEEPSLATE);
    }

    // === HEATING / PRESSURIZING visuals =====================================

    /** Cosy steam smoke leaking from the vent mouth. Intensity scales 0..1. */
    public static void emitSteamWisps(ServerLevel level, BlockPos mouth, float intensity) {
        int count = Math.max(1, Math.round(4 * intensity));
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                mouth.getX() + 0.5, mouth.getY() + 1.0, mouth.getZ() + 0.5, count,
                0.25, 0.1, 0.25, 0.02);
    }

    /**
     * Pre-eruption "fumarole" hazard. While the chamber is pressurising, superheated steam seeps
     * from the vent mouth; entities lingering in the escape zone are scalded and shoved. Damage
     * scales with how close pressure sits to the eruption threshold.
     */
    public static void tickFumaroleHazard(ServerLevel level, BlockPos mouth, GeyserCoreBlockEntity be, boolean open) {
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                mouth.getX() + 0.5, mouth.getY() + 1.05, mouth.getZ() + 0.5, 3, 0.18, 0.02, 0.18, 0.03);
        level.sendParticles(ParticleTypes.CLOUD,
                mouth.getX() + 0.5, mouth.getY() + 1.2, mouth.getZ() + 0.5, 2, 0.1, 0.1, 0.1, 0.02);

        double ratio = be.getPressure() / GeyserConfig.PRESSURE_ERUPTION_THRESHOLD.get();
        float dmg = (float) Mth.clamp(ratio * 3.0, 1.0, 4.0);

        AABB scaldZone = new AABB(mouth.above()).inflate(0.35, 0.75, 0.35);
        for (Entity e : level.getEntities((Entity) null, scaldZone, EruptionHandler::isScaldable)) {
            if (open) SteamScald.hurt(level, (LivingEntity) e, dmg);
            Vec3 v = e.getDeltaMovement();
            e.setDeltaMovement(v.x, Math.max(v.y, 0) + 0.35, v.z);
            e.hurtMarked = true;
        }
    }

    private static boolean isScaldable(Entity e) {
        // A spectator is not there: steam neither scalds nor shoves one.
        return e instanceof LivingEntity && e.isAlive() && !e.fireImmune() && !e.isSpectator();
    }

    /**
     * Weak secondary fumaroles at the branch tips of the root-vent network. Puffs steam while the
     * system is hot; when {@code erupting} it also lightly scalds and nudges anything over a tip.
     */
    public static void tickBranchFumaroles(ServerLevel level, long[] tips, boolean erupting, boolean open) {
        for (long packed : tips) {
            BlockPos p = BlockPos.of(packed);
            level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
                    erupting ? 3 : 1, 0.12, 0.08, 0.12, 0.01);
            // A hot fumarole crusts its rim with sulfur over time - the acidic counterpart to the
            // travertine that alkaline geyser runoff lays down downstream.
            SulfurDeposits.depositAround(level, p);
            if (!erupting) continue;

            AABB zone = new AABB(p).inflate(0.2, 0.5, 0.2);
            for (Entity e : level.getEntities((Entity) null, zone, EruptionHandler::isScaldable)) {
                if (open) SteamScald.hurt(level, (LivingEntity) e, 1.0f);
                Vec3 v = e.getDeltaMovement();
                e.setDeltaMovement(v.x, Math.max(v.y, 0) + 0.2, v.z);
                e.hurtMarked = true;
            }
        }
    }

    /**
     * Cracks the solid rock cap directly above the mouth into gravel/cobbled deepslate as pressure
     * rises - the visible "the ground is about to give" cue on still-buried vents. Never edits at
     * or above the safety ceiling.
     */
    public static void erodeCrust(ServerLevel level, BlockPos mouth) {
        BlockPos capPos = mouth.above();
        if (capPos.getY() >= GeyserConfig.RETROGEN_MAX_Y.get()) return;
        BlockState cap = level.getBlockState(capPos);
        if (!cap.isSolidRender(level, capPos)) return;
        if (isPlayerPlaced(cap)) return;

        if (cap.is(Blocks.DEEPSLATE) || cap.is(Blocks.STONE)) {
            level.setBlock(capPos, TfcCompat.translate(level, capPos, Blocks.COBBLED_DEEPSLATE.defaultBlockState()), 3);
        } else if (isSoftRock(cap)) {
            level.setBlock(capPos, TfcCompat.translate(level, capPos, Blocks.GRAVEL.defaultBlockState()), 3);
        }
    }

    // === Eruption onset =====================================================

    /** Non-destructive blast at the mouth (knockback + sound only) for natural geysers. */
    public static void primaryBlast(ServerLevel level, BlockPos mouth, int magnitude) {
        double power = GeyserConfig.EXPLOSION_POWER.get() * (0.6 + magnitude / 12.0);
        level.explode(null, mouth.getX() + 0.5, mouth.getY() + 0.5, mouth.getZ() + 0.5,
                (float) power, Level.ExplosionInteraction.NONE);
    }

    /** Whoever stands near a spout open to the sky has seen a geyser erupt; a vent still boring or in a cave shows nothing. */
    /**
     * Whether the vent's water is out in the open: the cell over the mouth air or the geyser's own water, and nothing
     * standing over it -- not a vent that has broken into a cave on its way up.
     */
    public static boolean spoutsInOpen(ServerLevel level, BlockPos mouth) {
        if (VentPlug.hasCover(level, mouth)) return false;
        BlockState above = level.getBlockState(mouth.above());
        if (!above.isAir() && !above.getFluidState().is(FluidTags.WATER)) return false;
        return level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, mouth.getX(), mouth.getZ()) <= mouth.getY() + 3;
    }

    public static void awardSpoutSeen(ServerLevel level, BlockPos mouth) {
        // The top of the column is the mouth, or its water.
        if (level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, mouth.getX(), mouth.getZ()) > mouth.getY() + 1) return;
        com.jeladastudios.ftsgeology.advancement.GeologyTrigger.awardNear(level, mouth.getX(), mouth.getZ(), 48, "geyser");
    }

    /**
     * Block-breaking burst for an emergent (player-built) eruption - the "it blows its lid" payoff.
     * Punches a narrow vertical column <em>upward</em> through whatever is capping the vent (the
     * blocks on top), rather than detonating a big sphere. Breaks blocks directly so it works even
     * underwater (where a normal explosion is absorbed). Never breaks bedrock or fluids.
     */
    public static void destructiveBurst(ServerLevel level, BlockPos mouth, int magnitude) {
        int rad = Mth.clamp(GeyserConfig.EMERGENT_DESTROY_RADIUS.get(), 0, 3); // half-width of the throat
        int height = 3 + magnitude / 3;                                            // how far up it clears
        for (int dy = 0; dy <= height; dy++) {
            for (int dx = -rad; dx <= rad; dx++) {
                for (int dz = -rad; dz <= rad; dz++) {
                    BlockPos p = mouth.offset(dx, dy, dz);
                    BlockState s = level.getBlockState(p);
                    if (s.isAir() || s.is(Blocks.BEDROCK)) continue;
                    if (!s.getFluidState().isEmpty()) continue;   // leave water/lava; only clear solids
                    level.destroyBlock(p, false);                 // no drops; unaffected by water
                }
            }
        }
        level.explode(null, mouth.getX() + 0.5, mouth.getY() + 1.0, mouth.getZ() + 0.5,
                1.0F, Level.ExplosionInteraction.NONE);           // small pop for sound/knockback
    }

    /**
     * The violent first instant of an eruption. Flings any water already sitting at the mouth (a
     * pond the vent surfaced into), flashes some to steam, hurls nearby entities sharply upward
     * (a one-time ~30-40 block launch) and singes them. The {@link #tickJetField} burst decay
     * then takes over and it settles into the steady spout.
     */
    public static void onsetWaterBurst(ServerLevel level, BlockPos mouth, int magnitude) {
        double sizeScale = 0.7 + magnitude / 20.0;
        int radius = Mth.clamp(magnitude / 3, 2, 8);

        double launch = PlugRules.livingSpeed(magnitude, GeyserConfig.ONSET_LAUNCH_VELOCITY.get(), 1.0);
        AABB blastDome = new AABB(mouth).inflate(radius, radius + 2.0, radius);
        boolean open = SteamScald.enabled() && spoutsInOpen(level, mouth);
        for (Entity e : level.getEntities((Entity) null, blastDome, EruptionHandler::isScaldable)) {
            double dist = Math.sqrt(e.distanceToSqr(mouth.getX() + 0.5, mouth.getY() + 0.5, mouth.getZ() + 0.5));
            double falloff = Math.max(0.25, 1.0 - dist / (radius + 3.0));
            Vec3 v = e.getDeltaMovement();
            e.setDeltaMovement(v.x, Math.min(Math.max(v.y, launch * falloff), MAX_UPDRAFT), v.z);
            e.hurtMarked = true;
            e.fallDistance = 0;
            if (open) SteamScald.hurt(level, (LivingEntity) e, (float) (3.0 + magnitude * 0.2));
        }

        int scatter = (int) Math.round(GeyserConfig.ONSET_WATER_SCATTER.get() * sizeScale);
        int flung = 0;
        for (int attempt = 0; attempt < scatter * 3 && flung < scatter; attempt++) {
            int dx = level.random.nextInt(radius * 2 + 1) - radius;
            int dz = level.random.nextInt(radius * 2 + 1) - radius;
            int dy = level.random.nextInt(3);
            BlockPos p = mouth.offset(dx, dy, dz);
            if (level.getBlockState(p).getFluidState().is(FluidTags.WATER)) {
                level.setBlock(p, TfcCompat.translate(level, p, Blocks.AIR.defaultBlockState()), 2);
                level.sendParticles(ParticleTypes.SPLASH,
                        p.getX() + 0.5, p.getY() + 0.8, p.getZ() + 0.5, 10, 0.25, 0.35, 0.25, 0.25);
                level.sendParticles(ParticleTypes.CLOUD,
                        p.getX() + 0.5, p.getY() + 1.2, p.getZ() + 0.5, 4, 0.2, 0.2, 0.2, 0.05);
                flung++;
            }
        }

        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                mouth.getX() + 0.5, mouth.getY() + 3.0, mouth.getZ() + 0.5, 12, 0.15, 1.2, 0.15, 0.12);
        level.sendParticles(ParticleTypes.SPLASH,
                mouth.getX() + 0.5, mouth.getY() + 2.0, mouth.getZ() + 0.5, 12, 0.15, 1.0, 0.15, 0.15);
    }

    // === Per-tick jet field (ERUPTING) ======================================

    /**
     * The "jet effect": each tick, impose an updraft on entities in the vent column below the
     * mouth and keep the mouth cell water-filled so surface fluid can't drain back mid-eruption.
     */
    public static void tickJetField(ServerLevel level, BlockPos core, BlockPos mouth, GeyserCoreBlockEntity be) {
        int cls = GeyserClass.of(be.getMagnitude());
        double sizeScale = 0.7 + be.getMagnitude() / 20.0;
        double decay = Math.exp(-be.getEruptionTicks() / (double) GeyserConfig.JET_BURST_DECAY_TICKS.get());
        double sustained = GeyserConfig.JET_UPWARD_VELOCITY.get() * sizeScale;
        double burst = GeyserConfig.JET_BURST_VELOCITY.get() * sizeScale * decay;
        // A small one lifts lightly, an Old Faithful pushes hard and over a wider column.
        double vy = Math.min((sustained + burst) * GeyserClass.liftScale(cls), MAX_UPDRAFT);

        // The updraft runs the whole shaft, capped per tick, so anything dropped in rides up to the mouth.
        double bottom = core.getY();
        AABB column = new AABB(
                mouth.getX(), bottom, mouth.getZ(),
                mouth.getX() + 1.0, mouth.getY() + 2.0, mouth.getZ() + 1.0
        ).inflate(GeyserClass.liftRadius(cls), 0.0, GeyserClass.liftRadius(cls));

        for (Entity e : level.getEntities((Entity) null, column, ent -> !ent.isSpectator())) {
            Vec3 v = e.getDeltaMovement();
            // Cap the imposed updraft so overlapping vents can't compound into a mega-launch.
            e.setDeltaMovement(v.x * 0.9, Math.min(Math.max(v.y, vy), MAX_UPDRAFT), v.z * 0.9);
            e.hurtMarked = true;
            e.fallDistance = 0;
        }

        // The mouth source is placed once a second; the flowing runoff sheet is re-laid every tick.
        refreshRunoff(level, mouth);
        // The column itself is the clients' to draw, from the core's heartbeat (GeyserPacket): eight particle packets
        // a tick to every player within thirty-two blocks it was, and seen from no further.
    }

    /** One query covers the hot core and its falling ring, or the shorter steam column. */
    public static void scaldColumn(ServerLevel level, BlockPos mouth, int cls, int height,
                                   boolean steam, double remaining) {
        double x = mouth.getX() + 0.5, y = mouth.getY() + 1.0, z = mouth.getZ() + 0.5;
        double radius = steam ? GeyserClass.scaldCoreRadius(cls) : GeyserClass.scaldRadius(cls);
        double top = steam ? GeyserClass.steamScaldHeight(height) : Math.max(height, 3);
        AABB zone = new AABB(x - radius, y, z - radius, x + radius, y + top, z + radius);
        for (LivingEntity entity : level.getEntitiesOfClass(LivingEntity.class, zone, SteamScald::canHurt)) {
            double distance = Math.hypot(entity.getX() - x, entity.getZ() - z);
            float damage = GeyserClass.scaldDamage(cls, distance, Math.max(0, entity.getY() - y),
                    height, steam, remaining);
            SteamScald.hurt(level, entity, damage);
        }
    }

    /**
     * Ejects a real water source block at the mouth so surface mods (Flowing Fluids / Water
     * Erosion) get genuine fluid. Only ever fills air, so it never overwrites terrain or builds.
     */
    public static void ventEruption(ServerLevel level, BlockPos mouth, LongOpenHashSet spilled) {
        // Fill the mouth, and once in vanilla lay a small patch of sources on the ground around it, each
        // recorded in spilled so the eruption can take it back and no infinite pool is left.
        if (level.getBlockState(mouth).isAir()) {
            level.setBlock(mouth, TfcCompat.translate(level, mouth, Blocks.WATER.defaultBlockState()), 3);
            level.scheduleTick(mouth, Fluids.WATER, 5);
        }

        // Vanilla only, and only on the first second; finite-water mods get the mouth alone.
        if (hasFiniteWater() || spilled == null || !spilled.isEmpty()) return;
        if (!level.getBlockState(mouth.above()).isAir()) return;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                int cx = mouth.getX() + dx, cz = mouth.getZ() + dz;
                int cy = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, cx, cz);
                // Downhill only: never on a rim as high as the mouth, where water laid would close over it.
                if (cy > mouth.getY() || cy < mouth.getY() - 24) continue;
                BlockPos p = new BlockPos(cx, cy, cz);
                BlockState below = level.getBlockState(p.below());
                if (!level.getBlockState(p).isAir()) continue;
                if (below.isAir() || !below.getFluidState().isEmpty()) continue;
                level.setBlock(p, TfcCompat.translate(level, p, Blocks.WATER.defaultBlockState()), 3);
                spilled.add(p.asLong());
            }
        }
    }

    /** True when a mod that gives water real physics (Flowing Fluids) is installed. Resolved once. */
    private static Boolean finiteWater;

    public static boolean hasFiniteWater() {
        if (finiteWater == null) {
            finiteWater = net.minecraftforge.fml.ModList.get().isLoaded("flowing_fluids");
        }
        return finiteWater;
    }

    /**
     * Keeps a sheet of flowing water around the vent while it spouts. Flowing, not sources: two sources
     * side by side make vanilla water infinite, and the geyser would never stop running.
     */
    public static void refreshRunoff(ServerLevel level, BlockPos mouth) {
        // With finite water the pool is that mod's to move.
        if (hasFiniteWater()) return;

        // Only once the vent is open at the surface, or water would stand in a column.
        if (!level.getBlockState(mouth.above()).isAir()) return;

        BlockState flowing = Blocks.WATER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 1);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                int cx = mouth.getX() + dx, cz = mouth.getZ() + dz;
                int cy = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, cx, cz);
                if (cy > mouth.getY() || cy < mouth.getY() - 24) continue; // downhill only, never on a rim at the mouth's level
                BlockPos p = new BlockPos(cx, cy, cz);
                BlockState at = level.getBlockState(p);
                // Never touch standing water that was already there.
                if (!at.isAir() && !(at.is(Blocks.WATER) && !at.getFluidState().isSource())) continue;
                BlockState below = level.getBlockState(p.below());
                if (below.isAir() || !below.getFluidState().isEmpty()) continue;
                level.setBlock(p, TfcCompat.translate(level, p, flowing), 2);
            }
        }
    }

    // === Eruption teardown ==================================================

    /**
     * Takes back the water the eruption put down, so the geyser stops flowing when it stops: only cells
     * this eruption filled, plus water vanilla promoted between two of them.
     */
    public static void removeJetField(ServerLevel level, BlockPos mouth, LongOpenHashSet spilled) {
        if (level.getBlockState(mouth).getFluidState().is(FluidTags.WATER)) {
            level.setBlock(mouth, TfcCompat.translate(level, mouth, Blocks.AIR.defaultBlockState()), 3);
        }
        if (spilled == null) return;
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (long key : spilled) {
            int bx = BlockPos.getX(key), by = BlockPos.getY(key), bz = BlockPos.getZ(key);
            // Take the cell back, and any neighbour vanilla promoted to a source between two of ours.
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    m.set(bx + dx, by, bz + dz);
                    if (!com.jeladastudios.ftsgeology.util.Loaded.at(level, m)) continue;
                    boolean ours = dx == 0 && dz == 0;
                    if (!ours && !spilled.contains(m.asLong()) && !isPromoted(level, m, spilled)) continue;
                    if (level.getBlockState(m).is(Blocks.WATER)) {
                        level.setBlock(m.immutable(), TfcCompat.translate(level, m.immutable(), Blocks.AIR.defaultBlockState()), 3);
                    }
                }
            }
        }
        spilled.clear();
    }

    /** A water cell touching two cells this eruption filled is water this eruption is answerable for. */
    private static boolean isPromoted(ServerLevel level, BlockPos p, LongOpenHashSet spilled) {
        if (!level.getBlockState(p).is(Blocks.WATER)) return false;
        int touching = 0;
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (spilled.contains(p.relative(d).asLong())) touching++;
        }
        return touching >= 2;
    }

    // === RECHARGING =========================================================

    /** Pulls a fraction of surface water at the mouth down into the vent to cool the chamber. */
    public static void drawSurfaceWaterIn(ServerLevel level, BlockPos mouth, double intakeFraction) {
        boolean surfaceHasWater = level.getBlockState(mouth.above()).getFluidState().is(FluidTags.WATER);
        if (surfaceHasWater && level.random.nextDouble() < intakeFraction) {
            if (level.getBlockState(mouth).isAir()) {
                level.setBlock(mouth, TfcCompat.translate(level, mouth, Blocks.WATER.defaultBlockState()), 3);
            }
        }
    }

    // === Sinter chimney / cave sealing ======================================

    /** Takes any tree off the top of a vent, which the chimney rim would otherwise leave balanced over the mouth. */
    public static void clearVentCanopy(ServerLevel level, BlockPos mouth) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 12; dy++) {
                    BlockPos p = mouth.offset(dx, dy, dz);
                    BlockState s = level.getBlockState(p);
                    if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES)
                            || s.is(Blocks.MANGROVE_ROOTS)) {
                        level.setBlock(p, TfcCompat.translate(level, p, Blocks.AIR.defaultBlockState()), 2);
                    }
                }
            }
        }
    }

    /**
     * Walls the sides of the vent mouth, and a few blocks below it, with sinter where they are open,
     * water or soft rock: a breakout into a cave is boxed in and forced upward, and a climbing vent grows
     * a continuous sinter tube. The top stays open.
     */
    public static void buildChimneyRim(ServerLevel level, BlockPos mouth) {
        clearVentCanopy(level, mouth);
        for (int dy = 0; dy <= CHIMNEY_WALL_SPAN; dy++) {
            BlockPos ring = mouth.below(dy);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos p = ring.relative(d);
                BlockState s = level.getBlockState(p);
                if (isPlayerPlaced(s)) continue;             // never wall over a build
                if (s.is(Blocks.BEDROCK)) continue;
                boolean fillable = s.isAir()
                        || s.getFluidState().is(FluidTags.WATER)
                        || isSoftRock(s);
                if (fillable) {
                    level.setBlock(p, TfcCompat.translate(level, p, ModBlocks.SINTER.get().defaultBlockState()), 3);
                }
            }
        }
    }

    /** How far below the mouth {@link #buildChimneyRim} also walls, to keep the tube continuous. */
    private static final int CHIMNEY_WALL_SPAN = 4;

    // === Mineral cone (F) ===================================================
    // The cone round the mouth is GeyserCone's: laid at generation, grown at the end of each eruption.

    // === Travertine / sinter runoff (F) =====================================

    /**
     * Precipitates sinter at the edges of the runoff pools around the mouth,
     * building sinter terraces over long eruptions.
     *
     * <p><b>Water Erosion compatibility:</b> deposits happen only under settled <em>source</em>
     * water at the rim, never the fast flowing channel that Water Erosion carves -- and sinter
     * isn't in that mod's erodable set, so the two never fight.</p>
     */
    public static void depositSinterRunoff(ServerLevel level, BlockPos mouth, int magnitude) {
        if (!GeyserConfig.TRAVERTINE_ENABLED.get()) return;
        int radius = Mth.clamp(magnitude / 2, 3, 12);
        double chance = GeyserConfig.TRAVERTINE_DEPOSIT_CHANCE.get();

        int dx = level.random.nextInt(radius * 2 + 1) - radius;
        int dz = level.random.nextInt(radius * 2 + 1) - radius;
        if (dx == 0 && dz == 0) return;

        for (int dy = 1; dy >= -2; dy--) {
            BlockPos p = mouth.offset(dx, dy, dz);
            FluidState fs = level.getBlockState(p).getFluidState();
            if (!(fs.is(FluidTags.WATER) && fs.isSource())) continue;
            BlockPos ground = p.below();
            BlockState g = level.getBlockState(ground);
            // Calcite and tuff are what older eruptions laid: they stay.
            if (g.is(ModBlocks.SINTER.get()) || g.is(Blocks.CALCITE) || g.is(Blocks.TUFF)) return;
            if (g.isAir() || !isNaturalTerrain(g)) return;
            if (level.random.nextDouble() < chance) {
                level.setBlock(ground, TfcCompat.translate(level, ground, ModBlocks.SINTER.get().defaultBlockState()), 3);
            }
            return;
        }
    }

    // === Block classification ===============================================

    /**
     * Wide "untouched world, not a build?" check for surface terrain / a full-height column.
     * Accepts all naturally-generated terrain - vanilla and modded - via {@link #isNaturalMatrix}.
     * Anything else (planks, glass, concrete, bricks, logs, etc.) is treated as a build.
     */
    public static boolean isNaturalTerrain(BlockState s) {
        return isNaturalMatrix(s);
    }

    // === Build-protection heuristic =========================================

    /**
     * Did a player place this? The inverse of {@link #isNaturalMatrix}: natural rock, soil, sand, fluid,
     * vegetation and trees, vanilla or modded by tag, never count as a build.
     */
    public static boolean isPlayerPlaced(BlockState s) {
        if (s.isAir()) return false;
        return !isNaturalMatrix(s);
    }

    /**
     * Oil sandstone is a raw deposit, and the server thread takes it as one. Generation goes on seeing what it always
     * saw, a block its caves and lava tubes stop at, or chunks made now would not meet chunks made before. A quake's
     * plan is the one part of the running world off that thread, and asks for the block by name.
     */
    private static boolean naturalOilSand(BlockState s) {
        if (!s.is(ModBlocks.OIL_SANDSTONE.get())) return false;
        net.minecraft.server.MinecraftServer server = net.minecraftforge.server.ServerLifecycleHooks.getCurrentServer();
        return server != null && server.isSameThread();
    }

    /**
     * Whether a block is something people make and build with -- stairs, slabs, walls, doors, glass, planks, wool,
     * bricks and dressed stone, metal blocks -- told by what it is, not by where it stands. The test for what a quake
     * may shake down or bring down with a building: a block nobody here recognises, a modded rock the world laid down,
     * is ground and stays. {@link #isPlayerPlaced} answers the other way, for what an eruption must not wall over.
     */
    public static boolean isWorked(BlockState s) {
        // Water itself is not made; a trapdoor or a slab under water still is.
        if (s.isAir() || s.getBlock() instanceof net.minecraft.world.level.block.LiquidBlock) return false;
        // A geyser's own sinter steps are slabs the ground laid, not a builder.
        if (com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps.isGround(s) || s.is(ModBlocks.GEYSER_NOZZLE.get())) return false;
        // Moss grows over a wood's floor and its logs (FOREST_FLOOR), as in a lush cave: a carpet in name only.
        if (s.is(Blocks.MOSS_CARPET)) return false;
        Block b = s.getBlock();
        if (b instanceof net.minecraft.world.level.block.StairBlock || b instanceof net.minecraft.world.level.block.SlabBlock
                || b instanceof net.minecraft.world.level.block.WallBlock || b instanceof net.minecraft.world.level.block.FenceBlock
                || b instanceof net.minecraft.world.level.block.FenceGateBlock || b instanceof net.minecraft.world.level.block.DoorBlock
                || b instanceof net.minecraft.world.level.block.TrapDoorBlock || b instanceof net.minecraft.world.level.block.IronBarsBlock
                || b instanceof net.minecraft.world.level.block.BedBlock || b instanceof net.minecraft.world.level.block.CarpetBlock
                || b instanceof net.minecraft.world.level.block.LadderBlock) {
            return true;
        }
        if (s.is(BlockTags.PLANKS) || s.is(BlockTags.WOOL) || s.is(Tags.Blocks.GLASS) || s.is(Tags.Blocks.GLASS_PANES)
                || s.is(Tags.Blocks.STORAGE_BLOCKS) || s.is(Blocks.HAY_BLOCK) || s.is(Blocks.BOOKSHELF)
                || s.is(Blocks.MUD_BRICKS) || s.is(Blocks.PACKED_MUD) || s.is(Tags.Blocks.CHESTS)) {
            return true;
        }
        if (s.is(BUILT)) return true;
        net.minecraft.resources.ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b);
        // A building mod's blocks are all made: its stone carved into patterns is named like the stone it came from.
        if (buildingMod(id.getNamespace())) return true;
        String path = id.getPath();
        // Smooth basalt is the lining of a geode and a volcano's own rock.
        if (path.equals("smooth_basalt")) return false;
        for (String mark : WORKED_MARKS) if (path.contains(mark)) return true;
        return false;
    }

    /**
     * Whether a block is plainly no ground, whatever it is called: one that holds contents or works (a block entity),
     * or one that does not fill its space (a hook, a cable, a lamp) -- unless it is something the world lays down. Read
     * as ground, a machine at the top of a column was lifted by a quake as the column's surface and left behind as well:
     * two of it, the new one empty.
     */
    public static boolean isFixture(BlockState s, net.minecraft.world.level.BlockGetter level, BlockPos pos) {
        if (s.isAir() || isNaturalMatrix(s)) return false;
        return s.hasBlockEntity() || !s.isCollisionShapeFullBlock(level, pos);
    }

    /** Single blocks a pack names as made things, for what the building mods' list does not reach. */
    public static final net.minecraft.tags.TagKey<Block> BUILT = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.BLOCK, new net.minecraft.resources.ResourceLocation(com.jeladastudios.ftsgeology.GeysersMod.MODID, "built"));

    private static volatile java.util.List<? extends String> buildingModsRead;
    private static volatile java.util.Set<String> buildingMods = java.util.Set.of();
    private static volatile String[] buildingPrefixes = new String[0];

    /** Whether every block of a mod is a made thing ({@code buildingMods}). Before the config is read, none. */
    static boolean buildingMod(String namespace) {
        java.util.List<? extends String> list;
        try {
            list = GeyserConfig.BUILDING_MODS.get();
        } catch (IllegalStateException notYet) {
            return false;
        }
        if (list != buildingModsRead) {
            java.util.Set<String> mods = new java.util.HashSet<>();
            java.util.List<String> prefixes = new java.util.ArrayList<>();
            for (String m : list) {
                if (m.endsWith("*")) prefixes.add(m.substring(0, m.length() - 1));
                else mods.add(m);
            }
            buildingMods = mods;
            buildingPrefixes = prefixes.toArray(new String[0]);
            buildingModsRead = list;
        }
        if (buildingMods.contains(namespace)) return true;
        for (String p : buildingPrefixes) if (namespace.startsWith(p)) return true;
        return false;
    }

    /**
     * For a placed or growing geyser, packed mud can be the ground of a cone or its flat when it
     * tops the column, lies on natural material and has no build next to it or just above it.
     * Leave it alone if some of that ground is in a chunk that has yet to load.
     */
    public static boolean isGeyserGroundProtected(ServerLevel level, BlockPos pos, BlockState state,
                                                  boolean allowPackedMud) {
        if (!allowPackedMud || !state.is(Blocks.PACKED_MUD)) return isPlayerPlaced(state);
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        if (!com.jeladastudios.ftsgeology.util.Loaded.near(level, x, z, 1)) return true;
        if (level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z) != y + 1
                || !isNaturalTerrain(level.getBlockState(pos.below()))) return true;

        BlockPos.MutableBlockPos neighbour = new BlockPos.MutableBlockPos();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 0; dy <= 1; dy++) {
                    BlockState nearby = level.getBlockState(neighbour.set(x + dx, y + dy, z + dz));
                    if (nearby.hasBlockEntity() || (!nearby.is(Blocks.PACKED_MUD) && isPlayerPlaced(nearby))) return true;
                }
            }
        }
        return false;
    }

    /** Words in a block's name that say it was made: bricks and tiles, dressed, cut and polished stone, concrete. */
    private static final String[] WORKED_MARKS = {"brick", "tile", "polished", "smooth_", "cut_", "chiseled", "planks",
            "concrete", "glazed", "stripped_", "lamp", "lantern", "pillar", "carved_", "_glass", "shingle", "plaster"};

    /**
     * Active vents can bore through untagged mod ores as well as ordinary terrain. Keep this
     * extra name rule here so the shared terrain classifier still serves worldgen unchanged.
     */
    static boolean isNaturalForVent(BlockState s) {
        if (s.hasBlockEntity()) return false;
        if (isNaturalTerrain(s)) return true;
        net.minecraft.resources.ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock());
        return modOreByName(id.getNamespace(), id.getPath());
    }

    /** Recognises raw ore names from any namespace, excluding worked forms. */
    static boolean modOreByName(String namespace, String path) {
        for (String mark : WORKED_MARKS) if (path.contains(mark)) return false;
        if (path.contains("slab") || path.contains("stairs") || path.contains("wall")) return false;
        return path.startsWith("resource_") || path.contains("_ore_") || path.endsWith("_ore");
    }

    /**
     * Rock other mods lay down in the ground that no tag here names: rock salt, rough gem stone, raw ore. By name,
     * and never a worked form of it -- rock salt bricks and polished rock salt are builds.
     */
    private static boolean naturalByName(BlockState s) {
        net.minecraft.resources.ResourceLocation id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock());
        String path = id.getPath();
        for (String mark : WORKED_MARKS) if (path.contains(mark)) return false;
        if (path.contains("slab") || path.contains("stairs") || path.contains("wall")) return false;
        return path.endsWith("_ore") || path.startsWith("raw_") || path.startsWith("rough_") || path.startsWith("rock_salt")
                || path.endsWith("_cluster") || path.endsWith("_bud") || path.startsWith("budding_")
                || id.getNamespace().equals("spelunkery") && (path.equals("salt") || path.equals("saltpeter")
                        || path.equals("cinnabar_block") || path.equals("sulfur") || path.equals("nephrite"));
    }

    /**
     * The broad recognizer for naturally-generated world material (vanilla + modded). Leans on
     * tag families so modded stones/soils that opt in are covered, plus explicit vanilla blocks
     * that aren't reliably tagged. Any fluid (source or flowing) counts as natural.
     */
    private static boolean isNaturalMatrix(BlockState s) {
        if (s.isAir()) return true;
        if (!s.getFluidState().isEmpty()) return true; // any water/lava, source or flowing
        // Ground cover is landscape, not a build.
        if (com.jeladastudios.ftsgeology.worldgen.TerrainProbe.isVegetation(s)) return true;
        if (TfcCompat.isGround(s)) return true;
        // Dynamic Trees' rooted soil is the ground its tree stands in. Read as a build, every tree's column stood
        // still in a rift's subsidence and rose not at all in an uplift: a forest on pillars of its own soil.
        if (com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isRooty(s)) return true;
        // So is the rest of such a tree: a thick trunk's shell and the roots along the ground carry no tree tag.
        if (com.jeladastudios.ftsgeology.compat.DynamicTreesFelling.isTreeBlock(s)) return true;
        // Trees are landscape too, or quakes leave forests hanging; a log cabin counts as terrain as a result.
        if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.is(BlockTags.WART_BLOCKS)
                || s.is(Blocks.MANGROVE_ROOTS) || s.is(Blocks.MUSHROOM_STEM)
                || s.is(Blocks.BROWN_MUSHROOM_BLOCK) || s.is(Blocks.RED_MUSHROOM_BLOCK)) {
            return true;
        }
        // The mod's own raw deposits and rocks are landscape. Machinery (cores, chambers, igniters) and
        // worked forms (polished, slabs, stairs) are not. A new raw block must be added here, or quakes
        // and eruptions will treat it as a build.
        if (naturalOilSand(s)) return true;
        if (s.is(ModBlocks.HOT_SPRING.get())
                || s.is(ModBlocks.SINTER.get())
                || s.is(ModBlocks.SINTER_CRUST.get())
                || com.jeladastudios.ftsgeology.worldgen.relief.LiftedSteps.isGround(s)
                || s.is(ModBlocks.GEYSER_NOZZLE.get())
                || s.is(ModBlocks.TRAVERTINE_RIM.get())
                || s.is(ModBlocks.SALT_CRUST.get())
                || s.is(ModBlocks.MUD_POT.get())
                || s.is(ModBlocks.STEAM_VENT.get())
                || s.is(ModBlocks.VOLCANIC_ASH.get())
                || s.is(ModBlocks.NATIVE_SULFUR.get())
                || s.is(ModBlocks.COOLING_LAVA_CRUST.get())
                || s.is(ModBlocks.BASALT_LAYER.get())
                || s.is(ModBlocks.MICROBIAL_MAT_ORANGE.get())
                || s.is(ModBlocks.MICROBIAL_MAT_YELLOW.get())
                || s.is(ModBlocks.MICROBIAL_MAT_BROWN.get())
                || s.is(ModBlocks.MICROBIAL_MAT_GREEN.get())) {
            return true;
        }
        // The rock family and the ores that go with it: raw stone the world is made of.
        if (s.is(ModBlocks.TRAVERTINE.get()) || s.is(ModBlocks.RHYOLITE.get())
                || s.is(ModBlocks.GABBRO.get()) || s.is(ModBlocks.PERIDOTITE.get())
                || s.is(ModBlocks.SERPENTINITE.get()) || s.is(ModBlocks.SCHIST.get())
                || s.is(ModBlocks.GNEISS.get()) || s.is(ModBlocks.SLATE.get())
                || s.is(ModBlocks.MARBLE.get()) || s.is(ModBlocks.QUARTZITE.get())
                || s.is(ModBlocks.SHALE.get()) || s.is(ModBlocks.CHERT.get())
                || s.is(ModBlocks.PYRITE.get()) || s.is(ModBlocks.CHALCOPYRITE.get())
                || s.is(ModBlocks.MALACHITE.get()) || s.is(ModBlocks.AZURITE.get())
                || s.is(ModBlocks.QUARTZ_VEIN.get()) || s.is(ModBlocks.CINNABAR.get())
                || s.is(ModBlocks.GALENA.get())
                || com.jeladastudios.ftsgeology.worldgen.OreBodyBlocks.is(s)) {
            return true;
        }
        if (s.is(BlockTags.BASE_STONE_OVERWORLD)      // stone, granite, diorite, andesite, tuff, deepslate (+modded)
                || s.is(BlockTags.BASE_STONE_NETHER)  // netherrack, basalt, blackstone (+modded)
                || s.is(BlockTags.DIRT)
                || s.is(com.jeladastudios.ftsgeology.hydrology.SoilBlocks.NATURAL_GROUND) // worn paths, sand layers
                || s.is(BlockTags.SAND)
                || s.is(BlockTags.SNOW)
                || s.is(BlockTags.ICE)
                || s.is(BlockTags.TERRACOTTA)         // badlands
                || s.is(BlockTags.STONE_ORE_REPLACEABLES)
                || s.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)
                || s.is(Tags.Blocks.STONE)            // Forge stone tag (broad modded coverage)
                || s.is(Tags.Blocks.COBBLESTONE)      // the boulders of an old-growth taiga
                || s.is(Tags.Blocks.GRAVEL)
                || s.is(Tags.Blocks.SAND)
                || s.is(Tags.Blocks.SANDSTONE)
                || s.is(Tags.Blocks.NETHERRACK)
                || s.is(Tags.Blocks.ORES)
                || s.is(BlockTags.NYLIUM)
                || s.is(BlockTags.MOSS_REPLACEABLE)   // moss, and the soils and stones mods add to it
                || s.is(BlockTags.LUSH_GROUND_REPLACEABLE)
                || s.is(BlockTags.AZALEA_ROOT_REPLACEABLE)) {
            return true;
        }
        if (naturalByName(s)) return true;
        // Common vanilla naturals that aren't reliably inside the tag families above.
        return s.is(Blocks.GRAVEL) || s.is(Blocks.CLAY) || s.is(Blocks.MUD)
                || s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.DIRT_PATH) || s.is(Blocks.ROOTED_DIRT)
                || s.is(Blocks.MYCELIUM)
                || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE)
                || s.is(Blocks.CALCITE) || s.is(Blocks.TUFF) || s.is(Blocks.COBBLED_DEEPSLATE)
                || s.is(Blocks.COBBLESTONE) || s.is(Blocks.MOSSY_COBBLESTONE)
                || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.OBSIDIAN)
                || s.is(Blocks.BLACKSTONE) || s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT)
                || s.is(Blocks.DRIPSTONE_BLOCK) || s.is(Blocks.POINTED_DRIPSTONE)
                || s.is(Blocks.AMETHYST_BLOCK) || s.is(Blocks.BUDDING_AMETHYST) || s.is(Blocks.AMETHYST_CLUSTER)
                || s.is(Blocks.LARGE_AMETHYST_BUD) || s.is(Blocks.MEDIUM_AMETHYST_BUD) || s.is(Blocks.SMALL_AMETHYST_BUD)
                || s.is(Blocks.MUDDY_MANGROVE_ROOTS) || s.is(Blocks.BONE_BLOCK)
                || s.is(Blocks.SCULK) || s.is(Blocks.SCULK_VEIN) || s.is(Blocks.SCULK_CATALYST)
                || s.is(Blocks.POWDER_SNOW) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.BLUE_ICE);
    }
}
