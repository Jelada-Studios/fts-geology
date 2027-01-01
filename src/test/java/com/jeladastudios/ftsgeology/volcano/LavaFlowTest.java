// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.registry.ModBlocks;
import com.jeladastudios.ftsgeology.testworld.FakeLevel;
import com.jeladastudios.ftsgeology.testworld.TestBoot;
import com.jeladastudios.ftsgeology.volcano.lava.EruptionLava;
import com.jeladastudios.ftsgeology.volcano.lava.LavaGrid;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The lava flow as it behaves today, run whole on a small world in memory ({@link FakeLevel}), so that {@link LavaFlow}
 * can be split later with nothing changed. The prints are of every block written and of the tick it was written in: one
 * that differs after a change that was only to move code means the change did more. A change meant to alter the lava
 * takes the new numbers from the failure's message.
 *
 * <p>Each tick is given more time than it can use, so that nothing here hangs on how fast the machine is.</p>
 */
@ExtendWith(TestBoot.class)
class LavaFlowTest {

    private static final long NO_LIMIT = 60_000_000_000L;
    private static final IntBinaryOperator PLAIN = (x, z) -> 63;
    private static final IntBinaryOperator SLOPE = (x, z) -> 80 - Math.floorDiv(x, 3);
    /** A cone with a crater eight wide and its floor six under the rim. */
    private static final IntBinaryOperator CRATER = (x, z) -> {
        double r = Math.hypot(x, z);
        return r < 5 ? 80 : r < 8 ? 86 : (int) (86 - (r - 8) / 2);
    };

    @TempDir
    File dir;

    /** Running print of when blocks were written. */
    private long when;

    @AfterEach
    void clear() {
        LavaFlows.onServerStopped(null);
    }

    private FakeLevel level(IntBinaryOperator top) {
        return FakeLevel.make(dir, Blocks.STONE.defaultBlockState(), top);
    }

    private static LavaFlow start(FakeLevel l, int x, int z, double q, double minutes) {
        assertNull(LavaFlows.startNatural(l, x, z, q, minutes, EruptionLava.Kind.NORMAL));
        return LavaFlows.FLOWS.get(LavaFlows.FLOWS.size() - 1);
    }

    /** Runs every flow this many ticks, or till the last one started is done; the ledger looked at on the way. */
    private int run(FakeLevel l, int ticks) {
        int i = 0;
        LavaFlow last = LavaFlows.FLOWS.get(LavaFlows.FLOWS.size() - 1);
        for (; i < ticks && last.state != LavaFlow.State.DONE; i++) {
            int before = l.blocksSet;
            for (LavaFlow f : LavaFlows.FLOWS) f.tick(NO_LIMIT);
            l.time++;
            if (l.blocksSet != before) when = FakeLevel.mix(FakeLevel.mix(when, l.time), l.blocksSet - before);
            if (i % 50 == 0) for (LavaFlow f : LavaFlows.FLOWS) balanced(f);
        }
        return i;
    }

    /** Every cubic metre that came out is molten or set. */
    private static void balanced(LavaFlow f) {
        LavaGrid g = f.grid();
        assertEquals(g.emitted(), g.liveVolume() + g.frozen(), 1e-4 * Math.max(1.0, g.emitted()), "the ledger");
    }

    private static int stage(FakeLevel l, int stage) {
        return l.count(s -> s.is(ModBlocks.MOLTEN_LAVA.get()) && s.getValue(MoltenLavaBlock.STAGE) == stage);
    }

    /** Open, crusted and hot crust blocks of molten lava, cooling crust, and set rock. */
    private static String looks(FakeLevel l) {
        return stage(l, MoltenLavaBlock.OPEN) + " " + stage(l, 1) + " " + stage(l, 2) + " "
                + l.count(s -> s.is(ModBlocks.COOLING_LAVA_CRUST.get())) + " "
                + l.count(s -> s.is(Blocks.BASALT) || s.is(ModBlocks.BASALT_LAYER.get()));
    }

    // ---- a flow from its first lava to its last rock

