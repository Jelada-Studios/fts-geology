// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.SeedHash;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.volcano.lava.LakeLook;
import com.jeladastudios.ftsgeology.volcano.lava.LakeRule;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

import static com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;

/**
 * The shape of a live stratovolcano's crater (with {@link WorldgenRevision#VOLC_FIELDS}, round 409). It was a funnel
 * turned on a lathe: a round rim all at one height, one wavy ring under the next, and in the middle a perfect disc of
 * the game's own lava. No real crater is one. Its rim is ragged and stands higher on one side than on the other, where
 * the last blasts or a slide have taken it down; its walls are steep here and shelve there; and the lake lies off the
 * middle with bays and points along its shore.
 *
 * <p>Everything is a plain function of the volcano's plan and the column: the chunks lower the cone's flank to the rim by
 * it as they are filled ({@link VolcanoEdifice}), the summit job cuts the pit by it once the ground round it is loaded
 * ({@link VolcanoSummit}), and the far view draws the pit and its lake by it ({@link VolcanoBuilder#mapCone}), so the
 * three agree. No block is asked.</p>
 *
 * <p>The lake is the mod's own molten lava, a lasting lake as an eruption leaves one ({@link LavaLakes}): open lava with
 * a few plates of crust riding on it and a dark ragged shore. The next eruption finds it there and rises out of it. With
 * the flow model turned off in the settings it is the game's lava, as before.</p>
 */
final class CraterShape {

    private CraterShape() {}

    /** The least crater there is room to shape in, blocks: a smaller one is a hole whatever its outline. */
    static final int LEAST = 8;
    /** How much longer than wide the crater is, how far its rim wanders in broad bays, in small ones and in notches, as shares of its radius, and the farthest it reaches. */
    private static final double RIM_LONG = 0.09, RIM_BROAD = 0.17, RIM_FINE = 0.08, RIM_NOTCH = 0.04;
    static final double RIM_MOST = 1.0 + RIM_LONG + RIM_BROAD + RIM_FINE + RIM_NOTCH;
    /** How far the lake's shore wanders, as shares of the lake's radius, and how far off the crater's middle the lake lies, of the crater's. */
    private static final double SHORE_BROAD = 0.24, SHORE_FINE = 0.10, ASIDE = 0.10;
    /** The same shore's bays and points by the place and not the bearing, blocks a crater forty blocks in radius: none of it is a line from the middle. */
    private static final double SHORE_BAYS = 5.0, SHORE_POINTS = 1.6;
    /** How far down the low side of the rim is, as a share of the pit's depth, how much lower the rest is worn in places, and the most of both. */
    private static final double LOW_SIDE = 0.36, WORN = 0.12, LOWEST = 0.42;
    /** Half the width of the rim's low side, radians. */
    private static final double LOW_WIDTH = 1.15;
    /** How far down the flank outside it the low side's hollow runs out, in crater radii. */
    private static final double HOLLOW = 1.6;
    /** How steep the wall over the lake's shore is at the least, blocks up a block out. */
    private static final double SHORE_WALL = 1.1;

    /** The least rock between the lake and the rim, blocks. */
    private static final int BANK = 3;

    /** No column of the pit. */
    static final int OUTSIDE = Integer.MIN_VALUE;

    /** Whether a volcano's crater is shaped by this: a live stratovolcano's, whole, wide enough, in a world made since. */
    static boolean applies(Ctx c) {
        return c.type == VolcanoType.STRATOVOLCANO && c.activity == VolcanoActivity.ACTIVE && c.craterR >= LEAST
                && c.breach == null && WorldgenRevision.has(WorldgenRevision.VOLC_FIELDS);
    }

    /** Whether the generated lake is the mod's molten lava: a live funnel's, with the flow model on. */
    static boolean moltenLake(Ctx c) {
        return c.type == VolcanoType.STRATOVOLCANO && c.activity == VolcanoActivity.ACTIVE && c.breach == null
                && WorldgenRevision.has(WorldgenRevision.VOLC_FIELDS)
                && GeyserConfig.LAVA_FLOW_MODEL.get();
    }

