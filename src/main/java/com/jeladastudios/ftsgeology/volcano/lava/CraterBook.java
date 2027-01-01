// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.lava;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;

/**
 * The craters lava flows have poured into (round 378, the owner's plan item 359-4): each one's middle, radius, floor
 * and spill level, in blocks. A crater a flow filled to its brim has no pit left, and once its lake has set to basalt
 * its face is a flat sheet of set lava, as an old flow on flat ground or a basalt plain is; the book tells the one from
 * the others, so that a new flow in the crater still blows its lid apart ({@link LidRule#lakeUnder}). Kept in the
 * level's saved data ({@code LavaCraters}), so it outlives a restart; small: one entry a crater, the oldest let go past
 * {@link #MOST}.
 *
 * <p>Pure, so that the tests can ask it and save it.</p>
 */
public final class CraterBook {

    /** Craters kept at most. */
    public static final int MOST = 512;
    /** Blocks a vent's top may stand over the crater's spill level and still be on its lake (a mound of set lava). */
    public static final int RISE = 3;

    /** One crater: its middle, its radius, its floor and its spill level, in blocks. */
    public record Entry(int x, int z, int r, int floorY, int spillY) {
        /** Whether a vent at {@code (vx, vz)} whose top is at {@code top} stands on this crater's lake. */
        boolean holds(int vx, int vz, int top) {
            return LidRule.insideCrater(vx - x, vz - z, r) && top >= floorY - 1 && top <= spillY + RISE;
        }
    }

    private final List<Entry> entries = new ArrayList<>();

    /** A crater poured into; one recorded before with its middle within its radius is replaced. */
    public void add(int x, int z, int r, int floorY, int spillY) {
        entries.removeIf(e -> LidRule.insideCrater(e.x - x, e.z - z, Math.max(e.r, r)));
        entries.add(new Entry(x, z, Math.max(1, r), floorY, spillY));
        while (entries.size() > MOST) entries.remove(0);
    }

    /** Whether a vent at {@code (x, z)} with its top at {@code top} stands on the lake of a crater in the book. */
    public boolean holds(int x, int z, int top) {
        for (Entry e : entries) {
            if (e.holds(x, z, top)) return true;
        }
        return false;
    }

    /** The crater in the book whose lake a vent at {@code (x, z)} with its top at {@code top} stands on, or null. */
    public Entry entryAt(int x, int z, int top) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            if (entries.get(i).holds(x, z, top)) return entries.get(i);
        }
        return null;
    }

    public int size() {
        return entries.size();
    }

    public CompoundTag save(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Entry e : entries) {
            CompoundTag t = new CompoundTag();
            t.putInt("X", e.x);
            t.putInt("Z", e.z);
            t.putInt("R", e.r);
            t.putInt("Floor", e.floorY);
            t.putInt("Spill", e.spillY);
            list.add(t);
        }
        tag.put("Craters", list);
        return tag;
    }

    public static CraterBook load(CompoundTag tag) {
        CraterBook b = new CraterBook();
        ListTag list = tag.getList("Craters", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag t = list.getCompound(i);
            b.entries.add(new Entry(t.getInt("X"), t.getInt("Z"), t.getInt("R"), t.getInt("Floor"), t.getInt("Spill")));
        }
        return b;
    }
}