    @Test
    void aFlowOnAPlainCoolsAndSetsAsItAlwaysHas() {
        FakeLevel l = level(PLAIN);
        LavaFlow f = start(l, 0, 0, 15.0, 1.0);
        assertFalse(f.pit.moved);
        List<String> seen = new ArrayList<>();
        for (int t : new int[]{100, 400, 1200, 1200, 1200}) {
            run(l, t);
            seen.add(looks(l));
        }
        int more = run(l, 40_000);
        assertSame(LavaFlow.State.DONE, f.state);
        LavaGrid g = f.grid();
        assertEquals("[0 11 0 0 0, 13 76 0 0 0, 0 42 0 0 126, 0 0 0 0 168, 0 0 0 0 168] 21096 cols 168 reach 10 "
                        + "written 364 skipped 0 deepest 1 first 167 end 0 0 0 0 168 when bc85d0704442a1d print "
                        + "387100c720cefb6f",
                seen + " " + more + " cols " + f.columns() + " reach " + f.reach() + " written " + f.blocksWritten
                + " skipped " + f.blocksSkipped + " deepest " + f.deepest + " first " + f.frontWrites + " end " + looks(l)
                + " when " + Long.toHexString(when) + " print " + Long.toHexString(l.print()));
        // All of the pour has come out and all of it is rock.
        assertEquals(f.totalPour(), g.emitted(), 1e-6 * g.emitted());
        assertEquals(0.0, g.liveVolume());
        assertEquals(g.emitted(), g.frozen(), 1e-4 * g.emitted());
        assertEquals(0, stage(l, 0) + stage(l, 1) + stage(l, 2), "molten lava left behind");
        assertEquals(f.blocksWritten, l.blocksSet);
        assertEquals(0, f.waitingColumns());
    }

    @Test
    void aFlowDownASlopeRunsTheSameWay() {
        FakeLevel l = level(SLOPE);
        LavaFlow f = start(l, 0, 0, 20.0, 1.5);
        int n = run(l, 40_000);
        assertSame(LavaFlow.State.DONE, f.state);
        assertEquals("25797 cols 414 reach 165 written 1277 deepest 1 draped 126 curtains 126/0 end 0 0 0 0 540 when "
                        + "b0541fd45981afe1 print 70f2687b9ae78907",
                n + " cols " + f.columns() + " reach " + f.reach() + " written " + f.blocksWritten + " deepest "
                + f.deepest + " draped " + f.draped + " curtains " + f.curtainsSet + "/" + f.curtainsOpened + " end " + looks(l)
                + " when " + Long.toHexString(when) + " print " + Long.toHexString(l.print()));
    }

    // ---- the crater

    @Test
    void aCrateringEruptionFillsItsLakeAndHandsItOn() {
        FakeLevel l = level(CRATER);
        LavaFlow f = start(l, 1, 2, 15.0, 3.0);
        assertTrue(f.pit.moved, "the vent goes to the crater's floor");
        assertEquals("lid", f.fateName());
        assertTrue(f.permanentLake);
        int n = run(l, 40_000);
        assertSame(LavaFlow.State.DONE, f.state);
        assertEquals("27601 vent 1,2 q 409.44955 cols 69 lake 69 lost 0/0 surface 84 looks 74 0 64 138 0 when "
                        + "5214b6ae429af0d9 print c3410e76f7b6c46f",
                n + " vent " + f.ventX + "," + f.ventZ + " q " + (float) f.qPeak + " cols " + f.columns() + " lake " + f.lakeKept
                + " lost " + f.lakeRockLost + "/" + f.lakeRockLive + " surface " + f.lavaTop(f.ventX, f.ventZ) + " looks " + looks(l)
                + " when " + Long.toHexString(when) + " print " + Long.toHexString(l.print()));
        // Its lake stays, melt under a crust, and is a lake's now.
        assertTrue(LavaLakes.owns(l, f.ventX, f.ventZ));
        assertFalse(f.owns(20, 20));
    }

    @Test
    void aNewEruptionInItsCraterFeedsTheFlowOn() {
        FakeLevel l = level(CRATER);
        LavaFlow f = start(l, 0, 0, 15.0, 1.5);
        run(l, 1200);
        double emitted = f.grid().emitted(), molten = f.grid().liveVolume(), time = f.grid().time();
        long before = l.print();
        LavaFlow again = start(l, 2, 1, 15.0, 1.5);
        assertSame(f, again);
        assertEquals(1, LavaFlows.FLOWS.size());
        assertSame(LavaFlow.State.RUNNING, f.state);
        assertFalse(f.handedOff);
        assertEquals(before, l.print(), "not a block is written for it");
        assertEquals(emitted, f.grid().emitted(), 1e-9 * emitted);
        // What had frozen under the lake's face is melt again.
        assertEquals(molten, f.grid().liveVolume(), 1e-4 * molten);
        assertEquals(time, f.grid().time());
        run(l, 1800);
        assertEquals("more 4095692.0 surface 87 looks 625 636 64 310 3 when a519e6aa604c88e6 print 5d46e76edf8b9f34",
                "more " + (float) (f.grid().emitted() - emitted) + " surface " + f.lavaTop(0, 0) + " looks " + looks(l)
                + " when " + Long.toHexString(when) + " print " + Long.toHexString(l.print()));
    }

