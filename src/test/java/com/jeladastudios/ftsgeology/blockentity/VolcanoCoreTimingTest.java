// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.blockentity;

import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity.Answer;
import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity.Phase;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.NaturalHazards;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.testworld.FakeLevel;
import com.jeladastudios.ftsgeology.testworld.TestBoot;
import com.jeladastudios.ftsgeology.volcano.EruptionStyle;
import com.jeladastudios.ftsgeology.volcano.LavaFlows;
import com.jeladastudios.ftsgeology.volcano.VolcanoType;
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
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The clock of a volcano's core as it runs today: how long it sleeps, when it is restless, how long it rumbles and
 * erupts, what stops the clock and what of it is saved. The core stands in a small world in memory ({@link FakeLevel})
 * and is ticked as the game does it; what it shows of itself is read off its saved tag.
 */
@ExtendWith(TestBoot.class)
class VolcanoCoreTimingTest {

    private static final BlockPos AT = new BlockPos(0, 63, 0);
    private static final int SLEEP = 400, RESTLESS = 200, RUMBLE = 100, ERUPT = 60;

    @TempDir
    File dir;
    private FakeLevel l;
    private VolcanoCoreBlockEntity core;

    @BeforeEach
    void aVolcano() {
        // A quiet of one length, so that no draw comes into it, and no lava or bombs: only the clock.
        GeyserConfig.VOLCANO_DORMANT_MIN_TICKS.set(SLEEP);
        GeyserConfig.VOLCANO_DORMANT_MAX_TICKS.set(SLEEP);
        GeyserConfig.VOLCANO_UNREST_TICKS.set(RESTLESS);
        GeyserConfig.VOLCANO_RUMBLE_TICKS.set(RUMBLE);
        GeyserConfig.VOLCANO_ERUPT_TICKS.set(ERUPT);
        GeyserConfig.VOLCANO_LAVA_BUDGET.set(0);
        GeyserConfig.VOLCANO_BOMBS_PER_ERUPTION.set(0);
        GeyserConfig.PYROCLASTIC_FLOWS.set(0);
        l = FakeLevel.make(dir, Blocks.STONE.defaultBlockState(), (x, z) -> 64);
        l.time = 0;
        core = put(VolcanoType.SHIELD, 12);
    }

    @AfterEach
    void clear() {
        NaturalHazards.hold(false);
        GeyserConfig.VOLCANO_ERUPTIONS.set(true);
        GeyserConfig.VOLCANO_UNREST.set(true);
        LavaFlows.onServerStopped(null);
    }

    private VolcanoCoreBlockEntity put(VolcanoType kind, int magnitude) {
        l.put(0, 63, 0, ModBlocks.VOLCANO_CORE.get().defaultBlockState());
        l.put(0, 64, 0, Blocks.LAVA.defaultBlockState());
        VolcanoCoreBlockEntity be = new VolcanoCoreBlockEntity(AT, l.getBlockState(AT));
        be.setLevel(l);
        be.setKind(kind);
        be.setMagnitude(magnitude);
        l.put(be);
        return be;
    }

    private void tick(int ticks) {
        for (int i = 0; i < ticks; i++) {
            l.time++;
            VolcanoCoreBlockEntity.serverTick(l, AT, l.getBlockState(AT), core);
        }
    }

    /** Ticks till it is in a phase, itself counted. */
    private int until(Phase p) {
        int n = 0;
        while (core.phase() != p && n < 20_000) {
            tick(1);
            n++;
        }
        assertSame(p, core.phase());
        return n;
    }

    private int saved(String key) {
        return core.saveWithoutMetadata().getInt(key);
    }

    // ---- the cycle

    @Test
    void itSleepsWakesRumblesEruptsAndSleepsAgain() {
        core.wakeAtRandom(l);
        assertEquals(SLEEP, saved("Timer"));
        assertEquals(SLEEP + RUMBLE, core.ticksToEruption());
        // The clock goes by whole seconds of the world.
        tick(19);
        assertEquals(SLEEP, saved("Timer"));
        tick(1);
        assertEquals(SLEEP - 20, saved("Timer"));
        // Restless once what is left is the waking's length.
        while (!core.isRestless()) tick(1);
        assertEquals(RESTLESS - 20, saved("Timer"));
        assertEquals(220, l.time);
        assertEquals(180, until(Phase.RUMBLING));
        assertEquals(RUMBLE, saved("Timer"));
        assertFalse(core.isRestless());
        assertEquals(RUMBLE, core.ticksToEruption());
        assertEquals(0, core.eruptionLeft());
        assertEquals(RUMBLE, until(Phase.ERUPTING));
        // A shield volcano's kind of eruption is twice as long as the configured one.
        assertEquals(2.0, EruptionStyle.HAWAIIAN.duration);
        assertEquals(2 * ERUPT, core.eruptionLeft());
        assertEquals(0, core.ticksToEruption());
        assertEquals(0, saved("EruptionTicks"));
        tick(7);
        assertEquals(7, saved("EruptionTicks"));
        assertEquals(2 * ERUPT - 7, until(Phase.DORMANT));
        assertEquals(SLEEP, saved("Timer"));
        assertFalse(core.isRestless());
    }

