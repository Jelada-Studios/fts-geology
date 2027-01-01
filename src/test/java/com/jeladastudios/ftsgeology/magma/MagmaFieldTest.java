// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.magma;

import com.jeladastudios.ftsgeology.tectonics.GeologyParams;
import com.jeladastudios.ftsgeology.tectonics.HotspotMap;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.volcano.VolcanoSetting;
import com.jeladastudios.ftsgeology.volcano.VolcanoType;
import com.jeladastudios.ftsgeology.worldgen.terrain.TerrainContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MagmaFieldTest {
    private static final int PLUME_X = -34524, PLUME_Z = -11789;
    private static final long SEED = 12345L;
    private static final double SCALE = 10;

    @Test
    void seedAndPlumeCentreGiveTheSameReservoirs() {
        GeologyParams params = GeologyParams.defaults().scaled(7.5);
        assertTrue(HotspotMap.plumeStrength(SEED, PLUME_X, PLUME_Z, params) > 0.99);
        List<MagmaBody> bodies = MagmaField.plumeBodies(SEED, params, PLUME_X, PLUME_Z, SCALE);
        assertEquals(bodies, MagmaField.plumeBodies(SEED, params, PLUME_X, PLUME_Z, SCALE));
        assertEquals(2, bodies.size());
        assertEquals(bodies.get(0), MagmaField.strongest(bodies, PLUME_X, PLUME_Z, SCALE).orElseThrow());
    }

    @Test
    void strongPlumesAreShallowerHotterAndLarger() {
        List<MagmaBody> weak = MagmaField.plumeBodies(0, 0, 3_200, 0.1);
        List<MagmaBody> strong = MagmaField.plumeBodies(0, 0, 3_200, 0.9);
        for (int i = 0; i < strong.size(); i++) {
            MagmaBody a = weak.get(i), b = strong.get(i);
            assertTrue(b.topM() < a.topM());
            assertTrue(b.temperatureC() > a.temperatureC());
            assertTrue(b.volumeKm3() > a.volumeKm3());
            assertTrue(b.radiusM() > a.radiusM());
            assertTrue(b.meltFraction() > a.meltFraction());
            assertTrue(b.topM() < b.bottomM());
        }
        assertTrue(strong.get(0).bottomM() < strong.get(1).topM());
    }

    @Test
    void largerAndYoungerVolcanoesHaveShallowerChambers() {
        MagmaBody small = MagmaField.volcanoBody(site(22, 0, VolcanoType.SHIELD), SCALE);
        MagmaBody large = MagmaField.volcanoBody(site(28, 0, VolcanoType.SHIELD), SCALE);
        MagmaBody old = MagmaField.volcanoBody(site(28, 1, VolcanoType.SHIELD), SCALE);
        MagmaBody caldera = MagmaField.volcanoBody(site(28, 0, VolcanoType.CALDERA), SCALE);
        assertTrue(large.topM() < small.topM());
        assertTrue(large.topM() < old.topM());
        assertTrue(large.volumeKm3() > small.volumeKm3());
        assertTrue(large.bottomM() > large.topM());
        assertTrue(large.temperatureC() > caldera.temperatureC());
        assertTrue(large.topM() < caldera.topM());
    }

    @Test
    void emptyCountryAndTheFarSideOfAFootprintHaveNoBody() {
        List<MagmaBody> bodies = new ArrayList<>(MagmaField.plumeBodies(0, 0, 3_200, 1));
        bodies.add(MagmaField.volcanoBody(site(28, 0, VolcanoType.SHIELD), SCALE));
        assertTrue(MagmaField.strongest(List.of(), 0, 0, SCALE).isEmpty());
        assertTrue(MagmaField.strongest(bodies, 10_000, 10_000, SCALE).isEmpty());
        assertEquals(bodies.get(1), MagmaField.strongest(bodies, 250, 0, SCALE).orElseThrow());
    }

    @Test
    void depthUsesTheWorldsInstrumentScaleAboveAndBelowBedrock() throws ReflectiveOperationException {
        var scale = TerrainContext.class.getDeclaredField("ownMetres");
        scale.setAccessible(true);
        double original = scale.getDouble(null);
        try {
            scale.setDouble(null, SCALE);
            assertEquals(1_280, MagmaField.depthMetres(64, -64));
            assertEquals(6_000, MagmaField.depthMetres(64, -536));
        } finally {
            scale.setDouble(null, original);
        }
    }

    @Test
    void yellowstoneIsAbsentWithoutASiteAndKeepsItsRotatedEllipse() {
        assertTrue(MagmaField.yellowstoneBodies(null, SCALE, false).isEmpty());
        var site = new com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.Site(
                100, -200, Math.PI / 2, 64, new double[0], 64);
        var bodies = MagmaField.yellowstoneBodies(site, SCALE, false);
        assertEquals(2, bodies.size());
        assertEquals(bodies, MagmaField.yellowstoneBodies(site, SCALE, false));
        MagmaBody upper = bodies.get(0);
        assertEquals(MagmaBody.Kind.YELLOWSTONE, upper.kind());
        assertEquals(12_000, upper.radiusM());
        assertEquals(8_000, upper.radiusAcrossM());
        assertEquals(1.0, upper.footprintDistance(100, -1400, SCALE), 1e-9);
        assertEquals(1.0, upper.footprintDistance(900, -200, SCALE), 1e-9);
        assertTrue(MagmaField.strongest(bodies, 100, -1300, SCALE).isPresent());
        assertTrue(MagmaField.strongest(bodies, 1000, -200, SCALE).isEmpty());
        assertTrue(MagmaField.strongest(bodies, 100, -1700, SCALE).isEmpty());
        assertEquals(5000, upper.topM());
        assertEquals(16000, upper.bottomM());
        assertEquals(20000, bodies.get(1).topM());
        assertEquals(50000, bodies.get(1).bottomM());
        assertEquals(2 * Math.PI / 3 * 12 * 8 * 11, upper.volumeKm3(), 1e-9);
    }

    @Test
    void eruptionOnlyHalvesTheUpperMeltAndOriginalConstructorStaysCircular() {
        var site = new com.jeladastudios.ftsgeology.worldgen.relief.ReliefYellowstone.Site(
                0, 0, 0.7, 64, new double[0], 64);
        var before = MagmaField.yellowstoneBodies(site, SCALE, false);
        var after = MagmaField.yellowstoneBodies(site, SCALE, true);
        assertEquals(before.get(0).meltFraction() * 0.5, after.get(0).meltFraction());
        assertEquals(before.get(0).volumeKm3(), after.get(0).volumeKm3());
        assertEquals(before.get(0).temperatureC(), after.get(0).temperatureC());
        assertEquals(before.get(1), after.get(1));
        var original = new MagmaBody(MagmaBody.Kind.PLUME, 0, 0, 5000, 16000, 1000, 0.1, 770, 20, 1);
        assertEquals(original.radiusM(), original.radiusAcrossM());
        assertEquals(original.footprintDistance(50, 0, SCALE), original.footprintDistance(0, 50, SCALE));
    }

    @Test
    void aftermathMustBelongToThisSiteAndBeFinished() {
        assertFalse(MagmaAftermath.matches(10, 20, 10, 20, 100, 99));
        assertFalse(MagmaAftermath.matches(10, 20, 10, 20, 100, 36099));
        assertTrue(MagmaAftermath.matches(10, 20, 10, 20, 100, 36100));
        assertFalse(MagmaAftermath.matches(10, 20, 11, 20, 100, 50000));
    }

    @Test
    void readOnlyAftermathBridgeMatchesTheOwnersRecord() throws ReflectiveOperationException {
        Class<?> owner = com.jeladastudios.ftsgeology.volcano.preview.CalderaAftermath.class;
        var store = owner.getDeclaredMethod("store", net.minecraft.server.level.ServerLevel.class);
        assertTrue(Iterable.class.isAssignableFrom(store.getReturnType().getDeclaredField("kept").getType()));
        Class<?> kept = Class.forName(owner.getName() + "$Kept", false, owner.getClassLoader());
        assertEquals(net.minecraft.core.BlockPos.class, kept.getDeclaredField("origin").getType());
        assertEquals(long.class, kept.getDeclaredField("start").getType());
    }

    private static VolcanoField.Site site(int magnitude, double age, VolcanoType type) {
        return new VolcanoField.Site(0, 0, 64, 200, type, magnitude, SEED, 240, 200, 0,
                VolcanoSetting.LAND, age);
    }
}