    /** Noise round the crater, -1 to 1: {@code waves} noise units a radian, another for each {@code salt}. */
    private static double round(Ctx c, double ang, double waves, int salt) {
        return VolcanoEdifice.polarNoise(Math.IEEEremainder(ang, Math.PI * 2), 0.0, 400.0, (int) (c.phaseC * 4096) + 7919 * salt, 1.0, 400.0 / waves);
    }

    /** How far the rim stands on a bearing, as a share of the crater's radius. An island's cone keeps to its own round summit. */
    static double rim(Ctx c, double ang) {
        double r = 1.0 + RIM_LONG * Math.cos(2.0 * (ang - c.phaseA)) + RIM_BROAD * round(c, ang, 1.2, 1)
                + RIM_FINE * round(c, ang, 3.6, 2) + RIM_NOTCH * round(c, ang, 9.0, 7);
        return c.isle != null ? 0.8 * r : r;
    }

    /** The bearing of the rim's low side. */
    static double lowSide(Ctx c) {
        return c.phaseB;
    }

    /** How many blocks the rim lies under the summit on a bearing: down on the low side, worn here and there on the rest. */
    static double drop(Ctx c, double ang) {
        if (c.isle != null) return 0.0;
        double off = Math.abs(Math.IEEEremainder(ang - lowSide(c), Math.PI * 2)) / LOW_WIDTH;
        double low = off >= 1.0 ? 0.0 : (1.0 - off * off) * (1.0 - off * off);
        double worn = Math.max(0.0, 0.5 + 0.5 * round(c, ang, 2.6, 3));
        return VolcanoSummit.funnelDepth(c) * Math.min(LOWEST, LOW_SIDE * low + WORN * worn);
    }

    /**
     * How much lower the cone's top is at a column than an even rim's would be, blocks: the rim's own drop at the rim, less
     * towards the middle (the pit is cut there later) and running out down the flank.
     */
    static double lowered(Ctx c, double ang, double dist, double innerR) {
        if (dist <= innerR) return drop(c, ang) * dist / Math.max(1.0, innerR);
        double out = (dist - innerR) / (HOLLOW * c.craterR);
        return out >= 1.0 ? 0.0 : drop(c, ang) * (1.0 - out) * (1.0 - out);
    }

    /** How far a column is out past the lake's shore, blocks; under nought on the lake. */
    static double past(Ctx c, int dx, int dz) {
        double low = lowSide(c), aside = ASIDE * c.craterR;
        double lx = dx - Math.cos(low) * aside, lz = dz - Math.sin(low) * aside, ang = Math.atan2(lz, lx);
        double shore = VolcanoSummit.funnelPoolR(c) * (1.0 + SHORE_BROAD * round(c, ang, 1.3, 4) + SHORE_FINE * round(c, ang, 4.2, 5));
        double bays = Math.min(1.5, c.craterR / 40.0);
        return Math.hypot(lx, lz) - shore + bays * (SHORE_BAYS * ValueNoise.noise(c.x + dx - 57, c.z + dz + 229, 15.0 * Math.max(0.5, bays))
                + SHORE_POINTS * ValueNoise.noise(c.x + dx + 151, c.z + dz + 83, 5.0));
    }

    /** How far down the pit is at a column, blocks under the summit's level, 0 to the pit's depth; {@link #OUTSIDE} past its rim. */
    static int depth(Ctx c, int dx, int dz) {
        double dist = Math.hypot(dx, dz), ang = Math.atan2(dz, dx), rim = c.craterR * rim(c, ang);
        if (dist > rim) return OUTSIDE;
        int floor = VolcanoSummit.funnelDepth(c);
        double past = past(c, dx, dz), u = dist / rim, high = drop(c, ang);
        if (lake(c, dx, dz)) return floor;
        // The wall falls from the rim to the lake's level: hollow on one bearing, standing out on the next, so no ring
        // of it runs all the way round.
        double inner = VolcanoSummit.funnelPoolR(c) / (double) c.craterR * 0.9;
        double t = Math.min(1.0, (1.0 - u) / (1.0 - inner)), bend = 1.0 + 0.45 * round(c, ang, 1.2, 6);
        double down = high + (floor - high) * Math.pow(t, bend);
        down += 1.7 * 4.0 * t * (1.0 - t) * ValueNoise.noise(c.x + dx + 311, c.z + dz - 173, 6.0);
        // Never a shelf hung over the lake: up from its shore no gentler than a bank of broken rock.
        down = Math.max(down, floor - Math.max(0.0, past) * SHORE_WALL - 0.5);
        return Math.max(0, Math.min(floor, (int) Math.round(down)));
    }