    @Test
    void howLongItEruptsGoesByItsStyle() {
        for (Object[] c : new Object[][]{{VolcanoType.SHIELD, 12, 120}, {VolcanoType.FISSURE, 30, 120},
                {VolcanoType.STRATOVOLCANO, 15, 90}, {VolcanoType.STRATOVOLCANO, 16, 150}, {VolcanoType.CALDERA, 8, 150}}) {
            l.time = 0;
            core = put((VolcanoType) c[0], (Integer) c[1]);
            assertSame(Answer.DONE, core.eruptNow(l));
            assertEquals(20, until(Phase.ERUPTING));
            assertEquals(c[2], core.eruptionLeft(), c[0] + " " + c[1]);
        }
        // A rift's bursts whatever its size, and a style asked for goes before all of it, for that one eruption.
        l.time = 0;
        core = put(VolcanoType.STRATOVOLCANO, 30);
        core.setRift(true);
        core.eruptNow(l);
        until(Phase.ERUPTING);
        assertEquals(90, core.eruptionLeft());
        l.time = 0;
        core = put(VolcanoType.CALDERA, 30);
        core.eruptNow(l, EruptionStyle.HAWAIIAN);
        until(Phase.ERUPTING);
        assertEquals(120, core.eruptionLeft());
        until(Phase.DORMANT);
        // Its next one, of its own accord, is its own kind's again.
        until(Phase.ERUPTING);
        assertEquals(150, core.eruptionLeft());
    }

    @Test
    void theQuietIsDrawnBetweenItsBoundsAndIsLongerForASealedOne() {
        GeyserConfig.VOLCANO_DORMANT_MIN_TICKS.set(1000);
        GeyserConfig.VOLCANO_DORMANT_MAX_TICKS.set(1010);
        TreeSet<Integer> drawn = new TreeSet<>();
        for (int i = 0; i < 200; i++) {
            core.wakeAtRandom(l);
            drawn.add(saved("Timer"));
        }
        assertEquals("[1000, 1001, 1002, 1003, 1004, 1005, 1006, 1007, 1008, 1009]", drawn.toString());
        GeyserConfig.VOLCANO_DORMANT_MAX_TICKS.set(1000);
        core.setSealed(List.of(), l);
        assertEquals(1000 * GeyserConfig.DORMANT_VOLCANO_QUIET_FACTOR.get(), saved("Timer"), 1e-9);
        assertTrue(core.sealedCrater());
    }

    @Test
    void aSealedOneWakesTwiceAsSlowlyAndSleepsLongAgain() {
        GeyserConfig.DORMANT_VOLCANO_QUIET_FACTOR.set(2.0);
        core.setSealed(List.of(AT.above()), l);
        assertEquals(2 * SLEEP, saved("Timer"));
        while (!core.isRestless()) tick(1);
        assertEquals(2 * RESTLESS - 20, saved("Timer"));
        until(Phase.RUMBLING);
        until(Phase.ERUPTING);
        until(Phase.DORMANT);
        assertEquals(2 * SLEEP, saved("Timer"));
    }

    // ---- what stops it

    @Test
    void theClockStandsWithNoLavaWithEruptionsOffAndWhileHeld() {
        core.wakeAtRandom(l);
        tick(260);
        assertTrue(core.isRestless());
        int left = saved("Timer");
        assertEquals(SLEEP - 260, left);

        l.put(0, 64, 0, Blocks.AIR.defaultBlockState());
        tick(100);
        assertEquals(left, saved("Timer"));
        assertFalse(core.isRestless(), "its signs stop with it");
        assertTrue(core.cold(l));
        l.put(0, 64, 0, Blocks.LAVA.defaultBlockState());
        tick(20);
        assertEquals(left - 20, saved("Timer"));
        assertTrue(core.isRestless());

        GeyserConfig.VOLCANO_ERUPTIONS.set(false);
        tick(100);
        assertEquals(left - 20, saved("Timer"));
        assertFalse(core.isRestless());
        GeyserConfig.VOLCANO_ERUPTIONS.set(true);

        NaturalHazards.hold(true);
        tick(100);
        assertEquals(left - 20, saved("Timer"));
        NaturalHazards.hold(false);
        tick(20);
        assertEquals(left - 40, saved("Timer"));
    }

