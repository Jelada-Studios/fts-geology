// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.island;

import com.jeladastudios.ftsgeology.quake.PlayerBuilt;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.worldgen.relief.Relief;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefGround;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Where an island may be born (round 409): over sea floor neither too deep to reach the surface nor too shallow for the
 * sea to matter, with open sea round it, and nowhere near what anyone built. Asked in two passes. The first reads only
 * the generator, off the server thread, and rules most places out before a chunk is made; it knows nothing of what
 * stands in the world. The second looks at the loaded chunks themselves, and nothing is laid before it has passed.
 */
public final class IslandSite {

    private IslandSite() {}

    /**
     * The water over the vent, blocks: at least and at most; and how deep and how shallow its foot may stand. The sea off
     * the relief world's arcs and over its ridges is some 50 to 80 deep: at 34, the most before round 424, hardly an
     * island could rise where they do in nature. One from 66 takes four times the blocks of one from 25.
     */
    public static final int SHALLOW = 12, DEEP = 66, FOOT_DEEP = 76, FOOT_SHALLOW = 5;
    /** How far from its vent an island may reach, blocks: no more chunks than are held for one. */
    private static final double REACH_MOST = 290;

    /** The half width of an island in this depth: what was asked for, less where the sea is deep. */
    static double fitting(double r, int depth) {
        return Math.min(r, (REACH_MOST - 30 - 2.7 * depth) / 1.5);
    }
    /** Open sea: rings of eight points this far out, blocks, and the most of the sixteen on land. */
    private static final int[] OPEN = {500, 1000};
    private static final int LAND_MOST = 2;
    /** How far a search for a place goes, blocks, and between the places it tries. */
    static final int FIND_REACH = 9000, FIND_STEP = 96;
    /** How far a monument's chunks reach from its start, blocks, and a chunk's half on top. */
    private static final int MONUMENT_HALF = 60;
    /** A chunk players spent longer than this in is taken for a place someone lives, ticks. */
    private static final long LIVED_IN = 72000;

    /** Why a place will not do; {@code FINE} where it will. The names, in small letters, are the lang keys' ends. */
    public enum Why { FINE, LAND, SHALLOW, DEEP, FOOT, CLOSED, VOLCANO, SPAWN, BED, BUILT, LIVED, MONUMENT, STANDING }

    /** An answer: why, and the water over the vent where it was read. */
    public record Answer(Why why, int depth) {
        public boolean fine() {
            return why == Why.FINE;
        }
    }