    /** Whether a column of the pit is the lake's. */
    static boolean lake(Ctx c, int dx, int dz) {
        if (past(c, dx, dz) > 0.0) return false;
        if (Math.hypot(dx, dz) < 0.4 * c.craterR) return true;
        // Never up to the rim, nor to a notch of it beside the column: rock on every side holds the lake.
        return inside(c, dx + BANK, dz) && inside(c, dx - BANK, dz) && inside(c, dx, dz + BANK) && inside(c, dx, dz - BANK);
    }

    private static boolean inside(Ctx c, int dx, int dz) {
        return Math.hypot(dx, dz) < 0.95 * c.craterR * rim(c, Math.atan2(dz, dx));
    }

    /** The farthest column of the pit from the middle. */
    static int reach(Ctx c) {
        return (int) Math.ceil(c.craterR * RIM_MOST) + 1;
    }

    /** What the pit's wall is of at a block: the lava beds and ash of the cone it is cut through, still hot in cracks near the lake. */
    static BlockState wall(Ctx c, int x, int y, int z) {
        int floorY = c.summitY - VolcanoSummit.funnelDepth(c);
        double n = ValueNoise.noise(x, z, 9.0);
        double past = past(c, x - c.x, z - c.z);
        long h = SeedHash.hash(Double.doubleToLongBits(c.phaseA), x, z, y);
        if (y <= floorY + 3 && past < 5.0 && ValueNoise.noise(x + 97, z - 41, 3.0) > 0.25 && (h & 3) != 0) return Blocks.MAGMA_BLOCK.defaultBlockState();
        // Beds a few blocks thick, dipping a little and none of one block all through.
        int bed = Math.floorMod((int) Math.floor((y + 1.6 * n + 0.03 * (x - c.x)) / 2.5), 5);
        if ((h >>> 8 & 7) == 0) bed = (int) (h >>> 12 & 3);
        return (switch (bed) {
            case 0, 3 -> Blocks.BASALT;
            case 1 -> Blocks.TUFF;
            case 4 -> Blocks.ANDESITE;
            default -> Blocks.BLACKSTONE;
        }).defaultBlockState();
    }

    /** Cuts the pit in a part of one row of columns, from the summit down, and lays the rock its wall shows. */
    static void carve(ServerLevel level, Ctx c, int dx, int fromZ, int toZ) {
        int floor = VolcanoSummit.funnelDepth(c), floorY = c.summitY - floor;
        boolean molten = moltenLake(c);
        for (int dz = fromZ; dz <= toZ; dz++) {
            int down = depth(c, dx, dz);
            if (down == OUTSIDE) continue;
            int x = c.x + dx, z = c.z + dz, top = c.summitY - down;
            for (int y = c.summitY; y > top; y--) VolcanoSummit.clearNatural(level, new BlockPos(x, y, z));
            BlockPos p = new BlockPos(x, top, z);
            if (lake(c, dx, dz)) {
                VolcanoSummit.setRock(level, p.below(), Blocks.BASALT.defaultBlockState());
                VolcanoSummit.setRock(level, p, molten ? melt(c, x, z, MoltenLavaBlock.OPEN) : Blocks.LAVA.defaultBlockState());
                c.molten.add(p);
                continue;
            }
            // Down as far as the lowest column beside it bares it.
            int bared = 0;
            for (int k = 0; k < 4; k++) {
                int d = depth(c, dx + (k == 0 ? 1 : k == 1 ? -1 : 0), dz + (k == 2 ? 1 : k == 3 ? -1 : 0));
                if (d != OUTSIDE) bared = Math.max(bared, d - down);
            }
            for (int y = top; y >= Math.max(floorY, top - bared); y--) VolcanoSummit.setRock(level, new BlockPos(x, y, z), wall(c, x, y, z));
        }
    }