    @Test
    void withNoWarningSignsItGoesStraightToItsRumble() {
        GeyserConfig.VOLCANO_UNREST.set(false);
        core.wakeAtRandom(l);
        while (core.phase() == Phase.DORMANT) {
            assertFalse(core.isRestless());
            tick(1);
        }
        assertEquals(SLEEP, l.time);
    }

    @Test
    void anEruptionGoesOnWithEruptionsTurnedOff() {
        core.eruptNow(l);
        tick(20);
        GeyserConfig.VOLCANO_ERUPTIONS.set(false);
        assertEquals(2 * ERUPT, until(Phase.DORMANT));
    }

    // ---- by command

    @Test
    void eruptNowGivesItOneSecond() {
        core.wakeAtRandom(l);
        assertSame(Answer.DONE, core.eruptNow(l));
        assertSame(Phase.RUMBLING, core.phase());
        assertEquals(20, core.ticksToEruption());
        assertEquals(List.of(2), l.tickets);
        assertSame(Answer.DONE, core.eruptNow(l), "asked again while it rumbles");
        assertSame(Answer.RUMBLING, core.unrestFor(l, 1000));
        until(Phase.ERUPTING);
        assertSame(Answer.ERUPTING, core.eruptNow(l));
        assertSame(Answer.ERUPTING, core.unrestFor(l, 1000));

        core = put(VolcanoType.SHIELD, 12);
        l.put(0, 64, 0, Blocks.AIR.defaultBlockState());
        assertSame(Answer.COLD, core.eruptNow(l));
        assertSame(Answer.COLD, core.unrestFor(l, 1000));
        core.markFieldPending();
        assertSame(Answer.UNFINISHED, core.eruptNow(l));
        assertSame(Answer.UNFINISHED, core.unrestFor(l, 1000));
    }

    @Test
    void unrestForRunsItsWakingOverTheTimeAsked() {
        core.wakeAtRandom(l);
        assertSame(Answer.DONE, core.unrestFor(l, 1000));
        // The rumble is part of the time asked for.
        assertEquals(1000 - RUMBLE, saved("Timer"));
        assertEquals(1000 - RUMBLE, saved("CommandWindow"));
        assertEquals(1000, core.ticksToEruption());
        assertFalse(core.isRestless());
        tick(20);
        assertTrue(core.isRestless(), "longer than an ordinary waking, and restless from its start");
        assertEquals(1000 - 20, until(Phase.ERUPTING));
        assertEquals(0, saved("CommandWindow"));
        until(Phase.DORMANT);
        assertSame(Answer.DONE, core.unrestFor(l, 0));
        assertEquals(20, saved("Timer"), "a second at least");
    }

    @Test
    void aWakingAskedForEndsWithItsLava() {
        core.unrestFor(l, 1000);
        tick(40);
        l.put(0, 64, 0, Blocks.AIR.defaultBlockState());
        tick(20);
        assertEquals(0, saved("CommandWindow"));
        assertEquals(1000 - RUMBLE - 40, saved("Timer"));
        l.put(0, 64, 0, Blocks.LAVA.defaultBlockState());
        tick(20);
        assertFalse(core.isRestless(), "an ordinary quiet again");
    }

    // ---- the ground it holds in memory, and the numbers by its size

    @Test
    void itHoldsItsGroundOnlyWhileAwake() {
        core.wakeAtRandom(l);
        tick(200);
        assertEquals(List.of(), l.tickets);
        while (!core.isRestless()) tick(1);
        l.tickets.clear();
        tick(100);
        assertEquals(List.of(2, 2, 2, 2, 2), l.tickets);
        until(Phase.ERUPTING);
        l.tickets.clear();
        tick(40);
        assertEquals(List.of(9, 9), l.tickets);
    }

    @Test
    void theReachesByMagnitude() {
        StringBuilder holds = new StringBuilder();
        for (int m = 4; m <= 40; m += 4) holds.append(VolcanoCoreBlockEntity.eruptingHold(m)).append(' ');
        assertEquals("7 8 9 10 11 12 12 12 12 12 ", holds.toString());
        GeyserConfig.VOLCANO_LAVA_COOL_SECONDS.set(3);
        assertEquals(32, VolcanoCoreBlockEntity.lavaReach(12));
        GeyserConfig.VOLCANO_LAVA_COOL_SECONDS.set(1);
        assertEquals(32, VolcanoCoreBlockEntity.lavaReach(12));
        GeyserConfig.VOLCANO_LAVA_COOL_SECONDS.set(10);
        assertEquals(74, VolcanoCoreBlockEntity.lavaReach(12));
        GeyserConfig.LAVA_CRUST_QUIET_MINUTES.set(2.5);
        assertEquals(3000, VolcanoCoreBlockEntity.crustAfterTicks());
        core.setMagnitude(1);
        assertEquals(4, core.magnitude());
        core.setMagnitude(99);
        assertEquals(40, core.magnitude());
        core.setCraterRadius(0);
        assertEquals(1, core.craterRadius());
    }

