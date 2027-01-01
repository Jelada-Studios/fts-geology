// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.util.SiteDice;
import com.jeladastudios.ftsgeology.compat.tfc.TfcCompat;

import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.eruption.EruptionHandler;
import com.jeladastudios.ftsgeology.worldgen.SurfaceFeatures;
import com.jeladastudios.ftsgeology.worldgen.HotSpringSites;
import com.jeladastudios.ftsgeology.worldgen.TerrainProbe;
import com.jeladastudios.ftsgeology.worldgen.relief.StepClear;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.LevelAccessor;
import static com.jeladastudios.ftsgeology.volcano.VolcanoBuilder.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoPlan.*;
import static com.jeladastudios.ftsgeology.volcano.VolcanoEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.CalderaEdifice.*;
import static com.jeladastudios.ftsgeology.volcano.ApronEdifice.*;

/** Finishes a volcano: summit, core, conduit, flank vents, chimneys and the lava containment sweep. */
public final class VolcanoSummit {

    private VolcanoSummit() {}

    // === Summits ============================================================

    static void buildSummit(ServerLevel level, Ctx c) {
        switch (c.type.summitStyle()) {
            case LAVA_LAKE -> carveLavaLake(level, c);
            case COLLAPSE_FLOOR -> seatCalderaVent(level, c);
            case FISSURE_PONDS -> carveFissureLine(level, c);
        }
        seatFallbackVent(level, c);
    }

    /**
     * Queues a volcano's summit. A funnel pit is carved a row of one layer per step: carved in one step,
     * a big stratocone's took 64 ms of a single tick.
     */
    static void addSummit(VolcanoJob job, Ctx c) {
        // A lost flank's amphitheatre has no funnel: its vent is seated in its dome, or on its floor (SECTOR_COLLAPSE).
        if (c.breach != null) {
            job.add(lvl -> SectorCollapse.seatVent(lvl, c));
            return;
        }
        if (c.type.summitStyle() != VolcanoType.SummitStyle.FUNNEL_PIT) {
            job.add(lvl -> buildSummit(lvl, c));
            return;
        }
        if (CraterShape.applies(c)) {
            // A piece of a row at a time, all its depth at once: the pit's walls are no rings (CraterShape).
            int across = CraterShape.reach(c);
            for (int dx = -across; dx <= across; dx++) {
                for (int from = -across; from <= across; from += CARVE_PIECE) {
                    final int row = dx, dz = from;
                    job.add(lvl -> CraterShape.carve(lvl, c, row, dz, Math.min(across, dz + CARVE_PIECE - 1)));
                }
            }
            job.add(lvl -> {
                c.vent = new BlockPos(c.x, c.summitY - funnelDepth(c), c.z);
                c.coreCraterR = funnelPoolR(c);
            });
            return;
        }
        int reach = (int) Math.ceil(c.craterR * 1.18) + 2;
        for (int d = 0; d <= funnelDepth(c); d++) {
            for (int dx = -reach; dx <= reach; dx++) {
                final int layer = d, row = dx;
                job.add(lvl -> carveFunnelRow(lvl, c, layer, row));
            }
        }
        job.add(lvl -> {
            seatFunnelLake(lvl, c);
            seatFallbackVent(lvl, c);
        });
    }

    /** Columns of a shaped crater cut in one step of the job. */
    private static final int CARVE_PIECE = 12;

    /** Nothing seated: fall back to the axis so the volcano still gets a working core. */
    static void seatFallbackVent(ServerLevel level, Ctx c) {
        if (c.vent != null) return;
        int g = StepClear.bareY(level, c.x, c.z);
        c.vent = new BlockPos(c.x, g == Integer.MIN_VALUE ? c.summitY : g, c.z);
    }


    /** A lake about half the crater across, so it reads as a lake from above. */
    static int funnelPoolR(Ctx c) {
        return Math.max(2, (int) Math.round(c.craterR * 0.55));
    }

    /**
     * How many blocks the funnel steps down. A large crater in the tall world is thirty blocks across its radius; seven
     * steps down that spread its wall over rings four blocks apart, a thin line of black rock round each flat terrace,
     * which under snow read as rings hung over the mountain. It is as deep as the crater is wide, up to seven blocks at
     * the normal world's layout and further in a wider one.
     */
    static int funnelDepth(Ctx c) {
        return Mth.clamp(c.craterR + 1, 3, (int) Math.round(7 * Math.max(1.0, c.scale)));
    }

    /** One row of one layer of the funnel, {@code d} blocks below the summit. */
    static void carveFunnelRow(ServerLevel level, Ctx c, int d, int dx) {
        int depth = funnelDepth(c);
        int y = c.summitY - d;
        // Never narrower than the lake it has to hold: a funnel with a floor, not a spike.
        double r = Math.max(funnelPoolR(c) + 1.0, c.craterR * (1.0 - d / (double) (depth + 1)));
        int reach = (int) Math.ceil(r * 1.18) + 1;
        if (Math.abs(dx) > reach) return;
        for (int dz = -reach; dz <= reach; dz++) {
            double dist = Math.sqrt(dx * dx + dz * dz);
            double ang = Math.atan2(dz, dx);
            double rr = r * (1.0 + 0.18 * Math.sin(3 * ang + c.phaseA));
            if (dist > rr) continue;
            BlockPos p = new BlockPos(c.x + dx, y, c.z + dz);
            // The wall reaches in to where the next step down begins, so the funnel's side is one stepped slope of
            // rock rather than a ring at every step with bare terrace between.
            double wall = Math.max(1.3, c.craterR / (double) (depth + 1) + 0.5);
            if (dist > rr - wall) {
                // The wall of the funnel, still hot in places -- laid on the mountain only. The top step reaches past
                // the summit's flat, and where the flank outside it had already fallen away below the step, the ring
                // was set in the air.
                if (level.getBlockState(p).isAir() && level.getBlockState(p.below()).isAir()) continue;
                setRock(level, p, DormantCrater.applies(c) ? Blocks.BLACKSTONE.defaultBlockState() : (SiteDice.of(level).nextInt(6) == 0
                        ? Blocks.MAGMA_BLOCK : Blocks.BLACKSTONE).defaultBlockState());
            } else {
                clearNatural(level, p);
            }
        }
    }

