// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.panel;

import com.jeladastudios.ftsgeology.blockentity.VolcanoCoreBlockEntity;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.quake.RiskReader;
import com.jeladastudios.ftsgeology.quake.risk.RiskScore;
import com.jeladastudios.ftsgeology.volcano.EruptionStyle;
import com.jeladastudios.ftsgeology.volcano.PyroclasticFlow;
import com.jeladastudios.ftsgeology.volcano.VolcanoEruption;
import com.jeladastudios.ftsgeology.volcano.VolcanoField;
import com.jeladastudios.ftsgeology.volcano.VolcanoType;
import com.jeladastudios.ftsgeology.weather.Atmosphere;
import com.jeladastudios.ftsgeology.weather.Meteorology;
import com.jeladastudios.ftsgeology.weather.Moisture;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * The live panel's volcano and weather tabs ({@link LivePanel#VOLCANO}, {@link LivePanel#WEATHER}): the numbers behind
 * the nearest volcano and the air where the player stands, read every two seconds while a player has the tab open,
 * never otherwise.
 *
 * <p><b>The volcano</b> is the nearer of the nearest volcano core in a loaded chunk within
 * {@link RiskReader#CORE_SEARCH} blocks and the nearest large volcano of the world's plan ({@link VolcanoField}); a
 * core this near a planned one is that one's own and is read in its place. Its phase, the time to its next eruption by
 * its own clock and the time its eruption still has to run are known only from its core, so only where its chunk is
 * loaded. The reach of its largest eruption is the risk score's ({@link RiskReader#reach}): the farthest of its bombs,
 * its pyroclastic flows' energy line down to the player's ground and its lava, each given apart. V's share is what
 * this one volcano gives the score where the player stands.</p>
 *
 * <p><b>The weather</b> is what the mod's own instruments read ({@link Meteorology}): the pressure at sea level and at
 * the player's height, its change over three game hours, the temperature, the relative humidity and the dew point from
 * them (Magnus, as the mod's air water works it), the wind and the rain. Where PMWeather is installed the panel says
 * that its weather is its own and not read here.</p>
 *
 * <p>What it costs: the volcano tab looks through the loaded chunks round the player for a core, as the risk tab does;
 * the weather tab a handful of readings. Server thread.</p>
 */
public final class NaturePanel {

    private NaturePanel() {}

    /** Cores this near a large volcano of the plan are taken for its own. */
    private static final int SAME_VOLCANO = 64;
    /** The crater radius taken for a large volcano of the plan whose core is not loaded, as the risk score takes it. */
    private static final int LARGE_CRATER = 5;

    /** The volcano tab's numbers. */
    static CompoundTag volcano(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        int x = player.getBlockX(), z = player.getBlockZ();
        CompoundTag t = new CompoundTag();
        VolcanoCoreBlockEntity core = nearestCore(level, x, z);
        VolcanoField.Site site = VolcanoField.nearestLarge(level, x, z);
        double dCore = core == null ? Double.MAX_VALUE : Math.hypot(core.getBlockPos().getX() - x, core.getBlockPos().getZ() - z);
        double dSite = site == null ? Double.MAX_VALUE : Math.hypot(site.x() - x, site.z() - z);
        if (core == null && site == null) {
            t.putBoolean("None", true);
            return t;
        }
        boolean useCore = core != null && (dCore <= dSite
                || Math.hypot(core.getBlockPos().getX() - site.x(), core.getBlockPos().getZ() - site.z()) <= SAME_VOLCANO);
        VolcanoType type;
        int magnitude, craterR, summitY, vx, vz;
        String kind;
        if (useCore) {
            BlockPos p = core.getBlockPos();
            type = core.volcanoKind() == null ? VolcanoType.STRATOVOLCANO : core.volcanoKind();
            magnitude = core.magnitude();
            craterR = core.craterRadius();
            summitY = p.getY() + 1;
            vx = p.getX();
            vz = p.getZ();
            kind = core.kindKey();
            String phase = core.phase() == VolcanoCoreBlockEntity.Phase.ERUPTING ? "ERUPTING"
                    : core.phase() == VolcanoCoreBlockEntity.Phase.RUMBLING ? "RUMBLING"
                    : core.isRestless() ? "RESTLESS" : core.cold(level) ? "COLD" : "DORMANT";
            t.putString("Phase", phase);
            if (!"COLD".equals(phase) && !"ERUPTING".equals(phase)) t.putDouble("NextS", core.ticksToEruption() / 20.0);
            if ("ERUPTING".equals(phase)) t.putDouble("LeftS", core.eruptionLeft() / 20.0);
            t.putBoolean("Plinian", core.plinianComing());
        } else {
            type = site.type();
            magnitude = site.magnitude();
            craterR = LARGE_CRATER;
            summitY = site.summitY();
            vx = site.x();
            vz = site.z();
            kind = site.kindKey();
            t.putString("Phase", "UNLOADED");
        }
        int groundY = RiskReader.groundY(level, x, z);
        int ground = groundY == Integer.MIN_VALUE ? player.getBlockY() : groundY;
        EruptionStyle style = EruptionStyle.of(type, magnitude, false);
        double bombs = VolcanoEruption.bombReach(magnitude, craterR, style.reach);
        double flows = style.flows ? PyroclasticFlow.energyLineRun(summitY, magnitude, ground) : 0.0;
        double lava = VolcanoCoreBlockEntity.lavaReach(magnitude);
        double reach = RiskScore.largestReach(bombs, flows, lava);
        double d = Math.hypot(vx - x, vz - z);
        double power = RiskReader.power(level, type, magnitude, craterR, summitY);
        RiskScore.Params p = RiskReader.params();
        t.putString("Kind", kind == null ? "" : kind);
        t.putInt("M", magnitude);
        t.putInt("VX", vx);
        t.putInt("VZ", vz);
        t.putDouble("Dist", d);
        t.putDouble("Mpb", com.jeladastudios.ftsgeology.tectonics.DepthScale.metresPerBlockHorizontal());
        t.putInt("Crater", craterR);
        t.putDouble("Bombs", bombs);
        t.putBoolean("Flows", style.flows);
        t.putDouble("FlowRun", flows);
        t.putInt("Summit", summitY);
        t.putInt("Ground", ground);
        t.putDouble("Lava", lava);
        t.putDouble("Reach", reach);
        t.putBoolean("Inside", d <= reach);
        t.putDouble("Power", power);
        t.putDouble("PowerReach", GeyserConfig.RISK_VOLCANO_POWER_REACH.get());
        t.putDouble("Share", d <= reach ? power * RiskScore.volcanoShare(d, p) : p.ashFloor());
        t.putDouble("VolcanoTop", p.volcanoTop());
        t.putDouble("VolcanoOffset", p.volcanoOffset());
        t.putDouble("AshFloor", p.ashFloor());
        return t;
    }

    /** The nearest volcano core in a loaded chunk within {@link RiskReader#CORE_SEARCH} blocks, or null. */
    private static VolcanoCoreBlockEntity nearestCore(ServerLevel level, int x, int z) {
        int chunks = RiskReader.CORE_SEARCH >> 4;
        VolcanoCoreBlockEntity best = null;
        long bestD = (long) RiskReader.CORE_SEARCH * RiskReader.CORE_SEARCH;
        for (int cx = (x >> 4) - chunks; cx <= (x >> 4) + chunks; cx++) {
            for (int cz = (z >> 4) - chunks; cz <= (z >> 4) + chunks; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof VolcanoCoreBlockEntity c) || c.isRemoved() || c.isFieldPending()) continue;
                    long dx = c.getBlockPos().getX() - x, dz = c.getBlockPos().getZ() - z;
                    if (dx * dx + dz * dz <= bestD) {
                        bestD = dx * dx + dz * dz;
                        best = c;
                    }
                }
            }
        }
        return best;
    }

    /** The weather tab's numbers. */
    static CompoundTag weather(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        BlockPos pos = player.blockPosition();
        CompoundTag t = new CompoundTag();
        double sea = Meteorology.seaLevelPressure(level, pos);
        double alt = Meteorology.altitude(level, pos);
        double temp = Meteorology.temperature(level, pos);
        double rh = Meteorology.humidity(level, pos);
        double q = rh * Moisture.saturation(temp);
        double[] wind = Meteorology.wind(level, pos);
        t.putDouble("Sea", sea);
        t.putDouble("Station", Meteorology.stationPressure(level, pos));
        t.putDouble("Alt", alt);
        t.putDouble("Tendency", Meteorology.tendency(level, pos));
        t.putDouble("Temp", temp);
        t.putDouble("Rh", rh);
        t.putDouble("Q", q);
        t.putDouble("Dew", Moisture.dewPoint(q));
        t.putDouble("Wind", wind[0]);
        t.putDouble("Knots", Meteorology.knots(wind[0]));
        t.putDouble("From", wind[1]);
        t.putString("Compass", Atmosphere.compass(wind[1]));
        t.putDouble("Rain", Meteorology.rainRate(level, pos));
        t.putBoolean("Pmw", net.minecraftforge.fml.ModList.get().isLoaded("pmweather"));
        return t;
    }
}