    // ---- its lava

    @Test
    void itsLavaStartsAsItErupts() {
        GeyserConfig.VOLCANO_LAVA_BUDGET.set(60);
        GeyserConfig.LAVA_FLOW_MODEL.set(true);
        core.eruptNow(l);
        tick(19);
        assertFalse(LavaFlows.active());
        tick(1);
        assertTrue(LavaFlows.active());
        assertTrue(LavaFlows.owns(l, 0, 0));
        CompoundTag t = core.saveWithoutMetadata();
        assertTrue(t.getBoolean("ModelLava"));
        assertTrue(t.getBoolean("Poured"));
        assertFalse(t.contains("ModelWaiting"));
        assertEquals(20L, t.getLong("ModelSeedTick"));
    }

    // ---- saving

    @Test
    void whatIsSavedComesBackAndTheClockGoesOn() {
        core.wakeAtRandom(l);
        core.setCraterRadius(5);
        core.setSurfaceVents(List.of(new BlockPos(9, 60, 3)));
        core.setMoltenCells(List.of(new BlockPos(0, 64, 0), new BlockPos(1, 64, 0)));
        core.setSoilReach(77);
        core.setCraterRise(4);
        tick(300);
        CompoundTag tag = core.saveWithoutMetadata();
        assertEquals("{CraterR:5,CraterRise:4,EruptionTicks:0,Kind:\"SHIELD\",LastCool:0,Magnitude:12,MoltenCells:[L;6"
                        + "4L,274877907008L],OriginalSummitY:-2147483648,Phase:0,PlinianDrawn:1b,Poured:0b,QuietTicks:300,R"
                        + "ebuiltFor:-9223372036854775808L,RechargedFor:-9223372036854775808L,Size:\"SMALL\",SoilReach:77,S"
                        + "urfaceVents:[L;2473901174844L],Timer:100,TriggeredFor:-9223372036854775808L}",
                tag.toString());
        VolcanoCoreBlockEntity again = new VolcanoCoreBlockEntity(AT, l.getBlockState(AT));
        again.setLevel(l);
        again.load(tag);
        assertEquals(tag, again.saveWithoutMetadata());
        core = again;
        assertEquals(SLEEP - 300, until(Phase.RUMBLING));
        // In the middle of an eruption too.
        until(Phase.ERUPTING);
        tick(33);
        tag = core.saveWithoutMetadata();
        core = new VolcanoCoreBlockEntity(AT, l.getBlockState(AT));
        core.setLevel(l);
        core.load(tag);
        assertEquals(tag, core.saveWithoutMetadata());
        assertEquals(33, saved("EruptionTicks"));
        assertEquals(2 * ERUPT - 33, until(Phase.DORMANT));
    }

    @Test
    void anOldCoresMissingKeysReadAsTheyDo() {
        core = new VolcanoCoreBlockEntity(AT, l.getBlockState(AT));
        core.load(new CompoundTag());
        assertSame(Phase.DORMANT, core.phase());
        assertNull(core.volcanoKind());
        assertEquals(12, core.magnitude());
        assertEquals(3, core.craterRadius());
        assertFalse(core.breached());
        CompoundTag bad = new CompoundTag();
        bad.putInt("Phase", 7);
        bad.putString("Type", "NO_SUCH");
        bad.putString("Kind", "NO_SUCH");
        bad.putString("Size", "NO_SUCH");
        bad.putString("StyleOverride", "NO_SUCH");
        bad.putLong("ModelSeedTick", 5);
        bad.putInt("CommandWindow", -4);
        core.load(bad);
        assertSame(Phase.RUMBLING, core.phase());
        assertEquals("{CraterR:3,EruptionTicks:0,LastCool:0,Magnitude:12,ModelSeedTick:5L,OriginalSummitY:-2147483648,"
                        + "Phase:1,Poured:1b,RebuiltFor:-9223372036854775808L,RechargedFor:-9223372036854775808L,Size:\"SMA"
                        + "LL\",Timer:0,TriggeredFor:-9223372036854775808L}",
                core.saveWithoutMetadata().toString());
    }
}
