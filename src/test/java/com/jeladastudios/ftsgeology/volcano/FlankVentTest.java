// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity.Answer;
import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity.Phase;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.testworld.FakeLevel;
import com.jeladastudios.ftsgeology.testworld.TestBoot;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.List;
import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An eruption from a volcano's flank (round 418), run whole on a shield in memory ({@link FakeLevel}). */
@ExtendWith(TestBoot.class)
class FlankVentTest {

    private static final int TOP = 100, BASE = 72, CRATER = 6, FOOT = 146;
    /** A shield 28 blocks high, its foot 146 blocks out, its crater four deep. */
    private static final IntBinaryOperator SHIELD = (x, z) -> {
        double r = Math.hypot(x, z);
        return r < CRATER ? TOP - 4 : (int) Math.round(Math.max(BASE, TOP - (r - CRATER) * (TOP - BASE) / (FOOT - CRATER)));
    };
    private static final BlockPos AT = new BlockPos(0, TOP - 6, 0);

    @TempDir
    File dir;
    private FakeLevel l;
    private VolcanoCoreBlockEntity core;

    @BeforeEach
    void aShield() {
        GeyserConfig.VOLCANO_LAVA_BUDGET.set(24);
        GeyserConfig.LAVA_FLOW_MODEL.set(true);
        GeyserConfig.VOLCANO_FLANK_SHARE.set(0.5);
        GeyserConfig.VOLCANO_RUMBLE_TICKS.set(600);
        GeyserConfig.LAVA_REACH_BLOCKS.set(0);
        l = FakeLevel.make(dir, Blocks.STONE.defaultBlockState(), SHIELD);
        l.time = 0;
        l.put(AT.getX(), AT.getY(), AT.getZ(), ModBlocks.VOLCANO_CORE.get().defaultBlockState());
        java.util.ArrayList<BlockPos> lake = new java.util.ArrayList<>();
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                if (x * x + z * z > 18) continue;
                for (int y = AT.getY() + 1; y <= AT.getY() + 4; y++) {
                    l.put(x, y, z, Blocks.LAVA.defaultBlockState());
                    lake.add(new BlockPos(x, y, z));
                }
            }
        }
        core = made(new VolcanoCoreBlockEntity(AT, l.getBlockState(AT)));
        core.setKind(VolcanoType.SHIELD);
        core.setShape(VolcanoType.SHIELD, VolcanoSize.MEDIUM, new BlockPos(0, BASE, 0), TOP);
        core.setMagnitude(20);
        core.setCraterRadius(CRATER);
        core.setMoltenCells(lake);
    }

    private VolcanoCoreBlockEntity made(VolcanoCoreBlockEntity be) {
        be.setLevel(l);
        l.put(be);
        // Its soil is put on record through the server, which there is none of.
        FakeLevel.put(be, VolcanoCoreBlockEntity.class, "soilFiled", true);
        return be;
    }

    @AfterEach
    void clear() {
        LavaFlows.onServerStopped(null);
        com.jeladastudios.ftsgeology.quake.PlayerBuilt.onServerStopped(null);
        GeyserConfig.VOLCANO_LAVA_BUDGET.set(24);
        GeyserConfig.LAVA_REACH_BLOCKS.set(0);
        GeyserConfig.LAVA_FLOW_MODEL.set(true);
        GeyserConfig.VOLCANO_FLANK_SHARE.set(0.5);
    }

    private void tick(int ticks) {
        for (int i = 0; i < ticks; i++) {
            l.time++;
            VolcanoCoreBlockEntity.serverTick(l, AT, l.getBlockState(AT), core);
            for (LavaFlow f : List.copyOf(LavaFlows.FLOWS)) f.tick(60_000_000_000L);
        }
    }

    private int until(Phase p) {
        int n = 0;
        while (core.phase() != p && n < 40_000) {
            tick(1);
            n++;
        }
        assertSame(p, core.phase());
        return n;
    }

    private int lavaIn(int x, int z, int r) {
        int n = 0;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int y = 60; y < 120; y++) if (l.getBlockState(new BlockPos(x + dx, y, z + dz)).is(ModBlocks.MOLTEN_LAVA.get())) n++;
            }
        }
        return n;
    }

    @Test
    void itOpensOnTheFlankPoursThereAndLeavesACone() {
        assertSame(Answer.DONE, core.eruptNow(l, null, true, 20));
        until(Phase.ERUPTING);
        BlockPos v = core.flankVent();
        assertNotNull(v);
        double out = Math.hypot(v.getX(), v.getZ()), down = (TOP - v.getY()) / (double) (TOP - BASE);
        assertTrue(out > CRATER + 0.3 * (FOOT - CRATER) && out < FOOT, "out " + out);
        assertTrue(down > 0.3 && down < 0.85, "down " + down);
        LavaFlow f = LavaFlows.runningAt(l, v.getX(), v.getZ(), 2);
        assertNotNull(f);
        tick(5000);
        assertTrue(f.columns() > 40, "columns " + f.columns());
        assertTrue(lavaIn(v.getX(), v.getZ(), 10) > 8, "lava at the vent " + lavaIn(v.getX(), v.getZ(), 10));
        assertEquals(0, lavaIn(0, 0, 12), "none of it in the crater");
        // Its lake has sunk under its old face, and the vent over the core is lava still.
        assertFalse(l.getBlockState(new BlockPos(0, AT.getY() + 4, 0)).is(Blocks.LAVA));
        assertTrue(l.getBlockState(AT.above()).is(Blocks.LAVA));
        until(Phase.DORMANT);
        assertNull(core.flankVent());
        // Cinders stand over the old slope by the vent, on its uphill side.
        int high = 0;
        for (int dx = -8; dx <= 8; dx++) {
            for (int dz = -8; dz <= 8; dz++) {
                int x = v.getX() + dx, z = v.getZ() + dz, y = SHIELD.applyAsInt(x, z);
                while (!l.getBlockState(new BlockPos(x, y + 1, z)).isAir()) y++;
                high = Math.max(high, y - SHIELD.applyAsInt(x, z));
            }
        }
        assertTrue(high >= 2 && high <= 9, "the cone stands " + high);
        // The lake comes back.
        tick(2000);
        assertTrue(l.getBlockState(new BlockPos(0, AT.getY() + 4, 0)).is(Blocks.LAVA));
        assertFalse(core.saveWithoutMetadata().contains("SunkCells"));
    }

    @Test
    void aRestartInTheMiddleGoesOnAtTheSameVent() {
        core.eruptNow(l, null, true, 20);
        until(Phase.ERUPTING);
        BlockPos v = core.flankVent();
        tick(2000);
        int left = core.eruptionLeft();
        CompoundTag tag = core.saveWithoutMetadata();
        LavaFlows.onServerStopped(null);
        core = made(new VolcanoCoreBlockEntity(AT, l.getBlockState(AT)));
        core.load(tag);
        assertEquals(tag, core.saveWithoutMetadata());
        assertEquals(v, core.flankVent());
        assertNull(LavaFlows.runningAt(l, v.getX(), v.getZ(), 40));
        tick(200);
        assertNotNull(LavaFlows.runningAt(l, v.getX(), v.getZ(), 40), "its lava runs again");
        assertTrue(Math.abs(left - 200 - core.eruptionLeft()) <= 20);
        until(Phase.DORMANT);
    }

    @Test
    void onlyWhereThereIsRoomAndTheSettingsLetIt() {
        core.setKind(VolcanoType.CALDERA);
        assertSame(Answer.NO_FLANK, core.eruptNow(l, null, true, 20));
        core.setKind(VolcanoType.SHIELD);
        core.setShape(VolcanoType.SHIELD, VolcanoSize.SMALL, new BlockPos(0, BASE, 0), BASE + 5);
        assertSame(Answer.NO_FLANK, core.unrestFor(l, 3000, true));
        core.setShape(VolcanoType.SHIELD, VolcanoSize.MEDIUM, new BlockPos(0, BASE, 0), TOP);
        GeyserConfig.LAVA_FLOW_MODEL.set(false);
        assertSame(Answer.NO_FLANK, core.eruptNow(l, null, true, 20));
        GeyserConfig.LAVA_FLOW_MODEL.set(true);
        GeyserConfig.VOLCANO_LAVA_BUDGET.set(0);
        assertSame(Answer.NO_FLANK, core.eruptNow(l, null, true, 20));
    }

    @Test
    void theShareIsKeptAndNoneIsNone() {
        for (double share : new double[]{0.0, 1.0}) {
            GeyserConfig.VOLCANO_FLANK_SHARE.set(share);
            core.unrestFor(l, 1200);
            until(Phase.RUMBLING);
            assertEquals(share > 0, core.saveWithoutMetadata().contains("Flank"), "share " + share);
            // Back to the crater by a style asked for.
            core.eruptNow(l, EruptionStyle.HAWAIIAN);
            assertFalse(core.saveWithoutMetadata().contains("Flank"));
            until(Phase.ERUPTING);
            assertNull(core.flankVent());
            until(Phase.DORMANT);
            LavaFlows.onServerStopped(null);
        }
    }

    @Test
    void nothingOpensByWhatAPlayerBuilt() {
        // Found first, and then built on: from its crater after all.
        core.unrestFor(l, 4000, true);
        while (core.flankVent() == null && l.time < 2000) tick(1);
        BlockPos v = core.flankVent();
        assertNotNull(v);
        com.jeladastudios.ftsgeology.quake.PlayerBuilt.markBuilt(l, v.offset(20, 0, 9));
        until(Phase.ERUPTING);
        assertNull(core.flankVent(), "it opened by a build");
        until(Phase.DORMANT);
        LavaFlows.onServerStopped(null);
        // A house in every chunk round it, and no place is found at all.
        for (int x = -200; x <= 200; x += 16) {
            for (int z = -200; z <= 200; z += 16) com.jeladastudios.ftsgeology.quake.PlayerBuilt.markBuilt(l, new BlockPos(x, SHIELD.applyAsInt(x, z), z));
        }
        core.eruptNow(l, null, true, 20);
        until(Phase.ERUPTING);
        assertNull(core.flankVent());
    }

    @Test
    void norAboveAnOldHouseNobodyRecorded() {
        // A ring of plank houses at the mountain's foot from before placed blocks were kept: below every spot there is.
        for (int k = 0; k < 40; k++) {
            int hx = (int) Math.round(140 * Math.cos(k * Math.PI / 20)), hz = (int) Math.round(140 * Math.sin(k * Math.PI / 20));
            for (int dx = 0; dx < 4; dx++) {
                for (int dz = 0; dz < 4; dz++) l.put(hx + dx, SHIELD.applyAsInt(hx + dx, hz + dz) + 1, hz + dz, Blocks.OAK_PLANKS.defaultBlockState());
            }
        }
        core.eruptNow(l, null, true, 20);
        until(Phase.ERUPTING);
        assertNull(core.flankVent(), "its lava would have run into a house");
    }

    @Test
    void oneAfterAnotherEachAtItsOwnPlaceAndThenItsCrater() {
        java.util.Set<BlockPos> vents = new java.util.HashSet<>();
        for (int i = 0; i < 3; i++) {
            assertSame(Answer.DONE, core.eruptNow(l, null, true, 20));
            until(Phase.ERUPTING);
            BlockPos v = core.flankVent();
            assertNotNull(v, "eruption " + i);
            assertTrue(vents.add(v), "the same vent again");
            tick(1200);
            assertNotNull(LavaFlows.runningAt(l, v.getX(), v.getZ(), 2), "no lava at eruption " + i);
            until(Phase.DORMANT);
        }
        // At once after the last: its lake is whole again and its crater's lava pours in it.
        core.eruptNow(l, EruptionStyle.HAWAIIAN);
        until(Phase.ERUPTING);
        assertNull(core.flankVent());
        assertFalse(core.saveWithoutMetadata().contains("SunkCells"));
        tick(1200);
        assertTrue(lavaIn(0, 0, 12) > 8, "none in the crater");
    }

    @Test
    void wetGroundIsNoPlaceForIt() {
        // A moat over the whole of the flank.
        FakeLevel wet = l;
        for (int x = -150; x <= 150; x++) {
            for (int z = -150; z <= 150; z++) {
                double r = Math.hypot(x, z);
                if (r > 30 && r < 150 && Math.floorMod(x, 6) < 2) wet.put(x, SHIELD.applyAsInt(x, z) + 1, z, Blocks.WATER.defaultBlockState());
            }
        }
        core.eruptNow(l, null, true, 20);
        until(Phase.ERUPTING);
        assertNull(core.flankVent(), "from its crater after all");
    }
}
