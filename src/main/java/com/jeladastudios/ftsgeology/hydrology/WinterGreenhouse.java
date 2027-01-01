// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.hydrology;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/**
 * Fields kept by a hot spring's warmth through the winter (hotSpringGreenhouse), as Iceland's greenhouses are kept by
 * its geothermal water and Hveragerdi grows bananas for it: a crop within {@link #REACH} blocks of a hot spring's bed,
 * grows when Serene Seasons' winter would stop it. (Snow does not lie on tilled soil or crops in any case, and the
 * spring's own thaw clears its pool's edge.)
 *
 * <p>The season stops a crop before the game's own growth is even asked, so from late autumn to the end of winter each
 * bed tends the fields round it itself ({@link #tend}), every five seconds a share of its ground as the game's own
 * random ticks would, growing a crop there as often as it grows in summer; where a wide pool's beds overlap, one of
 * them tends a column. The beds tell this where they are as they tick, so tending asks a map, never the blocks round
 * it. Without Serene Seasons there is no winter to keep off, and this changes nothing.</p>
 *
 * <p>A room heated by radiators off a geothermal source (round 277) is kept the same way: {@link #warms} also asks the
 * radiators' own map, so a volcanic winter does not slow the crops in it, with Serene Seasons or without; the seasons'
 * own winter is kept off it by the radiators' exchangers (heating/HeatedCrops), which leave to a bed the crops it
 * tends itself ({@link #bedTends}).</p>
 */
public final class WinterGreenhouse {

    private WinterGreenhouse() {}

    /** How far round a hot spring's bed its warmth keeps a field, blocks across. */
    public static final int REACH = 8;
    /**
     * How far under a field a bed may lie and still warm it, blocks (the bed is the pool's floor, a funnel's foot
     * deep under its water, and the warmth rises); a field over it may be at most {@link #ABOVE} under it.
     */
    public static final int BELOW = 16, ABOVE = 4;
    /** A bed not heard from in this long, ticks, is taken as gone (unloaded, cooled, dug out). */
    static final long STALE = 600;


    /** Beds heard from lately, by level and chunk: packed position to the game time it last ticked. */
    private static final Map<ServerLevel, Map<Long, Map<Long, Long>>> BEDS = new java.util.WeakHashMap<>();

    /** A hot spring's bed is here and warm now (HotSpringBlockEntity, every five seconds). */
    public static void bed(ServerLevel level, BlockPos pos) {
        long now = level.getGameTime();
        Map<Long, Map<Long, Long>> chunks = BEDS.computeIfAbsent(level, k -> new HashMap<>());
        // The beds gone or unloaded since are let go, all of the level's once in a while.
        if (now >= sweepAt || sweepAt - now > SWEEP_EVERY) {
            sweepAt = now + SWEEP_EVERY;
            for (Map<Long, Map<Long, Long>> there : BEDS.values()) {
                for (Map<Long, Long> beds : there.values()) beds.values().removeIf(t -> now - t > STALE);
                there.values().removeIf(Map::isEmpty);
            }
        }
        chunks.computeIfAbsent(net.minecraft.world.level.ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4), k -> new HashMap<>())
                .put(pos.asLong(), now);
    }

    /** Ticks between the looks for beds not heard from, and when the next is due. */
    private static final int SWEEP_EVERY = 6000;
    private static long sweepAt;

    /** Whether this bed is the one to tend a place: no other warm bed reaching it has a lower packed position. */
    static boolean owner(ServerLevel level, BlockPos bed, BlockPos pos) {
        Map<Long, Map<Long, Long>> chunks = BEDS.get(level);
        if (chunks == null) return true;
        long now = level.getGameTime(), me = bed.asLong();
        for (int cx = (pos.getX() - REACH) >> 4; cx <= (pos.getX() + REACH) >> 4; cx++) {
            for (int cz = (pos.getZ() - REACH) >> 4; cz <= (pos.getZ() + REACH) >> 4; cz++) {
                Map<Long, Long> beds = chunks.get(net.minecraft.world.level.ChunkPos.asLong(cx, cz));
                if (beds == null) continue;
                for (var e : beds.entrySet()) {
                    if (e.getKey() < me && now - e.getValue() <= STALE && within(BlockPos.of(e.getKey()), pos)) return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether a place is kept warm through a winter, the seasons' or a volcanic one: a hot radiator reaches it
     * (heatingGreenhouse, round 277: a room heated from a geothermal source is a greenhouse, glass or not), or a warm
     * hot spring's bed does ({@link #bedWarms}). Asks the maps the radiators' exchangers and the beds keep as they
     * tick, never the blocks round the place, and needs no other mod.
     */
    public static boolean warms(ServerLevel level, BlockPos pos) {
        if (com.jeladastudios.ftsgeology.heating.HeatedCrops.warmsCrop(level, pos)) return true;
        return bedWarms(level, pos);
    }

    /**
     * Whether a warm hot spring's bed reaches a place now (hotSpringGreenhouse). Asks the map the beds keep as they
     * tick, never the blocks round the place.
     */
    public static boolean bedWarms(ServerLevel level, BlockPos pos) {
        if (!GeyserConfig.HOT_SPRING_GREENHOUSE.get()) return false;
        return bedNear(level, pos);
    }

    /**
     * Whether a warm hot spring's bed reaches a place now, whatever the fields' setting: its pool does not freeze, and
     * a player there is warmed (round 278). Server thread; the map the beds keep as they tick, no block read.
     */
    public static boolean bedNear(ServerLevel level, BlockPos pos) {
        Map<Long, Map<Long, Long>> chunks = BEDS.get(level);
        if (chunks == null) return false;
        long now = level.getGameTime();
        for (int cx = (pos.getX() - REACH) >> 4; cx <= (pos.getX() + REACH) >> 4; cx++) {
            for (int cz = (pos.getZ() - REACH) >> 4; cz <= (pos.getZ() + REACH) >> 4; cz++) {
                Map<Long, Long> beds = chunks.get(net.minecraft.world.level.ChunkPos.asLong(cx, cz));
                if (beds == null) continue;
                for (var e : beds.entrySet()) {
                    if (now - e.getValue() <= STALE && within(BlockPos.of(e.getKey()), pos)) return true;
                }
            }
        }
        return false;
    }

    /** Whether a bed's warmth reaches a place: {@link #REACH} blocks across each way, the bed under it or a little over. */
    static boolean within(BlockPos bed, BlockPos at) {
        int dy = at.getY() - bed.getY();
        return Math.abs(bed.getX() - at.getX()) <= REACH && Math.abs(bed.getZ() - at.getZ()) <= REACH
                && dy <= BELOW && dy >= -ABOVE;
    }


    /** The part of the year, from the start of early spring (Serene Seasons' phase), whose fields a bed tends. */
    static final double FROM = 0.66;

    /** Whether a season's phase (0 to 1 from early spring) is the cold end of the year a bed keeps its fields through. */
    public static boolean cold(double phase) {
        return phase >= FROM && phase < 1.0;
    }

    /** The columns round a bed looked at in a pass of {@code ticks}, to match the game's random ticks at that speed. */
    static int columns(int randomTickSpeed, int ticks) {
        int area = (2 * REACH + 1) * (2 * REACH + 1);
        return (int) Math.min(area, Math.round(area * (double) randomTickSpeed * ticks / 4096.0));
    }

    /**
     * A bed's fields through the cold end of the year (HotSpringBlockEntity, every five seconds): its share of the
     * columns round it as the game's random ticks would pick them, and a crop on a watered field in daylight in them
     * grown a stage by the game's own roll for it.
     */
    public static void tend(ServerLevel level, BlockPos bed) {
        if (!GeyserConfig.HOT_SPRING_GREENHOUSE.get() || !com.jeladastudios.ftsgeology.compat.SereneSeasons.active()) return;
        if (!cold(com.jeladastudios.ftsgeology.compat.SereneSeasons.phase(level))) return;
        if (com.jeladastudios.ftsgeology.compat.SereneSeasons.tropical(level.getBiome(bed))) return;
        int n = columns(level.getGameRules().getInt(net.minecraft.world.level.GameRules.RULE_RANDOMTICKING), 100);
        net.minecraft.util.RandomSource rng = level.getRandom();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int i = 0; i < n; i++) {
            int x = bed.getX() + rng.nextInt(2 * REACH + 1) - REACH, z = bed.getZ() + rng.nextInt(2 * REACH + 1) - REACH;
            var chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) continue;
            int y = chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
            BlockState s = chunk.getBlockState(m.set(x, y, z));
            if (!(s.getBlock() instanceof CropBlock crop) || crop.isMaxAge(s) || !within(bed, m)) continue;
            // A wide pool has several beds: the one placed first of those that reach a column tends it alone.
            if (!owner(level, bed, m)) continue;
            // A heated room's crop Serene Seasons already grows at summer pace (the hook, round 278): not twice.
            if (com.jeladastudios.ftsgeology.heating.HeatedCrops.hooked()
                    && com.jeladastudios.ftsgeology.heating.HeatedCrops.keepsInSeason(level, m)) continue;
            BlockState field = chunk.getBlockState(m.set(x, y - 1, z));
            if (!(field.getBlock() instanceof FarmBlock) || field.getValue(FarmBlock.MOISTURE) == 0) continue;
            m.set(x, y, z);
            if (level.getRawBrightness(m, 0) < 9) continue;
            if (rng.nextDouble() < AlluvialSoil.roll(crop, level, m)) {
                level.setBlock(m, crop.getStateForAge(crop.getAge(s) + 1), Block.UPDATE_CLIENTS);
            }
        }
    }

    /**
     * Whether a hot spring's bed tends this crop itself ({@link #tend}), so a heated room by a spring does not give
     * it its winter's ticks twice (heating/HeatedCrops): a crop that is not fully grown, the top block of its column
     * ({@code onTop}, which is where a bed looks), in the cold end of the year outside the tropics, within a warm bed's
     * reach. The field's water and the light are not asked: where a bed passes over a dry or dark field, a tick would
     * hardly grow the crop either. Map lookups only.
     */
    public static boolean bedTends(ServerLevel level, BlockPos pos, BlockState state, boolean onTop) {
        if (!onTop || !(state.getBlock() instanceof CropBlock crop) || crop.isMaxAge(state)) return false;
        if (!GeyserConfig.HOT_SPRING_GREENHOUSE.get() || !com.jeladastudios.ftsgeology.compat.SereneSeasons.active()) return false;
        if (!cold(com.jeladastudios.ftsgeology.compat.SereneSeasons.phase(level))) return false;
        if (com.jeladastudios.ftsgeology.compat.SereneSeasons.tropical(level.getBiome(pos))) return false;
        return bedWarms(level, pos);
    }
}
