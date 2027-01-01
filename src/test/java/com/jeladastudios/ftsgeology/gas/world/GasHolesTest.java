// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.gas.world;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** The holes open into the gas fields come back with the world. */
class GasHolesTest {

    @Test
    void anOpenHoleComesBackAsItWas() {
        long at = BlockPos.asLong(100, 12, -7);
        CompoundTag hole = new CompoundTag();
        hole.putLong("At", at);
        hole.putLong("Field", 42L);
        hole.putDouble("Atm", 7.5);
        hole.putDouble("Sour", 0.1);
        hole.putBoolean("Hydrogen", true);
        ListTag holes = new ListTag();
        holes.add(hole);
        CompoundTag tag = new CompoundTag();
        tag.put("Holes", holes);
        GasFields.Fields f = GasFields.Fields.load(tag);
        assertTrue(f.holes.containsKey(at));
        assertEquals(holes, f.save(new CompoundTag()).get("Holes"));
        assertFalse(GasFields.Fields.load(new CompoundTag()).save(new CompoundTag()).contains("Holes"), "a world from before");
        GasFields.clear();
    }
}
