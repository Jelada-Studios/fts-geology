// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.panel;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import com.jeladastudios.ftsgeology.instrument.SeismicWave;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.network.PanelPacket;
import com.jeladastudios.ftsgeology.quake.DynamicRisk;
import com.jeladastudios.ftsgeology.quake.ExperimentHouses;
import com.jeladastudios.ftsgeology.quake.FeltShaking;
import com.jeladastudios.ftsgeology.quake.RiskReader;
import com.jeladastudios.ftsgeology.quake.ShakingMeasures;
import com.jeladastudios.ftsgeology.quake.risk.RiskScore;
import com.jeladastudios.ftsgeology.tectonics.DepthScale;
import com.jeladastudios.ftsgeology.util.Diagnostics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The server's half of the live data panel: a side panel a player opens with a key, showing the numbers behind what
 * the mod does where they stand, each with its unit and its formula, for tests and for the classroom (plan 356). Six
 * tabs: the risk score of the place (the student's formula, {@link RiskScore}), the quake going on (its size, the
 * distance, the P and S waves' times, the shaking and the ground acceleration there), the nearest volcano and the
 * weather ({@link NaturePanel}: read every two seconds while open), the nearest geyser or hot spring (read once a
 * second) and the ground under the player ({@link GeoPanel}: read as the risk tab is, after a move or ten seconds).
 *
 * <h2>What it costs</h2>
 * Nothing while nobody has it open: the client tells the server when its player opens the panel, changes tab or closes
 * it ({@code PanelRequestPacket}), and the tick handler returns at once on an empty list. For a player who has it open,
 * the quake tab is read four times a second (a nearest point along the rupture's trace, and the ground under the player,
 * as the shaking itself reads them every tick) and the risk tab every two seconds, and then only when the player has
 * moved to another column or ten seconds have passed: its reading looks for volcano cores in the loaded chunks around,
 * which is the dearest thing here. Nothing is ever loaded; a chunk that is not loaded reads as unknown.
 *
 * <h2>What it sends</h2>
 * Numbers only, by name, a few dozen of them ({@link PanelPacket}); the client puts names, units and formulas to them in
 * the player's own language. With the panel turned off in the config the server answers once that it is off.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class LivePanel {

    private LivePanel() {}

    /** The tabs, as the client and server name them over the wire; {@link #CLOSED} for none. */
    public static final int CLOSED = 0, RISK = 1, QUAKE = 2, VOLCANO = 3, WEATHER = 4, GEYSER = 5, GROUND = 6;
    /** How many tabs there are, {@link #CLOSED} not counted. */
    public static final int TABS = 6;

    /** Who may open the panel (the {@code panel.livePanel} setting). */
    public enum Access { OFF, OPERATORS, EVERYONE }

    /** Ticks between two quake readings (four a second) and two risk readings (one every two seconds). */
    private static final int QUAKE_EVERY = 5, RISK_EVERY = 40;
    /** Ticks between two readings of the volcano and the weather tabs ({@link NaturePanel}). */
    private static final int NATURE_EVERY = 40;
    /** Ticks between two readings of the geyser tab (once a second, as a core's model steps) and two looks at the ground tab. */
    private static final int GEYSER_EVERY = 20, GROUND_EVERY = 40;
    /** Ticks after which a risk reading is taken again though the player has not moved. */
    private static final int RISK_STALE = 200;

    /** Who has the panel open, and on which tab. Server thread only. */
    private static final Map<UUID, Watcher> OPEN = new HashMap<>();

    private static final class Watcher {
        int tab;
        /** Server tick of the next reading; 0 to read at once. */
        long nextAt;
        /** The column the last risk reading was taken at, and when; and what it read. */
        int riskX = Integer.MIN_VALUE, riskZ = Integer.MIN_VALUE;
        long riskAt;
        CompoundTag risk;
        /** The named house the last risk reading was of, or null for a bare place. */
        String riskHouse;
        /** The column the last ground reading was taken at, when, and what it read. */
        int groundX = Integer.MIN_VALUE, groundZ = Integer.MIN_VALUE;
        long groundAt;
        CompoundTag ground;
    }

    /** What the readings have cost since the server started: readings and nanoseconds, by tab, for the log. */
    private static long riskReads, riskNanos, quakeReads, quakeNanos, natureReads, natureNanos, geoReads, geoNanos;

    /** A player opened the panel on {@code tab}, moved to it, or closed the panel ({@link #CLOSED}). */
    public static void request(ServerPlayer player, int tab) {
        if (tab <= CLOSED || tab > TABS) {
            if (OPEN.remove(player.getUUID()) != null) logCost();
            return;
        }
        if (!allowed(player)) {
            OPEN.remove(player.getUUID());
            CompoundTag off = new CompoundTag();
            off.putBoolean("Denied", true);
            ModNetwork.sendTo(player, new PanelPacket(tab, off));
            return;
        }
        Watcher w = OPEN.computeIfAbsent(player.getUUID(), u -> new Watcher());
        w.tab = tab;
        w.nextAt = 0;
    }

    /** Whether this player may have the panel, by the config. */
    static boolean allowed(ServerPlayer player) {
        Access access = GeyserConfig.LIVE_PANEL.get();
        if (access == Access.EVERYONE) return true;
        if (access == Access.OFF) return false;
        MinecraftServer server = player.getServer();
        return player.hasPermissions(2) || (server != null && server.isSingleplayerOwner(player.getGameProfile()));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || OPEN.isEmpty()) return;
        MinecraftServer server = event.getServer();
        long now = server.getTickCount();
        Iterator<Map.Entry<UUID, Watcher>> it = OPEN.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Watcher> e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) {
                it.remove();
                continue;
            }
            Watcher w = e.getValue();
            if (now < w.nextAt) continue;
            if (w.tab == QUAKE) {
                w.nextAt = now + QUAKE_EVERY;
                long t0 = System.nanoTime();
                CompoundTag tag = quake(p);
                quakeNanos += System.nanoTime() - t0;
                quakeReads++;
                ModNetwork.sendTo(p, new PanelPacket(QUAKE, tag));
            } else if (w.tab == GEYSER) {
                w.nextAt = now + GEYSER_EVERY;
                long t0 = System.nanoTime();
                CompoundTag tag = GeoPanel.geyser(p.serverLevel(), p.getBlockX(), p.getBlockZ());
                geoNanos += System.nanoTime() - t0;
                geoReads++;
                ModNetwork.sendTo(p, new PanelPacket(GEYSER, tag));
            } else if (w.tab == GROUND) {
                w.nextAt = now + GROUND_EVERY;
                int x = p.getBlockX(), z = p.getBlockZ();
                if (w.ground == null || x != w.groundX || z != w.groundZ || now - w.groundAt >= RISK_STALE) {
                    long t0 = System.nanoTime();
                    w.ground = GeoPanel.ground(p.serverLevel(), x, z);
                    geoNanos += System.nanoTime() - t0;
                    geoReads++;
                    w.groundX = x;
                    w.groundZ = z;
                    w.groundAt = now;
                }
                ModNetwork.sendTo(p, new PanelPacket(GROUND, w.ground));
            } else if (w.tab == VOLCANO || w.tab == WEATHER) {
                w.nextAt = now + NATURE_EVERY;
                long t0 = System.nanoTime();
                CompoundTag tag = w.tab == VOLCANO ? NaturePanel.volcano(p) : NaturePanel.weather(p);
                natureNanos += System.nanoTime() - t0;
                natureReads++;
                ModNetwork.sendTo(p, new PanelPacket(w.tab, tag));
            } else {
                w.nextAt = now + RISK_EVERY;
                int x = p.getBlockX(), z = p.getBlockZ();
                // Inside a named house the house is read, once for as long as the player stays in it; elsewhere the
                // bare place, again whenever the player steps to another column.
                ExperimentHouses.House house = houseAt(p.serverLevel(), x, z);
                String name = house == null ? null : house.name;
                boolean moved = !Objects.equals(name, w.riskHouse) || house == null && (x != w.riskX || z != w.riskZ);
                if (w.risk == null || moved || now - w.riskAt >= RISK_STALE) {
                    long t0 = System.nanoTime();
                    w.risk = house != null ? house(p.serverLevel(), house, x, z) : risk(p.serverLevel(), x, z);
                    w.riskHouse = name;
                    riskNanos += System.nanoTime() - t0;
                    riskReads++;
                    w.riskX = x;
                    w.riskZ = z;
                    w.riskAt = now;
                }
                CompoundTag tag = w.risk.copy();
                tag.putBoolean("QuakeOn", quakeHere(p));
                ModNetwork.sendTo(p, new PanelPacket(RISK, tag));
            }
        }
    }

    /**
     * Whether a quake has still to pass where this player stands, for the risk tab's note: the quake the quake tab would
     * show (the one shaking the player hardest), its waves not yet gone by. A quake's record is kept until its waves have
     * reached the farthest place it is felt, minutes for a large one, so "any quake kept" said a quake was going on long
     * after the ground here had gone still.
     */
    static boolean quakeHere(ServerPlayer player) {
        if (!FeltShaking.anyGoingOn()) return false;
        FeltShaking.Live q = FeltShaking.live(player);
        return q != null && PanelMath.notYetPassed(player.serverLevel().getGameTime(), q.pWave(), q.sWave(), q.lasts());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (OPEN.remove(event.getEntity().getUUID()) != null) logCost();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        OPEN.clear();
    }

    /** The readings' cost so far, to the verbose log, when a panel is closed. */
    private static void logCost() {
        Diagnostics.info("live panel: {} risk readings, {} ms each on average; {} quake readings, {} ms each; {} volcano and weather readings, {} ms each; {} geyser and ground readings, {} ms each",
                riskReads, PanelFormat.fixed(riskReads == 0 ? 0.0 : riskNanos / 1.0e6 / riskReads, 3),
                quakeReads, PanelFormat.fixed(quakeReads == 0 ? 0.0 : quakeNanos / 1.0e6 / quakeReads, 3),
                natureReads, PanelFormat.fixed(natureReads == 0 ? 0.0 : natureNanos / 1.0e6 / natureReads, 3),
                geoReads, PanelFormat.fixed(geoReads == 0 ? 0.0 : geoNanos / 1.0e6 / geoReads, 3));
    }

    // === The tabs ============================================================

    /** The named house of the experiment whose box (across) the column is in, or null. */
    static ExperimentHouses.House houseAt(ServerLevel level, int x, int z) {
        ExperimentHouses houses = ExperimentHouses.peek(level);
        if (houses == null) return null;
        for (ExperimentHouses.House h : houses.all()) {
            if (x >= h.minX && x <= h.maxX && z >= h.minZ && z <= h.maxZ) return h;
        }
        return null;
    }

    /** The risk tab: the score where the player stands, as {@code /geology risk} gives it for a bare place. */
    static CompoundTag risk(ServerLevel level, int x, int z) {
        RiskReader.Place place = RiskReader.place(level, x, z);
        CompoundTag t = fill(place.inputs(), place.volcanoes(), place.ground(), x, z);
        time(t, level, x, z);
        return t;
    }

    /**
     * The risk tab inside a named house: the house's own reading, as {@code /geology risk <house>} gives it (its D, its
     * footing, its height, its isolators and the ground under its footing), read as it stands where its chunks are
     * loaded and from its snapshot where not. The bare place where the house has no reading.
     */
    static CompoundTag house(ServerLevel level, ExperimentHouses.House h, int x, int z) {
        boolean now = ExperimentHouses.loaded(level, h);
        ExperimentHouses.Profile profile = now ? ExperimentHouses.measure(level, h) : h.profile();
        RiskScore.Inputs in = RiskReader.inputs(profile);
        if (in == null) return risk(level, x, z);
        CompoundTag t = fill(in, profile.volcanoes(), RiskScore.ground(profile.soilClass()), x, z);
        time(t, level, x, z);
        t.putString("House", h.name);
        t.putBoolean("Snapshot", !now);
        t.putInt("Height", profile.height());
        t.putString("Material", profile.material() == null ? "" : profile.material());
        t.putBoolean("Isolator", in.isolator());
        return t;
    }

    /** The risk tab's numbers for a reading, the place's or a house's. */
    private static CompoundTag fill(RiskScore.Inputs in, List<RiskReader.Volcano> volcanoes, RiskScore.Ground ground,
                                    int x, int z) {
        RiskScore.Params p = RiskReader.params();
        RiskScore.Result r = RiskScore.score(in, p);
        CompoundTag t = new CompoundTag();
        t.putInt("X", x);
        t.putInt("Z", z);
        t.putDouble("Score", r.score());
        t.putDouble("F", r.f());
        t.putDouble("V", r.v());
        t.putDouble("L", r.l());
        t.putDouble("M", r.m());
        t.putDouble("T", r.t());
        t.putDouble("I", r.i());
        // H, the height term: a bare place has no height, so 1; a house its own. The scale for the formula's line.
        t.putDouble("HTerm", r.h());
        t.putDouble("HeightScale", p.heightScale());
        // G, the topography term, a proposal off by default: its value, the scale and the relief it came from.
        t.putDouble("GTerm", r.g());
        t.putDouble("TopoScale", p.topographyScale());
        t.putDouble("Relief", in.relief());
        t.putDouble("A", r.a());
        t.putDouble("B", r.b());
        t.putDouble("C", r.c());
        t.putDouble("DFault", in.faultDistance());
        // The volcano named: the strongest of those that reach here, or the nearest where none does.
        RiskReader.Volcano v = RiskReader.named(volcanoes, r);
        t.putDouble("DVolcano", v.distance());
        t.putDouble("Reach", v.reach());
        t.putString("VolcanoKind", v.kind());
        t.putDouble("VPower", v.term().weight());
        t.putInt("VCount", r.volcanoCount());
        t.putString("VMode", p.volcanoMode().name());
        t.putDouble("S", in.soil());
        t.putString("Ground", ground == null ? "" : RiskScore.name(ground));
        // On ground wetter or looser than dry soil, what the same reading would score on dry soil.
        double dry = RiskReader.soil(RiskScore.Ground.SOIL);
        if (RiskScore.softerThanSoil(ground) && !Double.isNaN(in.soil()) && !Double.isNaN(dry)) {
            t.putDouble("Dry", RiskScore.onDrySoil(in, p, dry).score());
            t.putDouble("DrySoil", dry);
        }
        t.putDouble("D", in.durability());
        t.putDouble("H", in.footing());
        // The constants the formulas on the panel are written with.
        t.putDouble("FaultTop", p.faultTop());
        t.putDouble("FaultOffset", p.faultOffset());
        t.putDouble("VolcanoTop", p.volcanoTop());
        t.putDouble("VolcanoOffset", p.volcanoOffset());
        t.putDouble("AshFloor", p.ashFloor());
        t.putDouble("SoilPeak", p.soilPeak());
        t.putDouble("SoilWidth", p.soilWidth());
        t.putDouble("FootingScale", p.footingScale());
        return t;
    }

    /**
     * The risk's time terms where the player stands ({@link DynamicRisk}), onto the risk tab's numbers: the time since
     * the last quake here, the aftershock rate and its share of the main shock's, the nearest stretch of boundary's clock
     * and chance, and how far ruptures beside it brought it on; the score with them joined on where the config weights
     * them. Read with the rest of the tab, every two seconds at most and then only after a move or ten seconds.
     */
    private static void time(CompoundTag t, ServerLevel level, int x, int z) {
        DynamicRisk.Reading d = DynamicRisk.read(level, x, z);
        t.putDouble("Since", d.minutesSince());
        t.putDouble("LastMw", d.lastMagnitude());
        t.putDouble("AfterRate", d.aftershockRate());
        t.putDouble("AfterShare", d.aftershockShare());
        t.putBoolean("AfterFire", d.aftershocksFire());
        t.putDouble("AfterFrom", DynamicRisk.FROM);
        t.putDouble("ClockFill", d.clockFill());
        t.putDouble("ClockProb", d.clockChance());
        t.putDouble("ClockDays", d.clockDays());
        t.putDouble("Held", d.heldDays());
        t.putDouble("Mean", d.meanDays());
        t.putDouble("SegDist", d.faultDistance());
        t.putDouble("Stress", d.stressDays());
        t.putDouble("StressShare", d.stressShare());
        if (DynamicRisk.weighted()) {
            t.putDouble("Dyn", DynamicRisk.score(t.getDouble("Score"), d));
            t.putDouble("WA", GeyserConfig.RISK_AFTERSHOCK_WEIGHT.get());
            t.putDouble("WK", GeyserConfig.RISK_CLOCK_WEIGHT.get());
        }
    }

    /** The quake tab: the quake shaking the player hardest, or {@code None} when there is none. */
    static CompoundTag quake(ServerPlayer player) {
        CompoundTag t = new CompoundTag();
        FeltShaking.Live q = FeltShaking.live(player);
        if (q == null) {
            t.putBoolean("None", true);
            return t;
        }
        long now = player.serverLevel().getGameTime();
        double mpb = DepthScale.metresPerBlockHorizontal();
        double pace = FeltShaking.pace();
        double vp = SeismicWave.VP / 1000.0, vs = SeismicWave.VS / 1000.0;
        double epicentre = Math.hypot(player.getX() - (q.epicentre().getX() + 0.5), player.getZ() - (q.epicentre().getZ() + 0.5));
        double r = PanelMath.hypocentralKm(q.distance(), q.depthMetres(), mpb);
        double lawMmi = ShakingMeasures.mercalli(q.law());
        double mmi = ShakingMeasures.mercalli(q.intensity());
        t.putDouble("Mw", q.magnitude());
        t.putDouble("M0", PanelMath.momentNm(q.magnitude()));
        t.putDouble("DepthKm", q.depthMetres() / 1000.0);
        t.putDouble("Mpb", mpb);
        t.putDouble("EpiBlocks", epicentre);
        t.putDouble("EpiKm", PanelMath.km(epicentre, mpb));
        t.putDouble("RupBlocks", q.distance());
        t.putDouble("RupKm", PanelMath.km(q.distance(), mpb));
        t.putDouble("HypoKm", r);
        t.putDouble("Vp", vp);
        t.putDouble("Vs", vs);
        t.putDouble("Tp", PanelMath.travelSeconds(r, vp));
        t.putDouble("Ts", PanelMath.travelSeconds(r, vs));
        t.putDouble("Gap", PanelMath.gapSeconds(r, vp, vs));
        t.putDouble("RunS", (q.sent() - q.startAt()) / 20.0 / pace);
        t.putDouble("Pace", pace);
        t.putString("Status", PanelMath.status(now, q.pWave(), q.sWave(), q.lasts()).name());
        t.putDouble("PIn", (q.pWave() - now) / 20.0);
        t.putDouble("SIn", (q.sWave() - now) / 20.0);
        t.putDouble("Shaken", PanelMath.shakenSeconds(now, q.pWave(), q.sWave(), q.lasts()) / pace);
        t.putDouble("Lasts", q.lasts() / 20.0 / pace);
        // The site's two parts: the ground and the rupture's way, then the lie of the land on top of them.
        double siteMmi = ShakingMeasures.mercalli(q.law() + q.ground() + q.directivity());
        t.putDouble("LawMmi", lawMmi);
        t.putDouble("SiteMmi", siteMmi - lawMmi);
        t.putDouble("TopoMmi", mmi - siteMmi);
        t.putDouble("Relief", com.jeladastudios.ftsgeology.quake.SiteResponse.relief(player.serverLevel(), player.getBlockX(), player.getBlockZ()));
        t.putBoolean("TopoOn", com.jeladastudios.ftsgeology.config.GeyserConfig.TOPOGRAPHIC_AMPLIFICATION.get());
        t.putDouble("Mmi", mmi);
        t.putDouble("Pga", ShakingMeasures.pgaG(mmi));
        t.putBoolean("Felt", q.felt());
        t.putDouble("Range", q.range());
        return t;
    }
}