    /** The lake's block at a column in one of its looks: a whole block of molten lava. */
    static BlockState melt(Ctx c, int x, int z, int look) {
        return ModBlocks.MOLTEN_LAVA.get().defaultBlockState().setValue(MoltenLavaBlock.LAYERS, 8).setValue(MoltenLavaBlock.STAGE, look);
    }

    /**
     * How many columns each of a lake's is from its shore, 1 at the shore, one more than the widest shore of crust where
     * it is farther than that; in the order of {@code cells}.
     */
    static byte[] edges(List<BlockPos> cells) {
        it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap away = new it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap(cells.size() * 2);
        for (BlockPos p : cells) away.put(LavaLakes.col(p.getX(), p.getZ()), 0);
        List<BlockPos> ring = new ArrayList<>();
        for (BlockPos p : cells) {
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                if (away.containsKey(LavaLakes.col(p.getX() + d.getStepX(), p.getZ() + d.getStepZ()))) continue;
                away.put(LavaLakes.col(p.getX(), p.getZ()), 1);
                ring.add(p);
                break;
            }
        }
        for (int e = 2; e <= LakeLook.SHORE_MOST && !ring.isEmpty(); e++) {
            List<BlockPos> next = new ArrayList<>();
            for (BlockPos p : ring) {
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    BlockPos n = p.relative(d);
                    long k = LavaLakes.col(n.getX(), n.getZ());
                    if (!away.containsKey(k) || away.get(k) != 0) continue;
                    away.put(k, e);
                    next.add(n);
                }
            }
            ring = next;
        }
        byte[] out = new byte[cells.size()];
        for (int i = 0; i < out.length; i++) {
            int e = away.get(LavaLakes.col(cells.get(i).getX(), cells.get(i).getZ()));
            out[i] = (byte) (e == 0 ? LakeLook.SHORE_MOST + 1 : e);
        }
        return out;
    }

    /**
     * Hands the lake the volcano was built with to the lasting ones ({@link LavaLakes}), its plates and its shore laid on
     * it: one the ground was rebuilt over is let go first. After its core is planted, which seats the vent's own block.
     */
    static void keepLake(ServerLevel level, Ctx c) {
        if (!moltenLake(c) || c.vent == null || c.molten.isEmpty()) return;
        List<BlockPos> cells = new ArrayList<>(new java.util.LinkedHashSet<>(c.molten));
        long seed = SeedHash.hash(level.getSeed(), c.x, c.z, 0x4A9EL);
        double dirX = Math.cos(lowSide(c)), dirZ = Math.sin(lowSide(c));
        byte[] edge = edges(cells);
        long[] tops = new long[cells.size()];
        int[] beds = new int[cells.size()];
        double seconds = level.getGameTime() / 20.0;
        int rim = LakeLook.rimFor(cells.size());
        for (int i = 0; i < tops.length; i++) {
            BlockPos p = cells.get(i);
            tops[i] = p.asLong();
            beds[i] = p.getY() * 8;
            VolcanoSummit.setRock(level, p, melt(c, p.getX(), p.getZ(),
                    LakeLook.look(p.getX(), p.getZ(), c.vent.getX(), c.vent.getZ(), seconds, dirX, dirZ, edge[i], seed, rim)));
        }
        LavaLakes.release(level, c.vent.getX(), c.vent.getZ(), false, 0);
        LavaLakes.add(level, c.vent.getX(), c.vent.getZ(), dirX, dirZ, seed, tops, edge, beds, LakeRule.MOLTEN, 0L);
    }
}
