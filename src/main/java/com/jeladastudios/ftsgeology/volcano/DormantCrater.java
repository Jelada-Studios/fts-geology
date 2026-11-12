package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.util.ValueNoise;
import com.jeladastudios.ftsgeology.worldgen.SnowCover;
import com.jeladastudios.ftsgeology.worldgen.terrain.ColumnClimate;
import com.jeladastudios.ftsgeology.worldgen.terrain.WorldgenRevision;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import static com.jeladastudios.ftsgeology.volcano.VolcanoPlan.Ctx;

/**
 * How a dormant stratovolcano's crater looks: cold. It was carved as a live one, its walls set with magma, and only the
 * lava was taken away, so it read as an active volcano with its lake gone. Lava now means active and water and green mean
 * extinct; here, dark rock and old oxidised scoria in streaks down the wall, ash or snow on the floor by its height, and
 * bare, sulphur-crusted ground round the fumaroles. The rock goes by noise of the place: a roll per block is the speckle
 * this was written to be rid of.
 */
final class DormantCrater {

    private DormantCrater() {}

    /** How far past the crater's radius it is gone over, how far down each column, and how far round a fumarole is bare. */
    private static final double REACH = 1.3;
    private static final int DOWN = 16, BARE = 3;

    static boolean applies(Ctx c) {
        return c.activity == VolcanoActivity.DORMANT && c.type.summitStyle() == VolcanoType.SummitStyle.FUNNEL_PIT
                && WorldgenRevision.has(WorldgenRevision.DORMANT_CRATERS);
    }

    /** One row of the crater gone over, {@code dx} from its middle. Run after the crater is sealed. */
    static void dressRow(ServerLevel level, Ctx c, int dx) {
        if (!applies(c)) return;
        double reach = c.craterR * REACH;
        int r = (int) Math.ceil(reach), floorY = c.summitY - VolcanoSummit.funnelDepth(c);
        boolean cold = cold(level, c, floorY);
        for (int dz = -r; dz <= r; dz++) {
            if (dx * dx + dz * dz > reach * reach) continue;
            int x = c.x + dx, z = c.z + dz, exposed = 0;
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            int y = c.summitY + 1;
            // Down from over the rim to the first solid block, then on down while the blocks have air beside them.
            while (y > floorY && level.getBlockState(m.set(x, y, z)).isAir()) y--;
            for (int d = 0; d < DOWN && y - d >= floorY - 1; d++) {
                m.set(x, y - d, z);
                if (d > 0 && !besideAir(level, m)) {
                    if (++exposed >= 2) break;
                    continue;
                }
                paint(level, c, m.immutable(), d == 0, cold, floorY);
            }
        }
    }

    /** The ground round the fumaroles, a last step. */
    static void dressVents(ServerLevel level, Ctx c) {
        if (!applies(c)) return;
        for (BlockPos f : c.fumaroles) {
            for (int dx = -BARE; dx <= BARE; dx++) {
                for (int dz = -BARE; dz <= BARE; dz++) {
                    if (dx == 0 && dz == 0 || dx * dx + dz * dz > BARE * BARE) continue;
                    BlockPos p = new BlockPos(f.getX() + dx, f.getY(), f.getZ() + dz);
                    if (!level.getBlockState(p.above()).isAir() || !paintable(level.getBlockState(p))) continue;
                    double n = ValueNoise.noise(p.getX(), p.getZ(), 3.0);
                    VolcanoSummit.setRock(level, p, (n > 0.3 ? ModBlocks.NATIVE_SULFUR.get() : n < -0.3 ? Blocks.CALCITE : Blocks.TUFF).defaultBlockState());
                }
            }
        }
    }

    private static boolean cold(ServerLevel level, Ctx c, int y) {
        BlockPos at = new BlockPos(c.x, y, c.z);
        // By the climate, not by a volcanic winter that happens to be running.
        boolean snows;
        com.jeladastudios.ftsgeology.volcano.preview.WinterGate.building(true);
        try {
            snows = level.getBiome(at).value().coldEnoughToSnow(at);
        } finally {
            com.jeladastudios.ftsgeology.volcano.preview.WinterGate.building(false);
        }
        if (!snows) return false;
        int line = SnowCover.isClimateLine()
                ? ColumnClimate.at(level, c.x, c.z).snowLine(c.x, c.z, level.getSeaLevel())
                : SnowCover.line();
        return y >= line;
    }

    private static boolean besideAir(ServerLevel level, BlockPos p) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (level.getBlockState(p.relative(d)).isAir()) return true;
        }
        return false;
    }

    private static boolean paintable(BlockState s) {
        return !s.isAir() && !s.hasBlockEntity() && s.getFluidState().isEmpty() && !s.is(ModBlocks.STEAM_VENT.get())
                && !s.is(ModBlocks.NATIVE_SULFUR.get()) && !s.is(Blocks.BEDROCK);
    }

    private static void paint(ServerLevel level, Ctx c, BlockPos p, boolean top, boolean cold, int floorY) {
        if (p.getX() == c.x && p.getZ() == c.z || !paintable(level.getBlockState(p))) return;
        boolean floor = top && p.getY() <= floorY + 1;
        VolcanoSummit.setRock(level, p, floor ? floorRock(p, cold) : wallRock(c, p, top, cold));
    }

    private static BlockState floorRock(BlockPos p, boolean cold) {
        double n = ValueNoise.noise(p.getX(), p.getZ(), 7.0);
        if (cold) return (n > -0.45 ? Blocks.SNOW_BLOCK : n > -0.7 ? Blocks.TUFF : Blocks.GRAVEL).defaultBlockState();
        return (n > 0.1 ? Blocks.TUFF : n > -0.3 ? Blocks.GRAVEL : n > -0.6 ? Blocks.BASALT : Blocks.COARSE_DIRT).defaultBlockState();
    }

    private static BlockState wallRock(Ctx c, BlockPos p, boolean top, boolean cold) {
        // Streaks down the wall, drawn out along the way down it rather than round it: bands round it drew rings.
        double ang = Math.atan2(p.getZ() - c.z, p.getX() - c.x);
        int along = (int) Math.round(ang * c.craterR * 1.2);
        double streak = ValueNoise.noise(along, p.getY() / 6, 6.0), patch = ValueNoise.noise3D(p.getX(), p.getY(), p.getZ(), 14.0, 5.0);
        if (cold && top && streak > -0.2) return Blocks.SNOW_BLOCK.defaultBlockState();
        if (streak > 0.3) return (patch > 0.35 ? Blocks.RED_TERRACOTTA : Blocks.BROWN_TERRACOTTA).defaultBlockState();
        if (patch > 0.45) return Blocks.SMOOTH_BASALT.defaultBlockState();
        return (streak < -0.25 ? Blocks.BASALT : Blocks.BLACKSTONE).defaultBlockState();
    }
}