    /** The sea's floor at a column as the generator lays it, blocks over the sea (0: level with its face). */
    private static double floor(ServerLevel level, int x, int z) {
        int sea = level.getSeaLevel();
        if (Relief.active()) return ReliefGround.groundAt(x, z) - sea + 1;
        return level.getChunkSource().getGenerator().getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, level,
                level.getChunkSource().randomState()) - sea;
    }

    /**
     * Whether a column may be sea of a fit depth at all, by the relief world's broad ground alone: a cheap look that keeps
     * the land and the deep out of the draw. Always so in other worlds, which have no such ground to ask.
     */
    static boolean maySea(int x, int z) {
        if (!Relief.active()) return true;
        double h = ReliefGround.coarseAt(x, z) - ReliefGround.SEA + 1;
        return h < -6 && h > -DEEP - 20;
    }

    /** What the first pass reads of a world: the sea's floor at a column, blocks over the sea. */
    interface Floor {
        double at(int x, int z);
    }

    /** The first pass, by the generator alone; cheap questions first. May run off the server thread. */
    public static Answer ask(ServerLevel level, int x, int z, double r) {
        Answer a = ask((bx, bz) -> floor(level, bx, bz), x, z, r);
        if (!a.fine()) return a;
        if (VolcanoField.nearLarge(level, x, z, (int) (2 * r))) return new Answer(Why.VOLCANO, a.depth());
        // The second pass turns down an island whose foot comes to a monument; the deep seas are full of them, and a
        // birth players were told of would end as they came to it.
        int foot = (int) (1.5 * fitting(r, a.depth()) + 2.7 * a.depth() + 30);
        return VolcanoField.monumentDue(level, x, z, foot + MONUMENT_HALF) ? new Answer(Why.MONUMENT, a.depth()) : a;
    }

    /** {@link #ask(ServerLevel, int, int, double)} by the sea floor alone, the great volcanoes left out. */
    static Answer ask(Floor floor, int x, int z, double r) {
        double mid = floor.at(x, z);
        int depth = (int) Math.round(-mid);
        if (mid > -1) return new Answer(Why.LAND, depth);
        if (depth < SHALLOW) return new Answer(Why.SHALLOW, depth);
        if (depth > DEEP) return new Answer(Why.DEEP, depth);
        int odd = 0;
        for (int k = 0; k < 24; k++) {
            double far = r * (k < 8 ? 0.55 : k < 16 ? 1.0 : 1.7), a = Math.PI * 2 * (k % 8) / 8 + (k / 8) * 0.4;
            double f = -floor.at(x + (int) (Math.cos(a) * far), z + (int) (Math.sin(a) * far));
            if (f < FOOT_SHALLOW || k < 16 && f > FOOT_DEEP) odd++;
        }
        if (odd > 1) return new Answer(Why.FOOT, depth);
        int land = 0;
        for (int k = 0; k < 16; k++) {
            double a = Math.PI * 2 * (k % 8) / 8 + (k < 8 ? 0 : Math.PI / 8);
            int far = OPEN[k / 8];
            if (floor.at(x + (int) (Math.cos(a) * far), z + (int) (Math.sin(a) * far)) > -2 && ++land > LAND_MOST) {
                return new Answer(Why.CLOSED, depth);
            }
        }
        return new Answer(Why.FINE, depth);
    }

    /** Whether it lies too near the world's spawn or the bed of someone here; {@code keep}: how near is too near. */
    public static Why people(ServerLevel level, int x, int z, int keep) {
        BlockPos s = level.getSharedSpawnPos();
        if (Math.hypot(s.getX() - x, s.getZ() - z) < keep) return Why.SPAWN;
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            BlockPos bed = p.getRespawnPosition();
            if (bed != null && p.getRespawnDimension() == level.dimension() && Math.hypot(bed.getX() - x, bed.getZ() - z) < keep) return Why.BED;
        }
        return Why.FINE;
    }

    /** How far off a player an island is born by itself, blocks: at least and at most. */
    static final int OFF = 900, OFF_MOST = 4000;
    /** Places strewn in one throw, and the most of them whose sea floor is read. */
    private static final int STREWN = 800, ASKED = 160;

    /** A circle no birth may fall in. */
    record Shun(int x, int z, double r) {}

    /** A place drawn for a birth, the water over it, and what bears an island there. */
    record Drawn(int x, int z, int depth, IslandSetting.Kind kind) {}

    /** What a throw asks of the world: the setting at a column, and whether its sea will do. */
    interface World {
        IslandSetting.Reading setting(int x, int z);

        Answer sea(int x, int z);
    }

    /**
     * A place for an island to be born by itself (round 424): some hundred places strewn by chance {@link #OFF} to
     * {@link #OFF_MOST} blocks round a point, the nearer ground as thickly as the farther by distance, drawn one after
     * another by how likely an island is there ({@link IslandSetting}), the first whose sea will do taken. Null where none
     * of them does: no such sea lies within reach. Off the server thread; {@code stop} ends it early.
     */
    static Drawn draw(World world, int px, int pz, java.util.List<Shun> shun, java.util.function.DoubleSupplier random,
                      java.util.function.BooleanSupplier stop) {
        int[] xs = new int[STREWN], zs = new int[STREWN];
        double[] weight = new double[STREWN];
        IslandSetting.Kind[] kind = new IslandSetting.Kind[STREWN];
        next:
        for (int i = 0; i < STREWN; i++) {
            double a = random.getAsDouble() * 2 * Math.PI, d = OFF + random.getAsDouble() * (OFF_MOST - OFF);
            int x = xs[i] = px + (int) (Math.cos(a) * d), z = zs[i] = pz + (int) (Math.sin(a) * d);
            if (stop.getAsBoolean()) return null;
            for (Shun s : shun) if (Math.hypot(s.x() - x, s.z() - z) < s.r()) continue next;
            IslandSetting.Reading r = world.setting(x, z);
            weight[i] = r.weight();
            kind[i] = r.kind();
        }
        int asked = 0;
        for (int i : IslandSetting.drawn(weight, random)) {
            if (++asked > ASKED || stop.getAsBoolean()) return null;
            Answer a = world.sea(xs[i], zs[i]);
            if (a.fine()) return new Drawn(xs[i], zs[i], a.depth(), kind[i]);
        }
        return null;
    }

    /**
     * The nearest place that will do, on a widening square of places round a point; null with none within
     * {@link #FIND_REACH}. Off the server thread; {@code stop} ends it early.
     */
    public static int[] find(ServerLevel level, int px, int pz, double r, int keep, java.util.function.BooleanSupplier stop) {
        BlockPos s = level.getSharedSpawnPos();
        for (int ring = 0; ring * FIND_STEP <= FIND_REACH; ring++) {
            // Closely spaced near by, wider further out: the nearest place matters less there than the time.
            int each = ring < 20 ? 1 : ring < 50 ? 2 : 4;
            if (ring % each != 0) continue;
            int[] best = null;
            double near = 1e18;
            for (int i = -ring; i <= ring; i += each) {
                for (int side = 0; side < (ring == 0 ? 1 : 4); side++) {
                    int a = side < 2 ? i : side == 2 ? -ring : ring, b = side == 0 ? -ring : side == 1 ? ring : i;
                    int x = px + a * FIND_STEP, z = pz + b * FIND_STEP;
                    if (stop.getAsBoolean()) return null;
                    if (Math.hypot(s.getX() - x, s.getZ() - z) < keep) continue;
                    double d = Math.hypot(x - px, z - pz);
                    if (d >= near || !ask(level, x, z, r).fine()) continue;
                    near = d;
                    best = new int[]{x, z};
                }
            }
            if (best != null) return best;
        }
        return null;
    }

    /**
     * The second pass, in the world, over one loaded chunk of the island's square: what someone built, lives in or keeps
     * there, an ocean monument, and anything that stands out of the sea. {@code foot} blocks round the vent count, and
     * for what players placed 64 more; {@code depth}: the water over the vent.
     */
    static Why look(ServerLevel level, LevelChunk chunk, int x, int z, double foot, int depth) {
        double far = Math.hypot(chunk.getPos().getMiddleBlockX() - x, chunk.getPos().getMiddleBlockZ() - z) - 11;
        if (PlayerBuilt.anyIn(level, chunk.getPos().x, chunk.getPos().z)) return Why.BUILT;
        if (far > foot) return Why.FINE;
        int buried = level.getSeaLevel() - depth - 6;
        for (BlockEntity be : chunk.getBlockEntities().values()) {
            var s = be.getBlockState();
            String from = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getNamespace();
            // A wreck's chest and a ruin's hidden finds are the sea's own; so are this mod's seamounts and vents.
            // Nor does what lies buried under the sea floor matter: the island only stands on it (a dungeon, a mine).
            if (be.getBlockPos().getY() < buried || s.is(Blocks.SPAWNER)) continue;
            if (from.equals(com.jeladastudios.ftsgeology.GeysersMod.MODID) || s.is(Blocks.CHEST) || s.is(Blocks.SUSPICIOUS_SAND)
                    || s.is(Blocks.SUSPICIOUS_GRAVEL)) continue;
            com.jeladastudios.ftsgeology.GeysersMod.LOGGER.info("SEA_ISLAND site: {} at {}", s, be.getBlockPos());
            return Why.BUILT;
        }
        if (chunk.getInhabitedTime() > LIVED_IN) return Why.LIVED;
        for (var s : chunk.getAllReferences().keySet()) {
            if (s.type() == net.minecraft.world.level.levelgen.structure.StructureType.OCEAN_MONUMENT) return Why.MONUMENT;
        }
        int dry = 0, sea = level.getSeaLevel();
        for (int i = 0; i < 256; i += 5) {
            if (chunk.getHeight(Heightmap.Types.WORLD_SURFACE, i & 15, i >> 4) > sea + 1) dry++;
        }
        return dry > 6 ? Why.STANDING : Why.FINE;
    }
}