    /** A crater so shallow that it runs over, and then an eruption on the lava down its flank. */
    @Test
    void aVentOnTheFlanksLavaTakesTheFlowOver() {
        FakeLevel l = level((x, z) -> {
            double r = Math.hypot(x, z);
            return r < 4 ? 83 : r < 6 ? x > 0 && z == 0 ? 85 : 86 : (int) (86 - (r - 6) / 2);
        });
        // As the command starts one: poured as asked, twice what the crater holds.
        LavaFlow f = LavaFlow.start(l, LavaFlow.findPit(l, 0, 0, List.of()), 0, 0, 250.0, 2.0, LavaFlow.Effusion.NORMAL,
                true, false, null);
        LavaFlows.FLOWS.add(f);
        assertTrue(f.pit.moved);
        run(l, 2300);
        int x = 18;
        while (x > 8 && !f.holdsLava(x, 0)) x--;
        double emitted = f.grid().emitted();
        int alive = f.grid().liveCells();
        LavaFlow two = start(l, x, 0, 20.0, 0.5);
        String at = "at " + x + " moved " + two.pit.moved + " given " + f.givenColumns + "/" + f.givenBlocks + " left " + f.handedLeft()
                + " kept " + f.lakeKept + " state " + f.state + " over " + f.handedOff
                + " live " + alive + ">" + f.grid().liveCells() + " lake " + LavaLakes.owns(l, 0, 0);
        assertEquals(emitted, f.grid().emitted());
        assertFalse(two.owns(0, 0));
        int n = run(l, 1500);
        assertEquals("at 18 moved false given 142/41 left 47 kept 45 state RUNNING over true live 216>81 lake true "
                        + "then 1500 two RUNNING cols 83 looks 60 58 48 45 251 when cf9a6d4edf060352 print cbca476c21760678",
                at + " then " + n + " two " + two.state + " cols " + two.columns() + " looks " + looks(l) + " when " + Long.toHexString(when)
                + " print " + Long.toHexString(l.print()));
    }

    @Test
    void anUnfinishedCratersLakeIsSavedAsTheServerStopsAndTakenInAgain() {
        FakeLevel l = level(CRATER);
        LavaFlow f = start(l, 0, 0, 15.0, 3.0);
        run(l, 2400);
        double molten = f.grid().liveVolume();
        LavaFlows.onServerStopping(null);
        assertTrue(f.lakeKept > 0);
        l.getDataStorage().save();
        LavaFlows.onServerStopped(null);
        String was = LavaLakes.report(l).get(0);
        long before = l.print();

        // The world opened again: the flow is gone, its lake is not.
        l.reopen(dir);
        assertFalse(LavaFlows.active());
        assertEquals(was, LavaLakes.report(l).get(0));
        assertTrue(LavaLakes.owns(l, 0, 0));
        assertFalse(LavaLakes.owns(l, 20, 0));

        LavaFlow two = start(l, 0, 0, 15.0, 1.0);
        assertEquals(before, l.print(), "not a block is written for it");
        assertFalse(LavaLakes.owns(l, 0, 0), "the lake is the new flow's");
        assertEquals("LAVA_LAKE vent 0,0 fate=lid age=0.00 days lid=0.00 cols=69 open=37 crusted=0 hot=32 molten "
                        + "2764248.8 inherited 2674839.5 cols 69 vent 0,0 floor 81 top 83",
                was + " molten " + (float) molten + " inherited " + (float) two.grid().inherited() + " cols " + two.columns()
                + " vent " + two.ventX + "," + two.ventZ + " floor " + two.groundTop(0, 0) + " top " + two.lavaTop(0, 0));
    }

    // ---- what stops it, and what it waits for

