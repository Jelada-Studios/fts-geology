// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.network.PanelRequestPacket;
import com.jeladastudios.ftsgeology.panel.LivePanel;
import com.jeladastudios.ftsgeology.panel.GeoMath;
import com.jeladastudios.ftsgeology.panel.PanelFormat;
import com.jeladastudios.ftsgeology.panel.PanelMath;
import com.jeladastudios.ftsgeology.quake.Topography;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * The client's half of the live data panel ({@link LivePanel}): a translucent table at the right edge of the screen,
 * opened with its key ({@link ClientSetup#LIVE_PANEL}, F7 unless changed). Each press goes on to the next tab, and the
 * press after the last closes it. Each row is a quantity, its value, its unit and the formula it comes from; the
 * server sends the numbers, and the names, units and formulas are put to them here, in the player's language.
 *
 * <p>Hidden under the F3 screen, which uses the same edge, and with the interface hidden (F1). The table shrinks to
 * fit a small window or a large interface scale, never grows, and may take the whole width of the screen to stay
 * readable: it shrinks in whole screen pixels where it can, so the letters stay sharp rather than smeared.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientLivePanel {

    private ClientLivePanel() {}

    private static final String K = "panel.fts_geology.";

    /** The tab open, {@link LivePanel#CLOSED} for none. */
    private static int tab = LivePanel.CLOSED;
    /** The last numbers for the open tab; null until the server answers. */
    private static CompoundTag data;

    /** The server's numbers for a tab; kept only when that tab is the one open. */
    public static void receive(int forTab, CompoundTag numbers) {
        if (forTab == tab) data = numbers;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) return;
        while (ClientSetup.LIVE_PANEL.consumeClick()) {
            tab = (tab + 1) % (LivePanel.TABS + 1);
            data = null;
            ModNetwork.CHANNEL.sendToServer(new PanelRequestPacket(tab));
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        tab = LivePanel.CLOSED;
        data = null;
    }

    // === Drawing =============================================================

    /** One line of the table. */
    private record Row(Component name, String value, Component unit, Component formula) {}

    private static final int PAD = 4, GAP = 8, LINE = 10, EDGE = 4;
    /** What the formulas have of the panel at the least, however wide the other columns are: some thirty letters. */
    private static final int FORMULA_LEAST = 150;
    /** The height of one toast slot, GUI pixels (ToastComponent's). */
    private static final int TOAST_SLOT = 32;
    /** Dark enough behind the text that the grey of the closed tabs and the units still reads over snow at noon. */
    private static final int BACK = 0xB8000000, TITLE = 0xFFFFFFFF, HEAD = 0xFFB4B4B4, NAME = 0xFFE0E0E0,
            VALUE = 0xFFFFFF55, UNIT = 0xFFC0C0C0, FORMULA = 0xFF9FD4FF, NOTE = 0xFFFFC060, OFF = 0xFFA0A0A0;

    /** The overlay (registered in {@link ClientSetup}): draws the table when the panel is open. */
    public static void render(ForgeGui gui, GuiGraphics g, float partialTick, int width, int height) {
        if (tab == LivePanel.CLOSED) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.options.renderDebug || mc.player == null) return;
        Font font = mc.font;

        List<Component> notes = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        if (data == null) {
            notes.add(Component.translatable(K + "waiting"));
        } else if (data.getBoolean("Denied")) {
            notes.add(Component.translatable(K + "denied"));
        } else if (tab == LivePanel.RISK) {
            riskRows(data, rows, notes);
        } else if (tab == LivePanel.VOLCANO) {
            volcanoRows(data, rows, notes);
        } else if (tab == LivePanel.WEATHER) {
            weatherRows(data, rows, notes);
        } else if (tab == LivePanel.GEYSER) {
            geyserRows(data, rows, notes);
        } else if (tab == LivePanel.GROUND) {
            groundRows(data, rows, notes);
        } else {
            quakeRows(data, rows, notes);
        }

        // The title line: the panel's name, the tabs with the open one bright, and the key.
        Component key = ClientSetup.LIVE_PANEL.getTranslatedKeyMessage();
        List<Component> tabs = List.of(Component.translatable(K + "tab.risk"), Component.translatable(K + "tab.quake"),
                Component.translatable(K + "tab.volcano"), Component.translatable(K + "tab.weather"),
                Component.translatable(K + "tab.geyser"), Component.translatable(K + "tab.ground"));
        Component title = Component.translatable(K + "title");
        Component hint = Component.translatable(K + "keys", key);
        int titleW = font.width(title) + GAP;
        for (Component t : tabs) titleW += font.width(t) + GAP;
        titleW += font.width("[]") + font.width(hint);

        Component[] heads = {Component.translatable(K + "col.name"), Component.translatable(K + "col.value"),
                Component.translatable(K + "col.unit"), Component.translatable(K + "col.formula")};
        int[] col = new int[4];
        for (int i = 0; i < 4; i++) col[i] = font.width(heads[i]);
        for (Row r : rows) {
            col[0] = Math.max(col[0], font.width(r.name));
            col[1] = Math.max(col[1], font.width(r.value));
            col[2] = Math.max(col[2], font.width(r.unit));
            col[3] = Math.max(col[3], font.width(r.formula));
        }
        // A long formula or note goes on in the next line: one of them made the whole panel shrink until it could not
        // be read. The formulas take what the other columns leave of the screen, and never less than FORMULA_LEAST.
        col[3] = Math.min(col[3], Math.max(FORMULA_LEAST, (int) (width - 2 * EDGE) - 2 * PAD - 3 * GAP - col[0] - col[1] - col[2]));
        List<List<FormattedCharSequence>> formulas = new ArrayList<>();
        int formulaLines = 0;
        for (Row r : rows) {
            List<FormattedCharSequence> cut = font.split(r.formula, col[3]);
            formulas.add(cut);
            formulaLines += Math.max(1, cut.size());
        }
        int tableW = col[0] + col[1] + col[2] + col[3] + 3 * GAP;
        int w = Math.max(titleW, tableW);
        int noteW = 0;
        for (Component n : notes) noteW = Math.max(noteW, font.width(n));
        w = Math.max(w, Math.min(noteW, (int) (width - 2 * EDGE) - 2 * PAD));
        List<FormattedCharSequence> noteLines = new ArrayList<>();
        for (Component n : notes) noteLines.addAll(font.split(n, w));
        int lines = 1 + noteLines.size() + (rows.isEmpty() ? 0 : 1 + formulaLines);
        int panelW = w + 2 * PAD, panelH = lines * LINE + 2 * PAD;

        // Shrunk only as far as it must to fit, and then down to a whole number of screen pixels for each of its own,
        // so the font is drawn sharp; below one screen pixel it shrinks freely, as nothing sharper is left.
        // Under the toasts while any shows (an advancement's comes up in a quake), each a slot of TOAST_SLOT down from the top.
        int top = EDGE;
        java.util.BitSet slots = ((com.jeladastudios.ftsgeology.mixin.ToastComponentAccessor) mc.getToasts()).fts_geology$occupiedSlots();
        if (!slots.isEmpty()) top = slots.length() * TOAST_SLOT + EDGE;
        float fit = Math.min(1.0f, Math.min((width - 2.0f * EDGE) / panelW, (height - top - EDGE) / (float) panelH));
        double guiScale = mc.getWindow().getGuiScale();
        double pixels = Math.floor(fit * guiScale + 1.0e-4);
        float scale = pixels >= 1.0 ? (float) (pixels / guiScale) : fit;
        double left = Math.round((width - EDGE - panelW * scale) * guiScale) / guiScale;
        g.pose().pushPose();
        g.pose().translate(left, top, 0);
        g.pose().scale(scale, scale, 1.0f);
        g.fill(0, 0, panelW, panelH, BACK);
        int y = PAD + 1;
        int x = PAD;
        g.drawString(font, title, x, y, TITLE, false);
        x += font.width(title) + GAP;
        for (int i = 0; i < tabs.size(); i++) {
            boolean open = i + 1 == tab;
            Component t = tabs.get(i);
            g.drawString(font, open ? Component.literal("[").append(t).append("]") : t, x, y, open ? VALUE : OFF, false);
            x += font.width(t) + GAP + (open ? font.width("[]") : 0);
        }
        g.drawString(font, hint, panelW - PAD - font.width(hint), y, HEAD, false);
        y += LINE;
        for (FormattedCharSequence n : noteLines) {
            g.drawString(font, n, PAD, y, NOTE, false);
            y += LINE;
        }
        if (!rows.isEmpty()) {
            int[] at = {PAD, PAD + col[0] + GAP, PAD + col[0] + col[1] + 2 * GAP, PAD + col[0] + col[1] + col[2] + 3 * GAP};
            for (int i = 0; i < 4; i++) g.drawString(font, heads[i], at[i], y, HEAD, false);
            y += LINE;
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                g.drawString(font, r.name, at[0], y, NAME, false);
                // Values to the right of their column, so the decimal points line up.
                g.drawString(font, r.value, at[1] + col[1] - font.width(r.value), y, VALUE, false);
                // No unit beside a value that is not there.
                if (!"-".equals(r.value)) g.drawString(font, r.unit, at[2], y, UNIT, false);
                for (FormattedCharSequence part : formulas.get(i)) {
                    g.drawString(font, part, at[3], y, FORMULA, false);
                    y += LINE;
                }
                if (formulas.get(i).isEmpty()) y += LINE;
            }
        }
        g.pose().popPose();
    }

    // === The tabs' rows ======================================================

    private static Component unit(String name) {
        return name.isEmpty() ? Component.empty() : Component.translatable(K + "unit." + name);
    }

    private static Row row(String name, String value, String unit, Component formula) {
        return new Row(Component.translatable(K + name), value, unit(unit), formula);
    }

    private static Component f(String key, Object... args) {
        return Component.translatable(K + key, args);
    }

    /** A whole number of blocks as text, for the formula's constants. */
    private static String whole(double v) {
        return String.valueOf(Math.round(v));
    }

    private static String dec(CompoundTag t, String name, int places) {
        return PanelFormat.fixed(t.getDouble(name), places);
    }

    private static void riskRows(CompoundTag t, List<Row> rows, List<Component> notes) {
        String house = t.getString("House");
        if (house.isEmpty()) notes.add(f("risk.place", t.getInt("X"), t.getInt("Z")));
        else notes.add(f(t.getBoolean("Snapshot") ? "risk.house_snapshot" : "risk.house", house, dec(t, "D", 0),
                dec(t, "H", 1), t.getInt("Height")));
        if (t.getBoolean("QuakeOn")) notes.add(f("risk.quake_on", ClientSetup.LIVE_PANEL.getTranslatedKeyMessage()));
        rows.add(row("risk.score", dec(t, "Score", 2), "score", f(t.getDouble("TopoScale") > 0 ? "risk.score.formula_g"
                : "risk.score.formula")));
        if (t.contains("Dry")) {
            rows.add(row("risk.dry", dec(t, "Dry", 2), "score", f("risk.dry.formula", dec(t, "DrySoil", 2), dec(t, "S", 2))));
        }
        rows.add(row("risk.f", dec(t, "F", 4), "", f("risk.f.formula", dec(t, "FaultTop", 0), dec(t, "FaultOffset", 0))));
        rows.add(row("risk.d_fault", dec(t, "DFault", 0), "blocks", f("risk.d_fault.formula")));
        double dv = t.getDouble("DVolcano");
        int count = t.getInt("VCount");
        String mode = t.getString("VMode");
        Component vf;
        if (Double.isNaN(dv)) vf = f("risk.v.none", dec(t, "AshFloor", 2));
        else if (count == 0) vf = f("risk.v.out", dec(t, "AshFloor", 2));
        else if ("SUM".equals(mode)) vf = f("risk.v.sum", dec(t, "VolcanoTop", 0), dec(t, "VolcanoOffset", 0));
        else if ("STRONGEST".equals(mode)) vf = f("risk.v.strongest", dec(t, "VolcanoTop", 0), dec(t, "VolcanoOffset", 0));
        else vf = f("risk.v.formula", dec(t, "VolcanoTop", 0), dec(t, "VolcanoOffset", 0));
        rows.add(row("risk.v", dec(t, "V", 4), "", vf));
        if (count > 0 && !"NEAREST_COVERING".equals(mode)) {
            rows.add(row("risk.v_count", String.valueOf(count), "", f("risk.v_count.note")));
            rows.add(row("risk.v_power", dec(t, "VPower", 2), "", f("risk.v_power.formula")));
        }
        String kind = t.getString("VolcanoKind");
        Component which = Double.isNaN(dv) ? f("risk.d_volcano.none")
                : kind.isEmpty() ? f("risk.d_volcano.some") : Component.translatable("volcano.fts_geology.kind." + kind);
        rows.add(row("risk.d_volcano", dec(t, "DVolcano", 0), "blocks", which));
        rows.add(row("risk.reach", dec(t, "Reach", 0), "blocks", f("risk.reach.formula")));
        rows.add(row("risk.l", dec(t, "L", 3), "", f("risk.l.formula", dec(t, "SoilPeak", 2), dec(t, "SoilWidth", 2))));
        String ground = t.getString("Ground");
        rows.add(row("risk.s", dec(t, "S", 2), "", ground.isEmpty() ? f("risk.s.unknown")
                : Component.translatable("command.fts_geology.built.risk_ground." + ground)));
        rows.add(row("risk.m", dec(t, "M", 2), "", f("risk.m.formula", dec(t, "D", 0))));
        rows.add(row("risk.t", dec(t, "T", 2), "", f("risk.t.formula", dec(t, "FootingScale", 0), dec(t, "H", 1))));
        rows.add(row("risk.i", dec(t, "I", 2), "", f("risk.i.formula")));
        rows.add(row("risk.h", dec(t, "HTerm", 2), "", t.getDouble("HeightScale") > 0
                ? f("risk.h.formula", dec(t, "HeightScale", 0)) : f("risk.h.off")));
        if (t.getDouble("TopoScale") > 0) {
            rows.add(row("risk.g", dec(t, "GTerm", 2), "", f("risk.g.formula", whole(Topography.FLAT),
                    whole(Topography.FULL - Topography.FLAT), dec(t, "TopoScale", 0))));
            rows.add(row("risk.relief", Double.isNaN(t.getDouble("Relief")) ? "-" : dec(t, "Relief", 1), "blocks",
                    f("risk.relief.formula")));
        }
        if (!house.isEmpty()) rows.add(row("risk.height", String.valueOf(t.getInt("Height")), "blocks", f("risk.height.formula")));
        rows.add(row("risk.weights", dec(t, "A", 2) + " / " + dec(t, "B", 2) + " / " + dec(t, "C", 2), "",
                f("risk.weights.formula")));
        timeRows(t, rows);
    }

    /**
     * The risk's time terms (the server's {@code DynamicRisk}): beside the score, not in it unless the config weights
     * them, in which case the score with them joined on is the last row.
     */
    private static void timeRows(CompoundTag t, List<Row> rows) {
        if (!t.contains("AfterRate")) return;
        boolean quake = !Double.isNaN(t.getDouble("Since"));
        rows.add(row("risk.since", dec(t, "Since", 1), "min", quake ? f("risk.since.formula", dec(t, "LastMw", 1))
                : f("risk.since.none")));
        rows.add(row("risk.aftershocks", dec(t, "AfterRate", 2), "per_day", f(t.getBoolean("AfterFire")
                ? "risk.aftershocks.formula" : "risk.aftershocks.held", dec(t, "AfterFrom", 1))));
        rows.add(row("risk.aftershock_share", dec(t, "AfterShare", 3), "", f("risk.aftershock_share.formula")));
        boolean segment = !Double.isNaN(t.getDouble("ClockFill"));
        rows.add(row("risk.clock_fill", dec(t, "ClockFill", 2), "", segment ? f("risk.clock_fill.formula", dec(t, "Held", 0),
                dec(t, "Mean", 0), dec(t, "SegDist", 0)) : f("risk.clock.none")));
        rows.add(row("risk.clock_prob", dec(t, "ClockProb", 3), "", segment ? f("risk.clock_prob.formula",
                dec(t, "ClockDays", 0)) : f("risk.clock.none")));
        rows.add(row("risk.stress", dec(t, "Stress", 1), "days", segment ? f("risk.stress.formula",
                PanelFormat.fixed(100.0 * t.getDouble("StressShare"), 1)) : f("risk.clock.none")));
        if (t.contains("Dyn")) {
            rows.add(row("risk.dynamic", dec(t, "Dyn", 2), "score", f("risk.dynamic.formula", dec(t, "WA", 2),
                    dec(t, "WK", 2))));
        }
    }

    /**
     * The volcano tab: the nearest volcano, its phase and clock where its core is loaded, the reach of its largest
     * eruption part by part, and what it gives the risk score where the player stands (the server's
     * {@code NaturePanel}).
     */
    private static void volcanoRows(CompoundTag t, List<Row> rows, List<Component> notes) {
        if (t.getBoolean("None")) {
            notes.add(f("volcano.none"));
            return;
        }
        String kind = t.getString("Kind");
        Component name = kind.isEmpty() ? f("risk.d_volcano.some") : Component.translatable("volcano.fts_geology.kind." + kind);
        notes.add(f("volcano.which", name, t.getInt("VX"), t.getInt("VZ")));
        String phase = t.getString("Phase");
        if ("UNLOADED".equals(phase)) notes.add(f("volcano.unloaded"));
        if (t.getBoolean("Plinian")) notes.add(f("volcano.plinian"));
        rows.add(row("volcano.magnitude", String.valueOf(t.getInt("M")), "", f("volcano.magnitude.formula")));
        rows.add(row("volcano.distance", dec(t, "Dist", 0), "blocks", f("volcano.distance.formula",
                PanelFormat.fixed(t.getDouble("Dist") * t.getDouble("Mpb") / 1000.0, 2))));
        rows.add(new Row(Component.translatable(K + "volcano.phase"), Component.translatable(K + "volcano.phase."
                + phase.toLowerCase(java.util.Locale.ROOT)).getString(), unit(""), f("volcano.phase.formula")));
        if (t.contains("NextS")) rows.add(row("volcano.next", dec(t, "NextS", 0), "s", f("volcano.next.formula")));
        else if (!t.contains("LeftS")) rows.add(row("volcano.next", "-", "", f("volcano.next.unknown")));
        if (t.contains("LeftS")) rows.add(row("volcano.left", dec(t, "LeftS", 0), "s", f("volcano.left.formula")));
        rows.add(row("volcano.bombs", dec(t, "Bombs", 0), "blocks", f("volcano.bombs.formula", t.getInt("Crater"),
                t.getInt("M"))));
        rows.add(row("volcano.flows", dec(t, "FlowRun", 0), "blocks", t.getBoolean("Flows")
                ? f("volcano.flows.formula", t.getInt("Summit"), t.getInt("M"), t.getInt("Ground")) : f("volcano.flows.none")));
        rows.add(row("volcano.lava", dec(t, "Lava", 0), "blocks", f("volcano.lava.formula", t.getInt("M"))));
        rows.add(row("volcano.reach", dec(t, "Reach", 0), "blocks", f("volcano.reach.formula")));
        rows.add(new Row(Component.translatable(K + "volcano.inside"), Component.translatable(K + (t.getBoolean("Inside")
                ? "volcano.inside.yes" : "volcano.inside.no")).getString(), unit(""), f("volcano.inside.formula")));
        rows.add(row("volcano.power", dec(t, "Power", 2), "", f("volcano.power.formula", dec(t, "PowerReach", 0))));
        rows.add(row("volcano.share", dec(t, "Share", 4), "", t.getBoolean("Inside")
                ? f("volcano.share.formula", dec(t, "VolcanoTop", 0), dec(t, "VolcanoOffset", 0))
                : f("volcano.share.out", dec(t, "AshFloor", 2))));
    }

    /** The weather tab: what the mod's own instruments read where the player stands (the server's {@code NaturePanel}). */
    private static void weatherRows(CompoundTag t, List<Row> rows, List<Component> notes) {
        if (t.getBoolean("Pmw")) notes.add(f("weather.pmweather"));
        rows.add(row("weather.sea", dec(t, "Sea", 1), "hpa", f("weather.sea.formula")));
        rows.add(row("weather.station", dec(t, "Station", 1), "hpa", f("weather.station.formula", dec(t, "Alt", 0))));
        rows.add(row("weather.altitude", dec(t, "Alt", 0), "m", f("weather.altitude.formula")));
        rows.add(row("weather.tendency", PanelFormat.signed(t.getDouble("Tendency"), 1), "hpa", f("weather.tendency.formula")));
        rows.add(row("weather.temp", dec(t, "Temp", 1), "celsius", f("weather.temp.formula")));
        rows.add(row("weather.rh", PanelFormat.fixed(100.0 * t.getDouble("Rh"), 0), "percent", f("weather.rh.formula")));
        rows.add(row("weather.q", dec(t, "Q", 2), "gkg", f("weather.q.formula")));
        rows.add(row("weather.dew", dec(t, "Dew", 1), "celsius", f("weather.dew.formula")));
        rows.add(row("weather.wind", dec(t, "Wind", 1), "ms", f("weather.wind.formula", dec(t, "Knots", 0),
                dec(t, "From", 0), t.getString("Compass"))));
        rows.add(row("weather.rain", dec(t, "Rain", t.getDouble("Rain") > 0 && t.getDouble("Rain") < 1 ? 2 : 1), "mmh", f("weather.rain.formula")));
    }

    /** Yes or no, in the player's language. */
    private static String yes(boolean b) {
        return Component.translatable(K + (b ? "yes" : "no")).getString();
    }

    private static Row textRow(String name, String value, Component formula) {
        return new Row(Component.translatable(K + name), value, unit(""), formula);
    }

    /**
     * The geyser tab: the nearest cored geyser's pressure model, or the nearest hot spring's depth and heat (the server's
     * {@code GeoPanel}); or, where a small block geyser is nearer than either, that one's clock, which this client keeps
     * itself and the server knows nothing of.
     */
    private static void geyserRows(CompoundTag t, List<Row> rows, List<Component> notes) {
        Minecraft mc = Minecraft.getInstance();
        String kind = t.getString("Kind");
        double serverDist = "NONE".equals(kind) ? Double.MAX_VALUE : t.getDouble("Dist");
        long[] lip = mc.player == null ? null : ClientGeysers.nearestLip(mc.player.getX(), mc.player.getZ(), t.getInt("Search"));
        if (lip != null && mc.level != null) {
            net.minecraft.core.BlockPos p = net.minecraft.core.BlockPos.of(lip[0]);
            double d = Math.hypot(p.getX() + 0.5 - mc.player.getX(), p.getZ() + 0.5 - mc.player.getZ());
            if (d < serverDist) {
                lipRows(lip[0], (int) lip[1], p, d, mc.level.getGameTime(), rows, notes);
                return;
            }
        }
        if ("CORE".equals(kind)) coreRows(t, rows, notes);
        else if ("SPRING".equals(kind)) springRows(t, rows, notes);
        else notes.add(f("geyser.none", t.getInt("Search")));
    }

    private static void coreRows(CompoundTag t, List<Row> rows, List<Component> notes) {
        int cls = t.getInt("Cls");
        notes.add(f("geyser.which", t.getInt("X"), t.getInt("Y"), t.getInt("Z"), t.getInt("M"),
                Component.translatable(K + "geyser.class." + cls)));
        if (t.getBoolean("Dead")) notes.add(f("geyser.dead"));
        if (t.getBoolean("Silent")) notes.add(f("geyser.silent"));
        if (!t.getBoolean("Natural")) notes.add(f("geyser.built"));
        String phase = t.getString("Phase");
        rows.add(row("geyser.distance", dec(t, "Dist", 0), "blocks", f("geyser.distance.formula")));
        rows.add(textRow("geyser.phase", Component.translatable(K + "geyser.phase." + phase.toLowerCase(java.util.Locale.ROOT))
                .getString(), f("geyser.phase.formula")));
        rows.add(row("geyser.temp", dec(t, "T", 1), "celsius", f("geyser.temp.formula", dec(t, "MaxT", 0))));
        rows.add(row("geyser.water", dec(t, "Vw", 1), "blocks", f("geyser.water.formula")));
        rows.add(row("geyser.steam", dec(t, "S", 0), "model", f("geyser.steam.formula", dec(t, "Boil", 0), t.getInt("Ratio"))));
        rows.add(row("geyser.pressure", dec(t, "P", 0), "model", f("geyser.pressure.formula", t.getInt("Ratio"), dec(t, "T", 1),
                dec(t, "Vw", 1), dec(t, "S", 0), t.getInt("Ratio"), dec(t, "Room", 0))));
        rows.add(row("geyser.threshold", dec(t, "Erupt", 0), "model", f("geyser.threshold.formula", dec(t, "Safe", 0))));
        rows.add(row("geyser.boil", dec(t, "Boil", 1), "celsius", f("geyser.boil.formula")));
        if (t.contains("DepthB")) {
            rows.add(row("geyser.depth", dec(t, "DepthM", 0), "m", f("geyser.depth.formula", t.getInt("Mouth"), t.getInt("Y"),
                    t.getInt("DepthB"), dec(t, "Mpb", 1))));
            rows.add(row("geyser.pressure_depth", dec(t, "Kpa", 0), "kpa", f("geyser.pressure_depth.formula", dec(t, "DepthM", 0))));
            rows.add(boilDepthRow(t));
        }
        double next = t.getDouble("Next");
        Component nf = switch (phase) {
            case "COOLING" -> f("geyser.next.cooling", t.getInt("Cooldown"), t.getInt("Preplay"));
            case "PRESSURIZING" -> Double.isNaN(next) ? f("geyser.next.short", dec(t, "P", 0), dec(t, "Erupt", 0))
                    : f("geyser.next.preplay", t.getInt("Preplay"), t.getInt("Warned"));
            case "ERUPTING" -> f("geyser.next.erupting", dec(t, "WaterLeft", 0));
            case "RECHARGING" -> f("geyser.next.recharging");
            default -> f("geyser.next.heating", dec(t, "Boil", 0));
        };
        rows.add(row("geyser.next", PanelFormat.fixed(next, 0), Double.isNaN(next) ? "" : "s", nf));
        rows.add(row("geyser.last_interval", PanelFormat.fixed(t.getDouble("LastInt") / 60.0, 1), "min",
                f("geyser.last_interval.formula", PanelFormat.fixed(t.getDouble("LastInt"), 0))));
        rows.add(row("geyser.since", PanelFormat.fixed(t.getDouble("Since") / 60.0, 1), "min", f("geyser.since.formula")));
        rows.add(row("geyser.count", String.valueOf(t.getInt("Count")), "", f("geyser.count.formula")));
        rows.add(row("geyser.factor", dec(t, "Factor", 2), "", f("geyser.factor.formula")));
    }

    /** The boiling point at a depth, or past the critical pressure none: the water there is supercritical. */
    private static Row boilDepthRow(CompoundTag t) {
        if (t.getBoolean("Super")) {
            return row("geyser.boil_depth", "-", "", f("geyser.boil_depth.super", dec(t, "Kpa", 0),
                    PanelFormat.fixed(GeoMath.CRITICAL_KPA, 0), PanelFormat.fixed(GeoMath.CRITICAL_C, 0)));
        }
        return row("geyser.boil_depth", dec(t, "BoilDepth", 1), "celsius", f("geyser.boil_depth.formula", dec(t, "Kpa", 0)));
    }

    private static void springRows(CompoundTag t, List<Row> rows, List<Component> notes) {
        notes.add(f("spring.which", t.getInt("X"), t.getInt("Z"), t.getInt("WaterY")));
        notes.add(f("spring.no_model"));
        rows.add(row("geyser.distance", dec(t, "Dist", 0), "blocks", f("geyser.distance.formula")));
        rows.add(textRow("spring.stage", t.getInt("Stage") + " / " + t.getInt("MaxStage"), f("spring.stage.formula")));
        rows.add(row("spring.radius", String.valueOf(t.getInt("Radius")), "blocks", f("spring.radius.formula")));
        rows.add(row("spring.depth", dec(t, "DepthM", 0), "m", f("spring.depth.formula", t.getInt("DepthB"), dec(t, "Mpb", 1))));
        rows.add(row("spring.gradient", String.valueOf(t.getInt("Gradient")), "ckm", f("spring.gradient.formula",
                dec(t, "Felt", 2), dec(t, "Hot", 2), dec(t, "Unrest", 2))));
        rows.add(row("spring.rock_t", dec(t, "RockT", 1), "celsius", f("spring.rock_t.formula", t.getInt("Gradient"),
                PanelFormat.fixed(t.getDouble("DepthM") / 1000.0, 3))));
        rows.add(row("geyser.pressure_depth", dec(t, "Kpa", 0), "kpa", f("geyser.pressure_depth.formula", dec(t, "DepthM", 0))));
        rows.add(boilDepthRow(t));
        rows.add(textRow("spring.boils", yes(t.getBoolean("Boils")), f("spring.boils.formula", dec(t, "RockT", 1),
                dec(t, "BoilDepth", 1))));
        rows.add(row("spring.flow", dec(t, "Flow", 2), "", f("spring.flow.formula")));
        if (t.contains("Travertine")) {
            rows.add(textRow("spring.deposit", Component.translatable(K + (t.getBoolean("Travertine") ? "spring.deposit.travertine"
                    : "spring.deposit.sinter")).getString(), f("spring.deposit.formula", t.getInt("Carb"), t.getInt("Volc"))));
        }
    }

    /** A small block geyser's clock, as this client plays it ({@code GeyserClock}). */
    private static void lipRows(long key, int cls, net.minecraft.core.BlockPos p, double d, long now, List<Row> rows,
                                List<Component> notes) {
        notes.add(f("lip.which", p.getX(), p.getY(), p.getZ(), Component.translatable(K + "geyser.class." + cls)));
        notes.add(f("lip.client"));
        int[] at = com.jeladastudios.ftsgeology.eruption.GeyserClock.at(key, cls, now);
        int period = com.jeladastudios.ftsgeology.eruption.GeyserClock.period(key, cls);
        int preplay = com.jeladastudios.ftsgeology.eruption.GeyserClock.preplayTicks(key);
        int water = com.jeladastudios.ftsgeology.eruption.GeyserClock.waterTicks(key, cls);
        int steam = com.jeladastudios.ftsgeology.eruption.GeyserClass.steamTicks(water);
        int quiet = period - preplay - water - steam;
        rows.add(row("geyser.distance", PanelFormat.fixed(d, 0), "blocks", f("geyser.distance.formula")));
        rows.add(textRow("lip.stage", Component.translatable(K + "lip.stage." + at[0]).getString(), f("lip.stage.formula",
                PanelFormat.fixed(at[1] / 20.0, 0), PanelFormat.fixed(at[2] / 20.0, 0))));
        int next = GeoMath.lipNextWater(at[0], at[1], at[2], quiet, preplay);
        rows.add(row("geyser.next", PanelFormat.fixed(next / 20.0, 0), "s", at[0] == GeoMath.LIP_WATER
                ? f("lip.next.playing", PanelFormat.fixed(Math.max(0, at[2] - at[1]) / 20.0, 0)) : f("lip.next.formula")));
        rows.add(row("lip.period", PanelFormat.fixed(period / 1200.0, 1), "min", f("lip.period.formula",
                PanelFormat.fixed(quiet / 20.0, 0), PanelFormat.fixed(preplay / 20.0, 0), PanelFormat.fixed(water / 20.0, 0),
                PanelFormat.fixed(steam / 20.0, 0))));
        rows.add(row("lip.water", PanelFormat.fixed(water / 20.0, 0), "s", f("lip.water.formula")));
        rows.add(row("lip.height", String.valueOf(com.jeladastudios.ftsgeology.eruption.GeyserClock.columnHeight(key, cls)),
                "blocks", f("lip.height.formula")));
    }

    /**
     * The ground tab: the rock column under the player, the risk formula's ground and s, the water table, liquefaction's
     * inputs, the generator's climate and the plate (the server's {@code GeoPanel}).
     */
    private static void groundRows(CompoundTag t, List<Row> rows, List<Component> notes) {
        if (t.getBoolean("Unloaded")) {
            notes.add(f("ground.unloaded"));
            return;
        }
        int top = t.getInt("Top");
        double mpb = t.getDouble("Mpb");
        notes.add(f("ground.which", t.getInt("X"), t.getInt("Z"), top));
        if (t.getBoolean("SpringLine")) notes.add(f("ground.spring_line"));
        net.minecraft.nbt.ListTag layers = t.getList("Layers", net.minecraft.nbt.Tag.TAG_COMPOUND);
        for (int i = 0; i < layers.size(); i++) {
            CompoundTag l = layers.getCompound(i);
            net.minecraft.resources.ResourceLocation id = net.minecraft.resources.ResourceLocation.tryParse(l.getString("Id"));
            Component name = id == null ? Component.literal(l.getString("Id"))
                    : net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(id).getName();
            int from = top - l.getInt("Top"), to = top - l.getInt("Bot") + 1;
            rows.add(new Row(f("ground.layer", i + 1, name), from + ".." + to, unit("blocks"), f("ground.layer.formula",
                    l.getInt("Bot"), l.getInt("Top"), PanelFormat.fixed(from * mpb, 0), PanelFormat.fixed(to * mpb, 0),
                    Component.translatable(l.getString("Cls")))));
        }
        String ground = t.getString("Ground");
        rows.add(textRow("ground.kind", ground.isEmpty() ? "-"
                : Component.translatable("command.fts_geology.built.risk_ground." + ground).getString(), f("ground.kind.formula")));
        rows.add(row("risk.s", dec(t, "Soil", 2), "", f("ground.s.formula", dec(t, "SRock", 2), dec(t, "SSoil", 2),
                dec(t, "SWet", 2), dec(t, "SSand", 2), dec(t, "SSat", 2))));
        rows.add(row("ground.table", String.valueOf(t.getInt("TableDepth")), "blocks", f("ground.table.formula",
                t.getInt("TableY"), t.getInt("Base"), t.getInt("Regional"), dec(t, "Subdual", 2), t.getInt("Unsat"))));
        if (t.contains("Liquefies")) {
            rows.add(textRow("ground.liquefies", yes(t.getBoolean("Liquefies")), f("ground.liquefies.formula")));
            rows.add(row("ground.loose", t.getInt("Loose") + " / 6", "", f("ground.loose.formula", yes(t.getBoolean("RockTop")))));
            rows.add(textRow("ground.wet", yes(t.getBoolean("Beside")) + " / " + yes(t.getBoolean("Wetland")), f("ground.wet.formula",
                    yes(t.getBoolean("Sandy")), t.contains("LiqTable") ? String.valueOf(t.getInt("LiqTable")) : "-")));
        }
        rows.add(row("ground.t_param", dec(t, "TParam", 2), "", f("ground.t_param.formula")));
        rows.add(row("ground.h_param", dec(t, "HParam", 2), "", f("ground.h_param.formula")));
        rows.add(row("ground.t_sea", dec(t, "TSea", 1), "celsius", f("ground.t_sea.formula", dec(t, "TParam", 2))));
        rows.add(row("ground.t_here", dec(t, "TYear", 1), "celsius", f("ground.t_here.formula", dec(t, "TSea", 1),
                dec(t, "Height", 0))));
        String regime = t.getString("Regime").toLowerCase(java.util.Locale.ROOT);
        rows.add(row("ground.rain", dec(t, "Rain", 0), "mmyr", f("ground.rain.formula",
                Component.translatable(K + "regime." + regime), dec(t, "Coast", 2), dec(t, "Lift", 2), dec(t, "Shadow", 2))));
        String plate = t.getString("Plate").toLowerCase(java.util.Locale.ROOT);
        rows.add(textRow("ground.plate", Component.translatable("plate.fts_geology." + plate).getString(),
                f("ground.plate.formula", Component.translatable("plate.fts_geology."
                        + t.getString("Neighbour").toLowerCase(java.util.Locale.ROOT)))));
        // The boundaries by their short names: the long ones, with what the plates do, would stretch the value column
        // across the screen.
        rows.add(textRow("ground.boundary", Component.translatable(K + "boundary."
                + t.getString("Boundary").toLowerCase(java.util.Locale.ROOT)).getString(),
                f("ground.boundary.formula", dec(t, "Conv", 2), dec(t, "Shear", 2))));
        rows.add(row("ground.fault_distance", dec(t, "FaultDist", 0), "blocks", f("ground.fault_distance.formula",
                Component.translatable(K + "boundary." + t.getString("Fault").toLowerCase(java.util.Locale.ROOT)))));
        rows.add(row("ground.stress", dec(t, "Stress", 2), "", f("ground.stress.formula")));
        rows.add(row("ground.speed", dec(t, "Speed", 1), "cmyr", f("ground.speed.formula")));
    }

    private static void quakeRows(CompoundTag t, List<Row> rows, List<Component> notes) {
        if (t.getBoolean("None")) {
            notes.add(f("quake.none"));
            return;
        }
        if (!t.getBoolean("Felt")) notes.add(f("quake.not_felt", dec(t, "Range", 0)));
        double pace = t.getDouble("Pace");
        if (pace > 1.0) notes.add(f("quake.pace", dec(t, "Pace", 1)));
        rows.add(row("quake.mw", dec(t, "Mw", 1), "", f("quake.mw.formula")));
        rows.add(row("quake.m0", PanelFormat.scientific(t.getDouble("M0"), 1), "nm", f("quake.m0.formula")));
        rows.add(row("quake.depth", dec(t, "DepthKm", 1), "km", f("quake.depth.formula")));
        rows.add(row("quake.epi", dec(t, "EpiKm", 2), "km", f("quake.epi.formula", dec(t, "EpiBlocks", 0), dec(t, "Mpb", 0))));
        rows.add(row("quake.rup", dec(t, "RupKm", 2), "km", f("quake.rup.formula", dec(t, "RupBlocks", 0))));
        rows.add(row("quake.hypo", dec(t, "HypoKm", 2), "km", f("quake.hypo.formula")));
        rows.add(row("quake.vp", dec(t, "Vp", 1), "kms", f("quake.vp.formula")));
        rows.add(row("quake.vs", dec(t, "Vs", 1), "kms", f("quake.vs.formula")));
        rows.add(row("quake.tp", dec(t, "Tp", 2), "s", f("quake.tp.formula")));
        rows.add(row("quake.ts", dec(t, "Ts", 2), "s", f("quake.ts.formula")));
        rows.add(row("quake.gap", dec(t, "Gap", 2), "s", f("quake.gap.formula")));
        rows.add(row("quake.run", dec(t, "RunS", 1), "s", f("quake.run.formula")));
        PanelMath.Status status;
        try {
            status = PanelMath.Status.valueOf(t.getString("Status"));
        } catch (IllegalArgumentException unknown) {
            status = PanelMath.Status.OVER;
        }
        String now = switch (status) {
            case WAITING -> Component.translatable(K + "status.waiting", dec(t, "PIn", 1)).getString();
            case P_WAVE -> Component.translatable(K + "status.p_wave", dec(t, "SIn", 1)).getString();
            case SHAKING -> Component.translatable(K + "status.shaking").getString();
            case OVER -> Component.translatable(K + "status.over").getString();
        };
        rows.add(row("quake.now", now, "", f("quake.now.formula")));
        rows.add(row("quake.shaken", dec(t, "Shaken", 1), "s", f("quake.shaken.formula")));
        rows.add(row("quake.lasts", dec(t, "Lasts", 1), "s", f("quake.lasts.formula")));
        rows.add(row("quake.law", dec(t, "LawMmi", 2), "mmi", f("quake.law.formula")));
        rows.add(row("quake.site", PanelFormat.signed(t.getDouble("SiteMmi"), 2), "mmi", f("quake.site.formula")));
        if (t.contains("TopoMmi")) {
            double relief = t.getDouble("Relief");
            rows.add(row("quake.topo", PanelFormat.signed(t.getDouble("TopoMmi"), 2), "mmi", !t.getBoolean("TopoOn")
                    ? f("quake.topo.off") : Double.isNaN(relief) ? f("quake.topo.unknown") : f("quake.topo.formula", dec(t, "Relief", 1))));
        }
        double mmi = t.getDouble("Mmi");
        rows.add(row("quake.mmi", PanelFormat.fixed(mmi, 2) + " (" + PanelMath.roman((int) Math.round(mmi)) + ")", "mmi",
                f("quake.mmi.formula")));
        rows.add(row("quake.pga", dec(t, "Pga", 3), "g", f("quake.pga.formula")));
    }
}