    /** The lake itself, seated on its own basalt floor with a crust of cooling magma at the shore. */
    static void seatFunnelLake(ServerLevel level, Ctx c) {
        int poolR = funnelPoolR(c);
        int floorY = c.summitY - funnelDepth(c);
        for (int dx = -poolR - 1; dx <= poolR + 1; dx++) {
            for (int dz = -poolR - 1; dz <= poolR + 1; dz++) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > poolR + 1) continue;
                BlockPos p = new BlockPos(c.x + dx, floorY, c.z + dz);
                setRock(level, p.below(), Blocks.BASALT.defaultBlockState());
                if (dist <= poolR) {
                    setRock(level, p, Blocks.LAVA.defaultBlockState());
                    clearNatural(level, p.above());
                    c.molten.add(p);
                } else {
                    setRock(level, p, DormantCrater.applies(c) ? Blocks.BLACKSTONE.defaultBlockState() : (SiteDice.of(level).nextInt(3) == 0
                            ? Blocks.MAGMA_BLOCK : Blocks.BLACKSTONE).defaultBlockState());
                }
            }
        }
        // The funnel's lowest steps are no narrower than the lake, so their walls reach in over its edge; the air over
        // the lava was cleared under them and they were left as a ring hung a block over the lake. Over the lake's rim
        // the shaft is open to the sky.
        int depth = funnelDepth(c);
        double band = Math.max(1.3, c.craterR / (double) (depth + 1) + 0.5) + 0.2 * (poolR + 1) + 1.0;
        for (int dx = -poolR; dx <= poolR; dx++) {
            for (int dz = -poolR; dz <= poolR; dz++) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist > poolR || dist < poolR - band) continue;
                for (int y = floorY + 2; y <= c.summitY; y++) clearNatural(level, new BlockPos(c.x + dx, y, c.z + dz));
            }
        }
        c.vent = new BlockPos(c.x, floorY, c.z);
        c.coreCraterR = poolR;
    }

    /** How far a shield's lava lake lobes out, as shares of its crater radius: twice round and five times round. */
    static final double LAKE_LOBE_2 = 0.38, LAKE_LOBE_5 = 0.20;

    /** How wide the lake's low rim is, blocks. */
    static final double LAKE_RIM = 1.4;

    /** How far a shield's lava lake, rim and all, or the pit it drained into reaches on a bearing. */
    static double lakeEdge(Ctx c, double ang) {
        return c.craterR * (1.0 + LAKE_LOBE_2 * Math.sin(2 * ang + c.phaseA)
                + LAKE_LOBE_5 * Math.sin(5 * ang + c.phaseC));
    }

    /** How thick a sleeping shield's pit wall is made solid where its lobes run out over the flank (CRATER_LAKES), blocks. */
    static final double PIT_WALL = 1.5;

    /** The farthest a shield's lava lake and its rim reach from the centre. */
    static int lakeReach(Ctx c) {
        return (int) Math.ceil(c.craterR * (1.0 + LAKE_LOBE_2 + LAKE_LOBE_5)) + 1;
    }

    /**
     * A shield's summit: a broad, shallow, ragged lava lake sitting one block below its own rim, so
     * it is physically incapable of spilling down the flanks.
     */
    static void carveLavaLake(ServerLevel level, Ctx c) {
        // A sleeping shield's lake has drained down into a pit (CRATER_LAKES, DormantCrater.pitDepth): the lake, its vent
        // and the core under it all stand that much lower, its old rim the pit's shore, and the pit's wall round it.
        int pit = DormantCrater.pitDepth(c);
        int lakeY = c.summitY - 1 - pit;
        // As far as the lake's widest lobe. Only the crater and three over were walked, so a lobe past that was cut
        // off square at the lava with no rim, and the summit sweep, capped at forty blocks, never reached it on the
        // tall world's big shields: the lake ran down the flank.
        int reach = lakeReach(c) + (pit > 0 ? 2 : 0);
        for (int dx = -reach; dx <= reach; dx++) {
            for (int dz = -reach; dz <= reach; dz++) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                double ang = Math.atan2(dz, dx);
                double rr = lakeEdge(c, ang);
                if (pit > 0 && dist > rr && dist <= rr + PIT_WALL) {
                    // The pit's wall: solid from under its floor to the summit, where a lobe runs out over the flank.
                    for (int y = lakeY - 1; y <= c.summitY; y++) {
                        BlockPos w = new BlockPos(c.x + dx, y, c.z + dz);
                        BlockState ws = level.getBlockState(w);
                        if (ws.isAir() || !ws.getFluidState().isEmpty() && !ws.getFluidState().is(FluidTags.LAVA)
                                || TerrainProbe.isVegetation(ws)) setRock(level, w, Blocks.BASALT.defaultBlockState());
                    }
                    continue;
                }
                if (dist > rr) continue;
                BlockPos surf = new BlockPos(c.x + dx, lakeY, c.z + dz);
                setRock(level, surf.below(), Blocks.BASALT.defaultBlockState());
                if (pit > 0) {
                    // Open from the lake to the summit: the drained pit.
                    for (int y = lakeY + 1; y <= c.summitY; y++) clearNatural(level, new BlockPos(c.x + dx, y, c.z + dz));
                }
                if (pit > 0 && dist > rr - LAKE_RIM) {
                    // The old rim, the pit's shore: level with the crust.
                    setRock(level, surf, Blocks.BASALT.defaultBlockState());
                } else if (dist > rr - LAKE_RIM) {
                    // Low rim, one block proud of the lake.
                    setRock(level, surf, Blocks.BASALT.defaultBlockState());
                    setRock(level, surf.above(), Blocks.BASALT.defaultBlockState());
                } else {
                    setRock(level, surf, Blocks.LAVA.defaultBlockState());
                    clearNatural(level, surf.above());
                    c.molten.add(surf);
                }
            }
        }
        c.vent = new BlockPos(c.x, lakeY, c.z);
        c.coreCraterR = Math.max(2, c.craterR);
    }

    /**
     * Queues the clearing of whatever natural stands over a crater, up to eight blocks above the summit:
     * a chimney or a tree put down before the crater was carved would otherwise hang over the lava. A row
     * per step, since done in one on a big summit it stalled the tick.
     */
    static void addCraterClearing(VolcanoJob job, Ctx c) {
        // Over a lost flank's amphitheatre there is nothing left of the old summit to clear.
        if (c.breach != null) return;
        final double radius = switch (c.type.summitStyle()) {
            case FUNNEL_PIT -> CraterShape.applies(c) ? CraterShape.reach(c) : c.craterR * 1.18 + 1.0;
            case LAVA_LAKE -> sweptR(c);
            default -> 0.0;
        };
        int r = (int) Math.ceil(radius);
        for (int dx = -r; radius > 0 && dx <= r; dx++) {
            final int row = dx;
            job.add(lvl -> clearAboveCraterRow(lvl, c, row, radius));
        }
    }

    /** How far from its middle a shield's summit is swept clean of what stands over it, blocks. */
    static double sweptR(Ctx c) {
        return c.craterR * 1.58 + 1.0;
    }

    /** The narrowest and the widest strip of warm bare rock along a broad summit's lake (SMOOTH_FLANKS), blocks. */
    static final double WARM_LEAST = 1.0, WARM_MOST = 9.0;

    /**
     * Whether a column of a broad summit (SMOOTH_FLANKS) lies in the lake or on the rock its heat keeps bare. The strip
     * is ragged, here a block and there nine: of one width all round, it read as a kerb laid about the lava.
     */
    static boolean warmShore(Ctx c, int gx, int gz) {
        double out = Math.hypot(gx - c.x, gz - c.z) - lakeEdge(c, Math.atan2(gz - c.z, gx - c.x));
        if (out <= WARM_LEAST) return true;
        if (out > WARM_MOST) return false;
        double n = 0.7 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx + 417, gz - 417, 13.0)
                + 0.3 * com.jeladastudios.ftsgeology.util.ValueNoise.noise(gx - 133, gz + 133, 4.0);
        return out <= WARM_LEAST + (WARM_MOST - WARM_LEAST) * Mth.clamp(0.4 + 0.8 * n, 0.0, 1.0);
    }

    static void clearAboveCraterRow(ServerLevel level, Ctx c, int dx, double radius) {
        int r = (int) Math.ceil(radius);
        for (int dz = -r; dz <= r; dz++) {
            if (dx * dx + dz * dz > radius * radius) continue;
            for (int y = c.summitY + 1; y <= c.summitY + 8; y++) {
                // The snow on the rim of a cold crater stays, or the rim is left in checks of rock and snow block.
                // So does the snow on a live shield's broad summit, off the rock its lake keeps warm (SMOOTH_FLANKS).
                if (y == c.summitY + 1 && (DormantCrater.applies(c)
                        || VolcanoEdifice.broadSummit(c) && !warmShore(c, c.x + dx, c.z + dz)) && level.getBlockState(new BlockPos(c.x + dx, y, c.z + dz)).is(Blocks.SNOW)
                        && !level.getBlockState(new BlockPos(c.x + dx, y - 1, c.z + dz)).isAir()) continue;
                clearNatural(level, new BlockPos(c.x + dx, y, c.z + dz));
            }
        }
    }

    /** Finds the caldera's crescent lake and seats the core under it. */
    static void seatCalderaVent(ServerLevel level, Ctx c) {
        // Under the lava lake, so the eruption comes out of it: a big caldera's round lake, or the middle
        // of a small one's crescent.
        int vx, vz;
        if (c.size != VolcanoSize.SMALL) {
            vx = (int) Math.round(c.lakeX);
            vz = (int) Math.round(c.lakeZ);
        } else {
            double r = c.craterR * 0.6;
            vx = c.x + (int) Math.round(Math.cos(c.lakeAngle) * r);
            vz = c.z + (int) Math.round(Math.sin(c.lakeAngle) * r);
        }
        // One below the floor, matching the recessed lake, so the core sits under lava; at the floor of its pit where a
        // sleeping caldera's pool has sunk (CRATER_LAKES, VolcanoBuilder.collectCalderaLake).
        BlockPos p = new BlockPos(vx, c.calderaFloorY - 1 - DormantCrater.pitDepth(c), vz);
        setRock(level, p.below(), Blocks.BASALT.defaultBlockState());
        setRock(level, p, Blocks.LAVA.defaultBlockState());
        clearNatural(level, p.above());
        c.vent = p;
        // Only the lake area stays molten between eruptions; the rest of the floor cools.
        c.coreCraterR = c.size != VolcanoSize.SMALL ? (int) Math.ceil(c.lakeR) : Math.max(2, c.craterR / 3);
    }

    /**
     * A dormant volcano's crater: its lake has crusted over and only the vent keeps magma, under a plug, so there is
     * no open lava until it wakes. Steam and sulfur come up through the floor. The crusted cells are kept, so the core
     * can open them again when it erupts.
     */
    static void sealCrater(ServerLevel level, Ctx c) {
        if (c.activity != VolcanoActivity.DORMANT || c.vent == null) return;
        for (BlockPos p : c.molten) {
            if (p.equals(c.vent)) continue;
            BlockState s = level.getBlockState(p);
            if (s.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(s)) continue;
            // By the place since CRATER_DOMES, on a shield's and a caldera's lake too: a roll a block was a floor of speckle.
            setRock(level, p, com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.has(
                    com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision.CRATER_DOMES) ? crustAt(p) : crust(SiteDice.of(level)));
            c.seal.add(p);
        }
        c.molten.clear();
        c.molten.add(c.vent);
        setRock(level, c.vent, Blocks.LAVA.defaultBlockState());
        setRock(level, c.vent.above(), Blocks.BLACKSTONE.defaultBlockState());
        // A shaped crater sets out its own field once its floor stands (DormantCrater.vents); a lost flank's has none.
        if (c.breach == null && DormantCrater.shaped(c)) return;
        // Fumaroles through the crater floor, crusted with sulfur.
        for (int i = 0, vents = 0; i < 24 && vents < 3 && !c.seal.isEmpty(); i++) {
            BlockPos floor = c.seal.get(SiteDice.of(level).nextInt(c.seal.size()));
            if (!level.getBlockState(floor.above()).isAir()) continue;
            com.jeladastudios.ftsgeology.worldgen.HotspotSigns.chimney(level, floor, SiteDice.of(level));
            if (!level.getBlockState(floor).is(ModBlocks.STEAM_VENT.get())) continue;
            c.fumaroles.add(floor);
            com.jeladastudios.ftsgeology.eruption.SulfurDeposits.depositAround(level, floor.above());
            vents++;
        }
    }

    /** A crater floor gone cold, in patches by the place: dark lava crust, scoria and ash. */
    private static BlockState crustAt(BlockPos p) {
        double n = com.jeladastudios.ftsgeology.util.ValueNoise.noise(p.getX(), p.getZ(), 6.0);
        return (n > 0.3 ? Blocks.TUFF : n > -0.15 ? Blocks.BLACKSTONE : n > -0.5 ? Blocks.BASALT : Blocks.GRAVEL).defaultBlockState();
    }

    /** A crater floor gone cold: dark lava crust, scoria and ash. */
    private static BlockState crust(net.minecraft.util.RandomSource rng) {
        int roll = rng.nextInt(10);
        return (roll < 4 ? Blocks.BLACKSTONE : roll < 7 ? Blocks.BASALT : roll < 9 ? Blocks.TUFF : Blocks.GRAVEL)
                .defaultBlockState();
    }

    /** A rift volcano: no cone, a line of ponds along the fault strike stepping sideways in en-echelon segments. */
    static void carveFissureLine(ServerLevel level, Ctx c) {
        int half = c.fissureHalf;
        int segLen = c.segLen;
        // A big fissure keeps its ponds to the middle; the rest of its line is ramparts.
        int span = hasRamparts(c) ? Math.min(half, POND_SEGMENT - 1) : half;
        for (int t = -span; t <= span; t++) {
            int seg = Math.floorDiv(t + half, segLen);
            // A big fissure's ponds follow the same winding line as the rest of it.
            double lateral = hasRamparts(c) ? fissureLateral(c, t) : ((seg % 2 == 0) ? 1 : -1) * (1 + seg % 3);
            int px = c.x + (int) Math.round(c.strikeX * t - c.strikeZ * lateral);
            int pz = c.z + (int) Math.round(c.strikeZ * t + c.strikeX * lateral);
            BlockPos pond = seatPondCell(level, px, pz);
            if (pond == null) continue;
            if (c.vent == null) c.vent = pond;
            // Every pond is a vent, so the containment sweep leaves it open and the core smokes from it.
            c.vents.add(pond);
            // And molten, so the core keeps it lava after eruptions and quakes.
            c.molten.add(pond);
        }
        c.coreCraterR = 2;
    }

    /**
     * Seats one fissure pond into the ground, with a spatter rampart built up from each neighbour's own
     * ground. A cell whose neighbours are not level enough to hold a pond is skipped.
     *
     * @return the lava cell, or null if this spot could not hold one
     */
    static BlockPos seatPondCell(ServerLevel level, int px, int pz) {
        int ground = StepClear.bareY(level, px, pz);
        if (ground == Integer.MIN_VALUE) return null;
        if (ground <= level.getSeaLevel() + 1) return null;
        if (TerrainProbe.hasFluidAbove(level, px, pz)) return null;
        BlockPos lava = new BlockPos(px, ground, pz);
        if (level.getBlockState(lava).is(Blocks.BEDROCK)) return null;
        if (EruptionHandler.isPlayerPlaced(level.getBlockState(lava))) return null;

        // Every neighbour must be at essentially the same level, and is measured on its own.
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = px + d.getStepX(), nz = pz + d.getStepZ();
            int ng = StepClear.bareY(level, nx, nz);
            if (ng == Integer.MIN_VALUE || Math.abs(ng - ground) > 1) return null;
        }

        StepClear.clear(level, px, ground, pz, 3);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            int nx = px + d.getStepX(), nz = pz + d.getStepZ();
            int ng = StepClear.bare(level, nx, nz);
            // The rampart is built up from the NEIGHBOUR's own ground, so it can never float.
            for (int h = 0; h <= 1; h++) {
                setRock(level, new BlockPos(nx, ng + h, nz), Blocks.BASALT.defaultBlockState());
            }
        }
        setRock(level, lava.below(), Blocks.BASALT.defaultBlockState());
        setRock(level, lava, Blocks.LAVA.defaultBlockState());
        clearNatural(level, lava.above());
        return lava;
    }

    // === Plumbing ===========================================================

    static void plantCore(ServerLevel level, Ctx c) {
        BlockPos corePos = c.vent.below();
        level.setBlock(corePos, TfcCompat.translate(level, corePos, ModBlocks.VOLCANO_CORE.get().defaultBlockState()), 2);
        if (level.getBlockEntity(corePos) instanceof VolcanoCoreBlockEntity core) {
            core.setMagnitude(c.magnitude);
            core.setCraterRadius(c.coreCraterR);
            core.setKind(c.type);
            core.setRift(c.rift);
            if (c.breach != null) core.setBreach(c.breach);
            com.jeladastudios.ftsgeology.util.Diagnostics.info("Volcano core at {}: {} {}, magnitude {}, crater {}", corePos, c.size, c.type,
                    c.magnitude, c.coreCraterR);
            core.setMoltenCells(c.molten);
            // A dormant volcano's core sleeps under its sealed crater.
            if (c.activity == VolcanoActivity.DORMANT) {
                core.setSealed(c.seal, level);
                core.setCraterRise(c.craterRise);
            }
            // One the world raised is somewhere in its cycle when it is found, not about to go off.
            else if (c.natural) core.wakeAtRandom(level);
            // What the mountain was, so it can be raised again after a quake: from the original base,
            // or a rebuild would stack a new cone on the ruins. A large volcano records none.
            if (c.size != VolcanoSize.LARGE) {
                core.setShape(c.type, c.size, new BlockPos(c.x, c.baseY, c.z), c.summitY);
                // Its soil, for the farms round it (VolcanicSoil): the mountain and its apron.
                core.setSoilReach(c.apronReach);
                VolcanoSoils.add(level, c.x, c.z, c.apronReach, VolcanoSoils.FADE);
            }
        }
        setRock(level, c.vent, Blocks.LAVA.defaultBlockState());
    }

    static void carveConduit(ServerLevel level, Ctx c) {
        int topY = c.vent.getY() - 2;
        for (int y = c.reservoirY + 3; y <= topY; y++) {
            BlockPos p = new BlockPos(c.x, y, c.z);
            if (level.getBlockState(p).is(Blocks.BEDROCK)) continue;
            level.setBlock(p, TfcCompat.translate(level, p, Blocks.LAVA.defaultBlockState()), 2);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos w = p.relative(d);
                BlockState ws = level.getBlockState(w);
                if (!ws.is(Blocks.BEDROCK)
                        && (ws.isAir() || (!ws.getFluidState().isEmpty() && !ws.getFluidState().is(FluidTags.LAVA)))) {
                    level.setBlock(w, TfcCompat.translate(level, w, Blocks.BASALT.defaultBlockState()), 2);
                }
            }
        }
    }

    /** Queues a volcano's magma chamber a row per step, so a big one does not fill a tick on its own. */
    static void addLavaDisc(VolcanoJob job, Ctx c) {
        for (int dx = -c.reservoirR - 1; dx <= c.reservoirR + 1; dx++) {
            final int row = dx;
            job.add(lvl -> fillLavaDiscRow(lvl, c.x, c.reservoirY, c.z, c.reservoirR, 3, row));
        }
    }

    /** One row of a magma chamber: lava sealed in a basalt shell. */
    static void fillLavaDiscRow(ServerLevel level, int cx, int cy, int cz, int r, int thickness, int dx) {
        for (int dz = -r - 1; dz <= r + 1; dz++) {
            int d2 = dx * dx + dz * dz;
            boolean inside = d2 <= r * r;
            boolean wall = !inside && d2 <= (r + 1) * (r + 1);
            if (!inside && !wall) continue;
            for (int dy = -1; dy <= thickness; dy++) {
                BlockPos p = new BlockPos(cx + dx, cy + dy, cz + dz);
                if (level.getBlockState(p).is(Blocks.BEDROCK)) continue;
                boolean shell = (dy == -1 || dy == thickness || wall);
                level.setBlock(p, TfcCompat.translate(level, p, (shell ? Blocks.BASALT : Blocks.LAVA).defaultBlockState()), 2);
            }
        }
    }

    /** Root-like lava veins inside the mountain, kept clear of the local surface so none can break out. */
    static void growLavaBranches(ServerLevel level, Ctx c) {
        int fromY = c.reservoirY + 4;
        int toY = c.vent.getY() - 2;
        if (toY <= fromY) return;
        int branches = Mth.clamp(c.magnitude / 2, 3, 10);
        int span = Math.max(1, toY - fromY);
        for (int i = 0; i < branches; i++) {
            BlockPos p = new BlockPos(c.x, fromY + SiteDice.of(level).nextInt(span), c.z);
            int len = 8 + SiteDice.of(level).nextInt(14);
            for (int s = 0; s < len; s++) {
                int ddx = SiteDice.of(level).nextInt(3) - 1;
                int ddz = SiteDice.of(level).nextInt(3) - 1;
                int ddy = SiteDice.of(level).nextInt(100) < 55 ? 1 : 0;
                if (ddx == 0 && ddz == 0 && ddy == 0) ddy = 1;
                p = p.offset(ddx, ddy, ddz);
                if (Math.abs(p.getX() - c.x) > 16 || Math.abs(p.getZ() - c.z) > 16) break;
                if (p.getY() >= toY || p.getY() <= fromY - 3) break;
                if (level.getBlockState(p).is(Blocks.BEDROCK)) break;
                int ground = StepClear.bareY(level, p.getX(), p.getZ());
                if (ground == Integer.MIN_VALUE || p.getY() > ground - LAVA_SURFACE_CLEARANCE) break;
                level.setBlock(p, TfcCompat.translate(level, p, Blocks.LAVA.defaultBlockState()), 2);
            }
        }
    }

    // === Flank vents ========================================================

    /**
     * Picks flank outlet sites, each clear of the others by a minimum spacing and spread in the type's
     * own pattern: upper flank, far and radial, along the strike, or round the ring fault.
     */
    static void chooseVents(ServerLevel level, Ctx c) {
        int minSpacing = 8 + c.magnitude / 2;
        int min2 = minSpacing * minSpacing;
        int attempts = c.ventCount * 25;
        for (int a = 0; a < attempts && c.ventSites.size() < c.ventCount; a++) {
            int[] p = ventCandidate(level, c);
            boolean clear = true;
            for (BlockPos v : c.ventSites) {
                int dx = v.getX() - p[0], dz = v.getZ() - p[1];
                if (dx * dx + dz * dz < min2) { clear = false; break; }
            }
            if (clear) c.ventSites.add(new BlockPos(p[0], 0, p[1]));
        }
    }

    static int[] ventCandidate(ServerLevel level, Ctx c) {
        double ang = SiteDice.of(level).nextDouble() * Math.PI * 2;
        double outer = Math.max(12, c.coneBaseR);
        double dist;
        switch (c.type.ventPattern()) {
            case UPPER_FLANK -> dist = c.craterR + 3 + SiteDice.of(level).nextDouble() * outer * 0.7;
            case RADIAL_FAR -> dist = outer * (0.5 + SiteDice.of(level).nextDouble() * 1.3);
            case RING_FAULT -> dist = c.craterR * (0.9 + SiteDice.of(level).nextDouble() * 0.5);
            case ALONG_STRIKE -> {
                // Strung out along the crack, with only a little scatter across it.
                double along = (SiteDice.of(level).nextDouble() * 2 - 1) * (18 + c.magnitude * 2.5);
                if (c.liveReach > 0) along = Mth.clamp(along, -c.liveReach, c.liveReach);
                double across = (SiteDice.of(level).nextDouble() * 2 - 1) * 5;
                return new int[] {
                        c.x + (int) Math.round(c.strikeX * along - c.strikeZ * across),
                        c.z + (int) Math.round(c.strikeZ * along + c.strikeX * across) };
            }
            default -> dist = outer;
        }
        // A large volcano's outlets are cut live near the summit, spread over that loaded ring.
        if (c.liveReach > 0 && dist > c.liveReach) {
            dist = c.craterR + 3 + SiteDice.of(level).nextDouble() * Math.max(1, c.liveReach - c.craterR - 3);
        }
        dist = offRim(c, ang, dist);
        return new int[] {
                c.x + (int) Math.round(Math.cos(ang) * dist),
                c.z + (int) Math.round(Math.sin(ang) * dist) };
    }

    /** A vent's or a chimney's distance kept off a broad summit's lake and the level ground that holds it (SMOOTH_FLANKS). */
    private static double offRim(Ctx c, double ang, double dist) {
        return broadSummit(c) ? Math.max(dist, craterEdge(c, ang) + VENT_CLEAR) : dist;
    }

    /** How far past the edge of a broad summit its nearest vents open, blocks. */
    private static final double VENT_CLEAR = 6.0;

    static void cutVent(ServerLevel level, Ctx c, int index) {
        if (index >= c.ventSites.size()) return;
        BlockPos site = c.ventSites.get(index);
        BlockPos outlet = buildSpatterCone(level, site.getX(), site.getZ());
        if (outlet == null) return;
        GeysersMod.LOGGER.debug("Flank vent at {} {} {}", outlet.getX(), outlet.getY(), outlet.getZ());
        connectVentDown(level, outlet.below(), c.x, c.z, c.reservoirY + 2);
        c.vents.add(outlet);
    }

    /**
     * Steam chimneys over the flanks, from the crater rim out to the near apron. They show a live cone
     * from a distance and blow black smoke during an eruption, right where the player stands.
     */
    static void cutFumaroles(ServerLevel level, Ctx c) {
        // Scaled with size, so a big mountain is not as sparse as a cinder cone.
        // A shaped crater's field holds more than the three a crater used to, and takes none of the flank's share.
        int wanted = 4 + c.magnitude / 2 + Math.max(0, c.craterVents - 3);
        int tries = wanted * 4;
        for (int i = 0; i < tries && c.fumaroles.size() < wanted; i++) {
            double ang = SiteDice.of(level).nextDouble() * Math.PI * 2;
            double edge = coneRadius(c, ang);
            // Clear of the crater, and out as far as the near apron.
            double d = c.craterR + 3 + SiteDice.of(level).nextDouble() * Math.max(6.0, edge * 1.05);
            if (c.liveReach > 0) {
                d = c.craterR + 3 + SiteDice.of(level).nextDouble() * Math.max(6.0, c.liveReach - c.craterR - 3);
            }
            d = offRim(c, ang, d);
            int fx = c.x + (int) Math.round(Math.cos(ang) * d);
            int fz = c.z + (int) Math.round(Math.sin(ang) * d);
            // Never into a chunk that is not loaded: asking for its ground would load it on the spot.
            if (!loaded(level, fx, fz, 2)) continue;

            int g = StepClear.bareY(level, fx, fz);
            if (g == Integer.MIN_VALUE) continue;
            BlockPos ground = new BlockPos(fx, g, fz);
            BlockState on = level.getBlockState(ground);
            if (on.is(Blocks.BEDROCK) || !on.getFluidState().isEmpty()) continue;
            // Never on the mod's own machinery, and never into somebody's build.
            if (com.jeladastudios.ftsgeology.eruption.EruptionHandler.isPlayerPlaced(on)) continue;
            StepClear.off(level, fx, g, fz);
            if (!level.getBlockState(ground.above()).isAir()) continue;

            com.jeladastudios.ftsgeology.worldgen.HotspotSigns.chimney(level, ground, SiteDice.of(level));
            // Only count it if a chimney actually went in - chimney() bails on headroom of its own.
            if (level.getBlockState(ground).is(
                    com.jeladastudios.ftsgeology.registry.ModBlocks.STEAM_VENT.get())) {
                c.fumaroles.add(ground);
            }
        }
    }

    static void recordVents(ServerLevel level, Ctx c) {
        if (c.vent == null) return;
        if (level.getBlockEntity(c.vent.below()) instanceof VolcanoCoreBlockEntity core) {
            core.setSurfaceVents(c.vents);
            core.setFumaroles(c.fumaroles);
        }
        // Logged, since an outlet site that will not do is skipped silently.
        com.jeladastudios.ftsgeology.util.Diagnostics.info("volcano {} vents: {} cut of {} sites, {} molten cells",
                c.type, c.vents.size(), c.ventSites.size(), c.molten.size());
    }

    /** A flank vent's spatter cone: radius before its wobble, cinders scattered past it, most fill one column may take. */
    private static final double CONE_R = 3.5;
    private static final int CONE_SCATTER = 2;
    private static final int CONE_MAX_FILL = 5;

    /**
     * Raises a small spatter cone round a flank outlet, the way a real side vent builds itself out of what it
     * throws: a round, wobbling mound that only adds rock, merging into the slope on its uphill side, with
     * the lava one block down inside a collar so it has nowhere to run. Cinders thin out past its foot.
     * Refuses a column that would need more than {@link #CONE_MAX_FILL} blocks of fill, and checks the whole
     * site before touching any of it.
     *
     * @return the lava cell, or null if this spot was unusable
     */
    static BlockPos buildSpatterCone(ServerLevel level, int vx, int vz) {
        int outer = (int) Math.ceil(CONE_R * 1.22) + CONE_SCATTER;
        // Nothing here may reach into an unloaded chunk; reading one loads it on the server thread.
        if (!loaded(level, vx, vz, outer + 1)) return null;

        // The lava stands one above the highest ground of the 3x3 core, so nothing has to be cut to seat it.
        int core = Integer.MIN_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int h = StepClear.bareY(level, vx + dx, vz + dz);
                if (h == Integer.MIN_VALUE) return null;
                if (TerrainProbe.hasFluidAbove(level, vx + dx, vz + dz)) return null;   // lake or sea
                core = Math.max(core, h);
            }
        }
        if (core <= level.getSeaLevel() + 1) return null;   // never at the waterline
        int lavaY = core + 1, rimY = lavaY + 1;
        double phase = SiteDice.of(level).nextDouble() * Math.PI * 2;

        // Work out every column first, so a rejected site is left exactly as it was.
        int span = outer * 2 + 1;
        int[] ground = new int[span * span];
        int[] fillTo = new int[span * span];
        double[] reach = new double[span * span];
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                int i = (dx + outer) * span + dz + outer;
                double d = Math.sqrt(dx * dx + dz * dz);
                double ang = Math.atan2(dz, dx);
                double r = CONE_R * (1.0 + 0.14 * Math.sin(3 * ang + phase) + 0.08 * Math.sin(5 * ang - phase));
                reach[i] = r;
                fillTo[i] = Integer.MIN_VALUE;
                ground[i] = Integer.MIN_VALUE;
                if (d > r + CONE_SCATTER) continue;
                int g = StepClear.bareY(level, vx + dx, vz + dz);
                ground[i] = g;
                if (g == Integer.MIN_VALUE) {
                    if (d <= r) return null;
                    continue;
                }
                if (d > r) continue;                            // cinders only, decided when writing
                boolean centre = dx == 0 && dz == 0;
                // The collar stands at the rim; the flank falls away from it. Under the lava, a plug.
                int want = centre ? lavaY - 1 : d <= 1.5 ? rimY : rimY - (int) Math.round((d - 1.5) * 0.8);
                // The lava's cell and the air over it have to be free as well.
                int checkTo = centre ? rimY : want;
                if (want - g > CONE_MAX_FILL) return null;      // a cliff, not a slope
                if (checkTo > g && TerrainProbe.hasFluidAbove(level, vx + dx, vz + dz)) return null;
                for (int y = g + 1; y <= checkTo; y++) {
                    BlockState s = level.getBlockState(new BlockPos(vx + dx, y, vz + dz));
                    if (s.isAir() || TerrainProbe.isVegetation(s)) continue;
                    if (y == g + 1 && StepClear.stepAt(level, vx + dx, y, vz + dz)) continue;   // goes when it is written
                    if (!s.getFluidState().isEmpty() || s.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(s)) return null;
                }
                if (want > g) fillTo[i] = want;
            }
        }

        net.minecraft.util.RandomSource rng = SiteDice.of(level);
        for (int dx = -outer; dx <= outer; dx++) {
            for (int dz = -outer; dz <= outer; dz++) {
                int i = (dx + outer) * span + dz + outer;
                int g = ground[i];
                if (g == Integer.MIN_VALUE) continue;
                int x = vx + dx, z = vz + dz;
                if (fillTo[i] != Integer.MIN_VALUE) {
                    StepClear.clear(level, x, g, z, 3);
                    for (int y = g + 1; y <= fillTo[i]; y++) {
                        BlockState rock = y == fillTo[i] && !(dx == 0 && dz == 0) ? spatter(rng) : Blocks.BASALT.defaultBlockState();
                        level.setBlock(new BlockPos(x, y, z), TfcCompat.translate(level, new BlockPos(x, y, z), rock), 2);
                    }
                    continue;
                }
                // Past the mound, and on uphill ground it did not need to raise, cinders over the soil,
                // thinning outward so the cone does not end on a line.
                double d = Math.sqrt(dx * dx + dz * dz);
                double chance = d <= reach[i] ? 0.7 : 0.7 * (1.0 - (d - reach[i]) / (CONE_SCATTER + 0.5));
                if (rng.nextDouble() >= chance) continue;
                BlockPos top = new BlockPos(x, g, z);
                BlockState s = level.getBlockState(top);
                if (s.isAir() || !s.getFluidState().isEmpty() || s.is(Blocks.BEDROCK)
                        || EruptionHandler.isPlayerPlaced(s)) continue;
                if (!level.getBlockState(top.above()).getFluidState().isEmpty()) continue;
                StepClear.clear(level, x, g, z, 2);
                int roll = rng.nextInt(10);
                level.setBlock(top, TfcCompat.translate(level, top, (roll < 4 ? Blocks.TUFF : roll < 7 ? Blocks.GRAVEL : Blocks.BLACKSTONE)
                        .defaultBlockState()), 2);
            }
        }

        BlockPos lava = new BlockPos(vx, lavaY, vz);
        level.setBlock(lava.below(), TfcCompat.translate(level, lava.below(), Blocks.BASALT.defaultBlockState()), 2);
        level.setBlock(lava, TfcCompat.translate(level, lava, Blocks.LAVA.defaultBlockState()), 2);
        level.setBlock(lava.above(), TfcCompat.translate(level, lava.above(), Blocks.AIR.defaultBlockState()), 2);
        return lava;
    }

    /** The skin of a spatter cone: black cinders and basalt, some tuff, and here and there a still warm crust. */
    private static BlockState spatter(net.minecraft.util.RandomSource rng) {
        int r = rng.nextInt(10);
        if (r < 4) return Blocks.BLACKSTONE.defaultBlockState();
        if (r < 7) return Blocks.BASALT.defaultBlockState();
        if (r < 9) return Blocks.TUFF.defaultBlockState();
        return com.jeladastudios.ftsgeology.registry.ModBlocks.COOLING_LAVA_CRUST.get().defaultBlockState();
    }

    /**
     * Carves a thin lava vein from an outlet down and inward until it meets the central conduit, so
     * the outlet really is fed by the magma system.
     */
    static void connectVentDown(ServerLevel level, BlockPos start, int coreX, int coreZ, int floorY) {
        BlockPos p = start;
        int cells = 0;
        String end = "ran out";
        for (int guard = 0; guard < 400; guard++) {
            if (p.getY() < start.getY() - VEIN_DEPTH) { end = "at its depth"; break; }
            if (level.getBlockState(p).is(Blocks.BEDROCK)) { end = "on bedrock"; break; }
            if (level.getBlockState(p).getFluidState().is(FluidTags.LAVA)) { end = "in lava"; break; }

            // Dive rather than head inward within reach of daylight, so the vein never breaks out of a slope.
            int localGround = StepClear.bareY(level, p.getX(), p.getZ());
            if (localGround == Integer.MIN_VALUE) { end = "over open air"; break; }
            if (p.getY() > localGround - LAVA_SURFACE_CLEARANCE) {
                p = p.below();
                if (p.getY() <= floorY - 3) { end = "at the floor"; break; }
                continue;
            }

            // A dike ends where it meets a cavern: lava poured into open ground falls, and the cooling sweep
            // would freeze the fallen column into a basalt tube from roof to floor.
            if (openAround(level, p)) { end = "at a cavern"; break; }
            level.setBlock(p, TfcCompat.translate(level, p, Blocks.LAVA.defaultBlockState()), 2);
            cells++;
            int sx = Integer.compare(coreX, p.getX());
            int sz = Integer.compare(coreZ, p.getZ());
            if (p.getY() > floorY && (p.getX() == coreX && p.getZ() == coreZ || SiteDice.of(level).nextInt(3) == 0)) {
                p = p.below();
            } else if (p.getX() != coreX && (p.getZ() == coreZ || SiteDice.of(level).nextBoolean())) {
                p = p.offset(sx, 0, 0);
            } else if (p.getZ() != coreZ) {
                p = p.offset(0, 0, sz);
            } else {
                p = p.below();
            }
            if (p.getY() <= floorY - 3) { end = "at the floor"; break; }
        }
        GeysersMod.LOGGER.debug("Flank vein from {} {} {}: {} cells, ended {} at Y {}",
                start.getX(), start.getY(), start.getZ(), cells, end, p.getY());
    }

    /** No vein goes deeper than this below its outlet: the far ones would otherwise cross every cave on the way. */
    static final int VEIN_DEPTH = 48;

    /** Is this cell, or one of its four horizontal neighbours, open air or water? */
    static boolean openAround(ServerLevel level, BlockPos p) {
        if (isOpen(level.getBlockState(p))) return true;
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            if (isOpen(level.getBlockState(p.relative(d)))) return true;
        }
        return false;
    }

    private static boolean isOpen(BlockState s) {
        return s.isAir() || (!s.getFluidState().isEmpty() && !s.getFluidState().is(FluidTags.LAVA));
    }

    // === Geothermal field and the safety sweep ==============================

    /**
     * Scatters hot springs and geysers in a ring around the volcano, never on its own rock. A caldera's
     * go on its ring fault, whose fractures feed them, as in Yellowstone's basins.
     */
    static void placeField(ServerLevel level, Ctx c) {
        boolean ring = c.type.excavates();
        // A flooded caldera's springs rise on its young cone's own flanks and shore, as at Palea Kameni: round it is sea.
        boolean isle = c.isle != null;
        // A big mountain's springs cluster at its foot (Beppu, Hakone), hundreds of blocks from the summit and
        // outside this job's loaded ring: the chunk pass places them as the ground there loads, in the groups
        // VolcanoField.footCluster sets out. Round a small cone the rock is the cone, and springs keep off it.
        if (!isle && c.size == VolcanoSize.LARGE && !ring) return;
        // Inner edge of the field: outside the cone, or outside the ring-fault scarp.
        double inner = isle ? c.isle.coneR * 0.6 : ring ? c.craterR * 1.05 : c.coneBaseR * 1.15 + 4;
        double outer = isle ? c.isle.coneR * 0.95 : inner + 26 + c.magnitude;

        int springs = 0;
        for (int attempt = 0; attempt < 120 && springs < (isle ? 2 : ring ? 7 : 5); attempt++) {
            int[] p = ringSite(level, c, inner, outer);
            if (!isle && standsOnVolcanicRock(level, p[0], p[1])) continue;
            // On the young cone the pools stay small and low on its flank: a mature one cut the cone away.
            boolean placed = isle ? HotSpringSites.placeHotSpringAt(level, p[0], p[1], 2)
                    : HotSpringSites.placeHotSpringAt(level, p[0], p[1]);
            if (placed) springs++;
        }
        if (isle) return;

        int deepest = level.getMinBuildHeight() + 2;
        int highest = GeyserConfig.RETROGEN_MAX_Y.get() - GeyserConfig.CHAMBER_TARGET_HEIGHT.get() - 3;
        int coreY = Mth.clamp(GeyserConfig.RETROGEN_MIN_Y.get() + 1, deepest, highest);
        int geysers = 0;
        for (int attempt = 0; attempt < 40 && geysers < (ring ? 4 : 2); attempt++) {
            int[] p = ringSite(level, c, inner, outer);
            if (standsOnVolcanicRock(level, p[0], p[1])) continue;
            SurfaceFeatures.forcePlace(level, new BlockPos(p[0], coreY, p[1]),
                    8 + SiteDice.of(level).nextInt(6), SiteDice.of(level));
            geysers++;
        }
    }


    /** A random point in the annulus around the volcano. */
    static int[] ringSite(ServerLevel level, Ctx c, double inner, double outer) {
        double a = SiteDice.of(level).nextDouble() * Math.PI * 2;
        double r = inner + SiteDice.of(level).nextDouble() * (outer - inner);
        return new int[] {
                c.x + (int) Math.round(Math.cos(a) * r),
                c.z + (int) Math.round(Math.sin(a) * r) };
    }

    /** True where the ground is rock this volcano laid down - its cone, its apron or its flows. */
    public static boolean standsOnVolcanicRock(ServerLevel level, int x, int z) {
        int g = StepClear.bareY(level, x, z);
        if (g == Integer.MIN_VALUE) return true;
        BlockState s = level.getBlockState(new BlockPos(x, g, z));
        return s.is(Blocks.BASALT) || s.is(Blocks.SMOOTH_BASALT)
                || s.is(Blocks.BLACKSTONE) || s.is(Blocks.TUFF) || s.is(Blocks.MAGMA_BLOCK);
    }

    /**
     * Walls any lava that ended up with an open face, around the summit and each outlet only: lava exists
     * nowhere else, and a full-footprint sweep would cost more than the build.
     */
    static void sealExposedLava(ServerLevel level, Ctx c) {
        if (c.vent == null) return;
        // The lava it was built with, however far that reaches: the sweeps below stop at forty-odd blocks.
        VolcanoEruption.sealMoltenEdges(level, c.molten.stream().mapToLong(BlockPos::asLong).toArray(), c.vent, 0);
        // The summit and its throat, wide enough for a fissure's ponds, capped for a huge shield.
        int summitR = Math.min(Math.max(c.craterR + 5, c.coneBaseR + 4), 40);
        int hiY = (c.breach != null ? c.vent.getY() + (int) Math.ceil(c.breach.domeH()) : Math.max(c.summitY, c.vent.getY())) + 3;
        sealBox(level, c, c.x, c.z, summitR, c.vent.getY() - 6, hiY);
        // Each flank outlet.
        for (BlockPos v : c.vents) {
            sealBox(level, c, v.getX(), v.getZ(), 4, v.getY() - 4, v.getY() + 4);
        }
    }

    static void sealBox(ServerLevel level, Ctx c, int cx, int cz, int radius, int loY, int hiY) {
        if (hiY < loY) return;
        int keepR = c.coreCraterR + 1;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                for (int y = loY; y <= hiY; y++) {
                    BlockPos p = new BlockPos(cx + dx, y, cz + dz);
                    if (!level.getBlockState(p).getFluidState().is(FluidTags.LAVA)) continue;
                    // The summit pool, the caldera lake and the outlet mouths are meant to be open.
                    if (isIntendedPool(c, p, keepR)) continue;
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        BlockPos n = p.relative(d);
                        BlockState ns = level.getBlockState(n);
                        if (ns.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(ns)) continue;
                        if (ns.isAir() || TerrainProbe.isVegetation(ns)) {
                            level.setBlock(n, TfcCompat.translate(level, n, Blocks.BASALT.defaultBlockState()), 2);
                        }
                    }
                }
            }
        }
    }

    /** True for lava the volcano is supposed to show: its summit pool and its outlet mouths. */
    static boolean isIntendedPool(Ctx c, BlockPos p, int keepR) {
        if (c.vent != null && Math.abs(p.getY() - c.vent.getY()) <= 1) {
            int dx = p.getX() - c.vent.getX(), dz = p.getZ() - c.vent.getZ();
            if (dx * dx + dz * dz <= keepR * keepR) return true;
        }
        for (BlockPos v : c.vents) {
            if (v.getY() == p.getY() && v.getX() == p.getX() && v.getZ() == p.getZ()) return true;
        }
        return false;
    }

    // === Small helpers ======================================================

    /**
     * Final check after the sealing: any lava cell that could still spread sideways or fall off an edge
     * is turned to basalt. Everything meant to be open is recessed, so it passes.
     */
    static void verifyContainment(ServerLevel level, Ctx c) {
        if (c.vent == null) return;
        int radius = Math.min(Math.max(c.craterR + 6, c.coneBaseR + 4), 44);
        int hiY = (c.breach != null ? c.vent.getY() + (int) Math.ceil(c.breach.domeH()) : Math.max(c.summitY, c.vent.getY())) + 3;
        checkBox(level, c.x, c.z, radius, c.vent.getY() - 8, hiY);
        for (BlockPos v : c.vents) {
            checkBox(level, v.getX(), v.getZ(), 5, v.getY() - 4, v.getY() + 4);
        }
    }

    static void checkBox(ServerLevel level, int cx, int cz, int radius, int loY, int hiY) {
        if (hiY < loY) return;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) continue;
                for (int y = loY; y <= hiY; y++) {
                    BlockPos p = new BlockPos(cx + dx, y, cz + dz);
                    if (!level.getBlockState(p).getFluidState().is(FluidTags.LAVA)) continue;
                    if (!canEscape(level, p)) continue;
                    level.setBlock(p, TfcCompat.translate(level, p, Blocks.BASALT.defaultBlockState()), 2);
                }
            }
        }
    }

    /** Could lava here spread sideways, or fall off an edge? */
    static boolean canEscape(ServerLevel level, BlockPos p) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos n = p.relative(d);
            BlockState ns = level.getBlockState(n);
            if (ns.isAir() || TerrainProbe.isVegetation(ns)) return true;      // spreads into it
            if (level.getBlockState(n.below()).isAir()) return true;           // falls off it
        }
        return false;
    }
    /** Writes a block unless it is bedrock or something a player made. */
    static void setRock(LevelAccessor level, BlockPos p, BlockState state) {
        BlockState s = level.getBlockState(p);
        if (s.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(s) && !slopeStep(level, p, s)) return;
        level.setBlock(p, TfcCompat.translate(level, p, state), 2);
    }

    /** Empties a cell, but only if what is there is natural. */
    static void clearNatural(LevelAccessor level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        if (s.isAir() || s.is(Blocks.BEDROCK) || EruptionHandler.isPlayerPlaced(s) && !slopeStep(level, p, s)) return;
        level.setBlock(p, TfcCompat.translate(level, p, Blocks.AIR.defaultBlockState()), 2);
    }

    /** One of the slope's own half steps, which the mountain laid: ground, unless a player set it there. */
    private static boolean slopeStep(LevelAccessor level, BlockPos p, BlockState s) {
        return s.getBlock() instanceof net.minecraft.world.level.block.SlabBlock
                && WorldgenRevision.has(WorldgenRevision.OWNER_420)
                && com.jeladastudios.ftsgeology.worldgen.relief.SurfaceSlabs.isStep(s, level.getBlockState(p.below()))
                && !(level instanceof ServerLevel server && com.jeladastudios.ftsgeology.quake.PlayerBuilt.contains(server, p));
    }
}