    @Test
    void groundNotInMemoryHoldsTheClock() {
        FakeLevel l = level(SLOPE);
        for (int z = -4; z <= 4; z++) l.unloaded.add(ChunkPos.asLong(2, z));
        LavaFlow f = start(l, 0, 0, 20.0, 3.0);
        run(l, 1000);
        assertTrue(f.paused);
        double t = f.grid().time(), out = f.grid().emitted();
        run(l, 700);
        assertEquals(t, f.grid().time());
        assertEquals(out, f.grid().emitted());
        assertFalse(f.owns(32, 0));
        assertFalse(f.holdsSlot(l.time));
        assertTrue(f.leftBehind(l.time));
        l.unloaded.clear();
        run(l, 21);
        assertFalse(f.paused);
        assertTrue(f.grid().time() > t);
        assertTrue(f.holdsSlot(l.time));
        run(l, 400);
        assertTrue(f.holdsLava(32, 0));
        assertEquals("2097.0 16965.312 when b93c2994984392ff print 9b7dc3a9b0469be9",
                (float) t + " " + (float) out + " when " + Long.toHexString(when) + " print " + Long.toHexString(l.print()));
    }

    @Test
    void stoppedByCommandItSetsWhereItLies() {
        FakeLevel l = level(SLOPE);
        LavaFlow f = start(l, 0, 0, 20.0, 3.0);
        run(l, 900);
        double out = f.grid().emitted();
        int live = f.grid().liveCells();
        assertEquals(live, f.stop(0));
        assertSame(LavaFlow.State.FINISHING, f.state);
        assertEquals(0, f.grid().liveCells());
        assertFalse(f.holdsSlot(l.time));
        int n = run(l, 2000);
        assertSame(LavaFlow.State.DONE, f.state);
        assertEquals(out, f.grid().emitted());
        assertEquals(0, stage(l, 0) + stage(l, 1) + stage(l, 2));
        assertEquals("147 in 59 0 0 0 0 201 when c57afcfd3011d69e print 68f4b7741d750206",
                live + " in " + n + " " + looks(l) + " when " + Long.toHexString(when) + " print " + Long.toHexString(l.print()));
    }

    // ---- a stopped flow goes cold in its turn (round 422)

    /** The molten blocks that show, and of the sides between one and set rock how many lie on a chunk's border. */
    private static int[] border(FakeLevel l, LavaFlow f) {
        int melt = 0, sides = 0, onChunk = 0;
        for (int x = -96; x < 192; x++) for (int z = -96; z < 96; z++) {
            boolean m = f.moltenAt(x, z);
            if (m) melt++;
            for (int d = 0; d < 2; d++) {
                int ox = x + 1 - d, oz = z + d;
                if (f.moltenAt(ox, oz) == m || !f.hadLava(x, z) || !f.hadLava(ox, oz)) continue;
                sides++;
                if (((d == 0 ? x : z) & 15) == 15) onChunk++;
            }
        }
        return new int[]{melt, sides, onChunk};
    }

    /** A large flow; its vent off the chunks' borders, or the last of it lies along one by itself. */
    private static LavaFlow pool(FakeLevel l) {
        LavaFlow f = LavaFlow.start(l, com.jeladastudios.ftsgeology.volcano.lava.PitFloor.none(4, 5), 4, 5, 400.0, 3.0, LavaFlow.Effusion.NORMAL, true, false, null);
        LavaFlows.FLOWS.add(f);
        return f;
    }

    @Test
    void aStoppedFlowGoesColdFromItsEdgesInTheVentLast() {
        FakeLevel l = level(SLOPE);
        LavaFlow f = pool(l);
        run(l, 900);
        // What it sets into when all of it is written at once.
        int live = f.stop(3000);
        int all = border(l, f)[0], cooling = f.coolingColumns();
        assertTrue(f.cooling() && all > 300 && cooling > 0.9 * all, live + " live, " + all + " molten, " + cooling + " to cool");
        assertTrue(f.resting());
        int[] left = new int[6];
        for (int i = 0; i < 6; i++) {
            run(l, 500);
            int[] b = border(l, f);
            left[i] = b[0];
            if (i < 5) {
                assertTrue(b[2] < 0.2 * b[1], "chunk borders " + b[2] + " of " + b[1] + " at " + i);
                assertTrue(f.moltenAt(f.ventX, f.ventZ), "the vent at " + i);
            }
        }
        for (int i = 0; i < 5; i++) assertEquals(all * (5 - i) / 6.0, left[i], 0.12 * all, "molten left at " + i);
        run(l, 400);
        assertSame(LavaFlow.State.DONE, f.state);
        assertEquals(0, stage(l, 0) + stage(l, 1) + stage(l, 2), "molten lava left behind");
        assertEquals(0, f.coolingColumns());
        long slow = l.print();
        // The same flow written at once sets into the same rock.
        LavaFlows.onServerStopped(null);
        FakeLevel l2 = level(SLOPE);
        LavaFlow g = pool(l2);
        run(l2, 900);
        g.stop(0);
        run(l2, 2000);
        assertSame(LavaFlow.State.DONE, g.state);
        assertEquals(f.columns(), g.columns());
        assertEquals(l2.print(), slow);
    }

