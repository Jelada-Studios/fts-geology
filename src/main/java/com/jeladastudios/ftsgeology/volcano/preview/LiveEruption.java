package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * An eruption whose scene is not taken up again from the aftermath's record (a Plinian one, and a caldera's not kept:
 * EruptionProfile.resumesFromAftermath false), kept just while its scene runs, so that a server stopped in the middle
 * takes it up again where it was, as what it is, its cloud, its bombs and its current going on (a caldera's comes back
 * through CalderaAftermath's record). One a level. The land a Plinian one did not reach while it ran is finished after
 * by CalderaAftermath, which keeps it too (plinianAftermath); its summit by SummitBlast, which keeps its own record.
 */
final class LiveEruption {
    private LiveEruption() {}

    /** An eruption begun: kept until it ends or is stopped. */
    static void begin(ServerLevel level, CalderaPreviewPacket p) {
        Store s = Store.of(level);
        s.scene = p;
        s.natural = false;
        s.setDirty();
    }

    /**
     * The eruption just begun is a volcano's own Plinian one (not a command's): only the server console stops it, and
     * no other eruption cuts it off (CalderaPreview.naturalLive). Kept with it across a restart.
     */
    static void markNatural(ServerLevel level, CalderaPreviewPacket p) {
        Store s = Store.of(level);
        if (s.scene != null && s.scene.equals(p)) {
            s.natural = true;
            s.setDirty();
        }
    }

    /** The eruption kept for this level if it is still within its scene, taken up again yet or not; null if none. */
    static CalderaPreviewPacket live(ServerLevel level) {
        CalderaPreviewPacket p = Store.of(level).scene;
        return p != null && within(p, level.getGameTime()) ? p : null;
    }

    /** Whether the eruption running in this level is a volcano's own Plinian one ({@link #markNatural}). */
    static boolean natural(ServerLevel level) {
        Store s = Store.of(level);
        return s.natural && s.scene != null && within(s.scene, level.getGameTime());
    }

    static boolean within(CalderaPreviewPacket p, long now) {
        return now >= p.startTick() && now - p.startTick() < p.profile().duration();
    }

    /** It ended, was stopped or cut off: nothing to take up again. */
    static void end(ServerLevel level, CalderaPreviewPacket p) {
        Store s = Store.of(level);
        if (s.scene != null && (p == null || s.scene.equals(p))) {
            s.scene = null;
            s.natural = false;
            s.setDirty();
        }
    }

    /** The eruption to take up again in this level, still within its scene; null if none. */
    static CalderaPreviewPacket resume(ServerLevel level) {
        Store s = Store.of(level);
        CalderaPreviewPacket p = s.scene;
        if (p == null) return null;
        long now = level.getGameTime();
        if (!within(p, now)) {
            end(level, p);
            return null;
        }
        return p;
    }

    static final class Store extends SavedData {
        CalderaPreviewPacket scene;
        /** Whether {@link #scene} is a volcano's own Plinian eruption. */
        boolean natural;

        static Store of(ServerLevel level) {
            return level.getDataStorage().computeIfAbsent(new SavedData.Factory<>(Store::new, Store::load), "fts_geology_live_eruption");
        }

        static Store load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            Store s = new Store();
            if (!tag.contains("Origin")) return s;
            EruptionProfile.Kind kind;
            try {
                kind = EruptionProfile.Kind.valueOf(tag.getString("Kind"));
            } catch (IllegalArgumentException e) {
                return s;
            }
            s.scene = new CalderaPreviewPacket(net.minecraft.resources.ResourceLocation.parse(tag.getString("Dimension")),
                    BlockPos.of(tag.getLong("Origin")), tag.getLong("Start"), tag.getLong("Seed"), tag.getFloat("WindX"),
                    tag.getFloat("WindZ"), true, tag.getFloat("RingScale"), tag.getFloat("RingTurn"), tag.getFloat("Bombs"),
                    marks(tag), kind, tag.getInt("VentDrop"));
            s.natural = tag.getBoolean("Natural");
            return s;
        }

        /** The bombs marked by hand for it, as BombMarks keeps them. */
        private static java.util.List<CalderaPreviewPacket.Mark> marks(CompoundTag tag) {
            java.util.List<CalderaPreviewPacket.Mark> out = new java.util.ArrayList<>();
            for (net.minecraft.nbt.Tag t : tag.getList("Marks", net.minecraft.nbt.Tag.TAG_COMPOUND)) {
                CompoundTag e = (CompoundTag) t;
                out.add(new CalderaPreviewPacket.Mark(e.getInt("X"), e.getInt("Y"), e.getInt("Z"), e.getFloat("Size"),
                        e.getFloat("Seconds")));
            }
            return out;
        }

        @Override
        public CompoundTag save(CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
            if (scene == null) return tag;
            tag.putString("Dimension", scene.dimension().toString());
            tag.putLong("Origin", scene.origin().asLong());
            tag.putLong("Start", scene.startTick());
            tag.putLong("Seed", scene.seed());
            tag.putFloat("WindX", scene.windX());
            tag.putFloat("WindZ", scene.windZ());
            tag.putFloat("RingScale", scene.ringScale());
            tag.putFloat("RingTurn", scene.ringTurn());
            tag.putFloat("Bombs", scene.bombAmount());
            tag.putString("Kind", scene.kind().name());
            tag.putInt("VentDrop", scene.ventDrop());
            if (natural) tag.putBoolean("Natural", true);
            net.minecraft.nbt.ListTag list = new net.minecraft.nbt.ListTag();
            for (CalderaPreviewPacket.Mark m : scene.marks()) {
                CompoundTag e = new CompoundTag();
                e.putInt("X", m.x());
                e.putInt("Y", m.y());
                e.putInt("Z", m.z());
                e.putFloat("Size", m.size());
                e.putFloat("Seconds", m.seconds());
                list.add(e);
            }
            tag.put("Marks", list);
            return tag;
        }
    }
}
