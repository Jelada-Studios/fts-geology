// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.volcano.lava.CraterBook;
import com.jeladastudios.ftsgeology.volcano.lava.LidRule;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Whether a new lava flow's vent stands in a real crater (round 378, the owner's plan item 359-4): a crater lake that
 * crusted over and set to basalt still blows its lid when lava rises under it again, but a flat sheet of set lava
 * elsewhere (an old flow on flat ground, a basalt plain from the generator, the Nether's basalt deltas) is no lid. A
 * crater is known three ways, none of them by reading blocks: the crater of a volcano whose core sits in a loaded chunk
 * near (its own crater radius, as the builder set it), the crater of a chosen large volcano of the world's plan (its
 * plan's crater edge, {@link VolcanoBuilder#inCrater}), and a crater an earlier lava flow poured into, kept in the
 * level's saved data ({@link CraterBook}).
 */
public final class LavaCraters extends SavedData {

    private static final String NAME = GeysersMod.MODID + "_lava_craters";
    /** Chunks round the vent a volcano's core is looked for in. */
    private static final int CORE_CHUNKS = 3;

    private final CraterBook book;

    private LavaCraters(CraterBook book) {
        this.book = book;
    }

    private static LavaCraters of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(t -> new LavaCraters(CraterBook.load(t)),
                () -> new LavaCraters(new CraterBook()), NAME);
    }

    /** A crater a flow pours into: its middle, radius, floor and spill level, in blocks. */
    static void record(ServerLevel level, int x, int z, int r, int floorY, int spillY) {
        LavaCraters c = of(level);
        c.book.add(x, z, r, floorY, spillY);
        c.setDirty();
    }

    /** Whether a vent at {@code (x, z)} with its top at {@code top} stands on the lake of a crater a flow poured into. */
    static boolean recorded(ServerLevel level, int x, int z, int top) {
        return of(level).book.holds(x, z, top);
    }

    /** The crater a flow poured into whose lake a vent at {@code (x, z)} with its top at {@code top} stands on, or null. */
    static CraterBook.Entry entryAt(ServerLevel level, int x, int z, int top) {
        return of(level).book.entryAt(x, z, top);
    }

    /**
     * Whether a vent at {@code (x, z)} is in a known volcano's crater: one whose core sits in a loaded chunk near, or a
     * chosen large volcano of the plan, where its cells are worked out already (never worked out here, on the server's
     * thread). Returns the kind found for the log, or null.
     */
    static String knownCrater(ServerLevel level, int x, int z) {
        int cx0 = x >> 4, cz0 = z >> 4;
        for (int cx = cx0 - CORE_CHUNKS; cx <= cx0 + CORE_CHUNKS; cx++) {
            for (int cz = cz0 - CORE_CHUNKS; cz <= cz0 + CORE_CHUNKS; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof VolcanoCoreBlockEntity core) || core.isRemoved()) continue;
                    var p = core.getBlockPos();
                    if (LidRule.insideCrater(x - p.getX(), z - p.getZ(), core.craterRadius() + 2)) return "core";
                }
            }
        }
        if (!planned(level) || !VolcanoField.readyAround(level, x, z, 0)) return null;
        for (VolcanoField.Site s : VolcanoField.largeAround(level, x, z)) {
            if (VolcanoBuilder.inCrater(level, s, x, z)) return "plan";
        }
        return null;
    }

    /**
     * How alive the volcano is whose crater holds {@code (x, z)} (round 395, {@link com.jeladastudios.ftsgeology.volcano.lava.LakeRule}):
     * a large volcano the world planned there, by its seeded activity ({@link VolcanoActivity#of}); else a volcano's
     * core in loaded chunks near it (one a command put down), dormant when its crater is sealed and active otherwise;
     * {@code null} where no volcano answers for the crater.
     */
    /** Blocks from a planned volcano's centre within which a crater's vent is that volcano's, whatever its crater edge. */
    static final double SUMMIT_REACH = 24.0;

    /**
     * Whether the planned large volcanoes round {@code (x, z)} are worked out, so that {@link #activityAt} can answer by
     * them; when not, they are queued to be, and the answer is the core's or none for now.
     */
    static boolean plannedReady(ServerLevel level, int x, int z) {
        return !planned(level) || VolcanoField.readyAround(level, x, z, 0);
    }

    /**
     * Whether the world's planned large volcanoes stand in this level: the overworld's only. Their cells are cached
     * by position alone, so asked from another dimension they answered with the overworld's volcano there, and a
     * cell worked out with that dimension's ground would have been kept for the overworld.
     */
    static boolean planned(ServerLevel level) {
        return net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension());
    }

    static VolcanoActivity activityAt(ServerLevel level, int x, int z) {
        if (planned(level) && VolcanoField.readyAround(level, x, z, 0)) {
            for (VolcanoField.Site s : VolcanoField.largeAround(level, x, z)) {
                // In its planned crater, or near its summit: a vent on the crater floor stood eleven blocks off the
                // plan's centre, on the plan's crater edge, and was taken for no volcano's (round 395).
                // Near its summit asked first (round 395, E2): the crater test works the volcano's plan out once, on
                // the server's thread, 14 to 24 ms, and a crater vent is almost always that near.
                if (Math.hypot(x - s.x(), z - s.z()) <= SUMMIT_REACH || VolcanoBuilder.inCrater(level, s, x, z)) return s.activity();
            }
        }
        int cx0 = x >> 4, cz0 = z >> 4;
        for (int cx = cx0 - CORE_CHUNKS; cx <= cx0 + CORE_CHUNKS; cx++) {
            for (int cz = cz0 - CORE_CHUNKS; cz <= cz0 + CORE_CHUNKS; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof VolcanoCoreBlockEntity core) || core.isRemoved()) continue;
                    var p = core.getBlockPos();
                    if (LidRule.insideCrater(x - p.getX(), z - p.getZ(), core.craterRadius() + 2)) {
                        return core.sealedCrater() ? VolcanoActivity.DORMANT : VolcanoActivity.ACTIVE;
                    }
                }
            }
        }
        return null;
    }

    /**
     * The kind and magnitude of the volcano whose crater holds {@code (x, z)} (round 395, E2: how its waking balances
     * a deeper crater against a higher lip, {@link com.jeladastudios.ftsgeology.volcano.lava.ConeRule#explosivity}):
     * a planned large volcano's when its cells are worked out, else a core's in loaded chunks near; null where none
     * answers. Never works cells out here.
     */
    record Kind(VolcanoType type, int magnitude) {}

    static Kind kindAt(ServerLevel level, int x, int z) {
        if (planned(level) && VolcanoField.readyAround(level, x, z, 0)) {
            for (VolcanoField.Site s : VolcanoField.largeAround(level, x, z)) {
                if (Math.hypot(x - s.x(), z - s.z()) <= SUMMIT_REACH || VolcanoBuilder.inCrater(level, s, x, z)) {
                    return new Kind(s.type(), s.magnitude());
                }
            }
        }
        int cx0 = x >> 4, cz0 = z >> 4;
        for (int cx = cx0 - CORE_CHUNKS; cx <= cx0 + CORE_CHUNKS; cx++) {
            for (int cz = cz0 - CORE_CHUNKS; cz <= cz0 + CORE_CHUNKS; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof VolcanoCoreBlockEntity core) || core.isRemoved()) continue;
                    var p = core.getBlockPos();
                    if (LidRule.insideCrater(x - p.getX(), z - p.getZ(), core.craterRadius() + 2)) {
                        return new Kind(core.volcanoKind(), core.magnitude());
                    }
                }
            }
        }
        return null;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        return book.save(tag);
    }
}