    /**
     * An eruption that ends by itself: its lava skins over and sets column by column as the model cools it, along no
     * chunk's border, and nothing molten shows any more when the last of it, a day later, is set.
     */
    @Test
    void aFlowLeftToItselfHasNothingToShowWhenItsPondSets() {
        FakeLevel l = level((x, z) -> x >= 12 && x < 40 && Math.abs(z) < 12 ? 66 : 80 - Math.floorDiv(Math.min(x, 24), 6));
        LavaFlow f = LavaFlow.start(l, com.jeladastudios.ftsgeology.volcano.lava.PitFloor.none(4, 0), 4, 0, 60.0, 3.0, LavaFlow.Effusion.NORMAL, true, false, null);
        LavaFlows.FLOWS.add(f);
        StringBuilder way = new StringBuilder();
        int sides = 0, onChunk = 0;
        for (int i = 0; i < 27; i++) {
            run(l, 1000);
            int[] b = border(l, f);
            sides += b[1];
            onChunk += b[2];
            way.append(b[0]).append('/').append(b[1]).append('/').append(b[2]).append(' ');
        }
        System.out.println("left to itself, molten/border/on chunk borders: " + way);
        assertTrue(onChunk <= 0.2 * sides, way.toString());
        assertEquals(0, border(l, f)[0], way.toString());
        run(l, 2000);
        assertSame(LavaFlow.State.DONE, f.state);
    }

    @Test
    void aTimelapseCoolsItFasterAndASecondStopAtOnce() {
        FakeLevel l = level(SLOPE);
        LavaFlow f = pool(l);
        run(l, 900);
        f.timelapse = 20;
        f.stop(12000);
        int all = border(l, f)[0];
        run(l, 300);
        int[] b = border(l, f);
        assertEquals(all / 2.0, b[0], 0.2 * all);
        assertTrue(b[2] < 0.2 * b[1], "chunk borders " + b[2] + " of " + b[1]);
        f.stop(0);
        assertFalse(f.cooling());
        int n = run(l, 400);
        assertSame(LavaFlow.State.DONE, f.state, "after " + n);
        assertEquals(0, stage(l, 0) + stage(l, 1) + stage(l, 2));
    }

    @Test
    void lavaGoingColdInGroundThatLeavesMemorySetsOnceItIsBack() {
        FakeLevel l = level(SLOPE);
        LavaFlow f = pool(l);
        run(l, 900);
        f.stop(1200);
        run(l, 300);
        for (int x = -12; x <= 12; x++) for (int z = -12; z <= 12; z++) l.unloaded.add(ChunkPos.asLong(x, z));
        run(l, 1500);
        assertSame(LavaFlow.State.FINISHING, f.state);
        assertTrue(f.cooling());
        run(l, 700);
        assertTrue(f.leftBehind(l.time));
        l.unloaded.clear();
        run(l, 1500);
        assertSame(LavaFlow.State.DONE, f.state);
        assertEquals(0, stage(l, 0) + stage(l, 1) + stage(l, 2), "molten lava left behind");
    }

    @Test
    void aNewFlowTakesOverOneThatGoesCold() {
        FakeLevel l = level(SLOPE);
        LavaFlow f = pool(l);
        run(l, 900);
        f.stop(4000);
        run(l, 500);
        int cooling = f.coolingColumns();
        LavaFlow two = start(l, 5, 4, 20.0, 0.5);
        assertTrue(f.handedOff);
        // The ring round the new vent sets, the rest of the old lava goes on cooling.
        assertTrue(f.coolingColumns() < cooling && f.coolingColumns() > cooling / 2, cooling + " " + f.coolingColumns());
        run(l, 5000);
        assertSame(LavaFlow.State.DONE, f.state);
        two.stop(0);
        run(l, 2000);
        assertEquals(0, stage(l, 0) + stage(l, 1) + stage(l, 2), "molten lava left behind");
    }

    @Test
    void itGoesRoundWaterTrunksAndBuildsAndFillsSmallPonds() {
        FakeLevel l = level(PLAIN);
        BlockState water = Blocks.WATER.defaultBlockState();
        // A pond of twelve columns two deep, a trunk, and a lake too large to fill.
        for (int x = 4; x < 8; x++) for (int z = -1; z < 2; z++) for (int y = 62; y < 64; y++) l.put(x, y, z, water);
        for (int y = 64; y < 70; y++) l.put(-4, y, 0, Blocks.OAK_LOG.defaultBlockState());
        for (int x = -20; x < 20; x++) for (int z = 5; z < 25; z++) l.put(x, 63, z, water);
        LavaFlow f = start(l, 0, 0, 60.0, 2.0);
        run(l, 3000);
        assertTrue(f.holdsLava(5, 0));
        assertFalse(f.owns(-4, 0));
        assertSame(Blocks.OAK_LOG, l.getBlockState(new BlockPos(-4, 64, 0)).getBlock());
        assertFalse(f.owns(0, 6));
        assertSame(Blocks.WATER, l.getBlockState(new BlockPos(0, 63, 6)).getBlock());
        assertEquals("ponds 1/1 cols 12 set 13 rind 56 under Block{minecraft:obsidian} when f6b473a13a955c74 print "
                        + "553d6c27ac556886",
                "ponds " + f.pondsSmall + "/" + f.pondsLarge + " cols " + f.pondCols + " set " + f.waterQuenched + " rind "
                + f.touch.quenched + " under " + l.getBlockState(new BlockPos(5, 63, 0)) + " when " + Long.toHexString(when)
                + " print " + Long.toHexString(l.print()));
    }

    @Test
    void aBrokenBlockOfItIsFilledAndADugWallLetsItThrough() {
        FakeLevel l = level(PLAIN);
        for (int z = -40; z <= 40; z++) for (int y = 64; y < 68; y++) l.put(5, y, z, Blocks.STONE.defaultBlockState());
        LavaFlow f = start(l, 0, 0, 30.0, 4.0);
        run(l, 1500);
        assertFalse(f.holdsLava(6, 0));
        for (int y = 64; y < 68; y++) l.put(5, y, 0, Blocks.AIR.defaultBlockState());
        f.changed(5, 0);
        BlockPos hole = new BlockPos(1, 64, 1);
        BlockState was = l.getBlockState(hole);
        assertTrue(was.is(ModBlocks.MOLTEN_LAVA.get()));
        l.put(1, 64, 1, Blocks.AIR.defaultBlockState());
        f.broken(1, 1);
        run(l, 200);
        assertFalse(l.getBlockState(hole).isAir());
        run(l, 1500);
        assertTrue(f.holdsLava(5, 0));
        assertEquals("read 1 woke 0 again 1 when 8cd1922b9df8caa2 print b902f76cde0a020e",
                "read " + f.changesRead + " woke " + f.changesWoke + " again " + f.regrounds + " when " + Long.toHexString(when)
                + " print " + Long.toHexString(l.print()));
    }

    @Test
    void theSlotsAndTheWritesKeepToTheirSettings() {
        FakeLevel l = level(PLAIN);
        int most = GeyserConfig.LAVA_MAX_FLOWS.get();
        for (int i = 0; i < most; i++) start(l, 200 * i, 0, 10.0, 5.0);
        assertEquals("busy", LavaFlows.startNatural(l, -200, 0, 10.0, 5.0, EruptionLava.Kind.NORMAL));
        l.unloaded.add(ChunkPos.asLong(-20, 0));
        assertEquals("unloaded", LavaFlows.startNatural(l, -320, 0, 10.0, 5.0, EruptionLava.Kind.NORMAL));
        LavaFlows.FLOWS.get(0).stop(0);
        assertNull(LavaFlows.startNatural(l, -200, 0, 10.0, 5.0, EruptionLava.Kind.FAST));
        LavaFlow fast = LavaFlows.FLOWS.get(most);
        assertSame(LavaFlow.Effusion.FAST, fast.effusion);
    }
}
