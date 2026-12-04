package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.block.WeatherInstrumentBlock;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.network.TerminalPacket;
import com.jeladastudios.ftsgeology.network.TerminalRequestPacket;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

import java.util.List;
import java.util.Locale;

/**
 * A weather station terminal's screen, drawn in code: the readings now, the day's record in charts, the forecast for
 * the days ahead, the advice for the fields, the network's stations, and the volcano observatory's instruments within
 * reach with their day's record and the alert. It asks the server for the station's latest every two seconds while it
 * is open (see {@link TerminalRequestPacket}); a station opened from afar shows the same pages, live or as it last read.
 */
public class WeatherTerminalScreen extends Screen {

    private static final int W = 320, H = 214;
    private static final int BG = 0xF0141D23, PANEL = 0xFF1C2A33, HEADER = 0xFF223A46, BORDER = 0xFF3A6070, TEXT = 0xFFE6F1F5,
            DIM = 0xFF87A2AE, FAINT = 0xFF4A5F69, PRESSURE = 0xFF8ECAE6, TEMP = 0xFFF4A261, HUMID = 0xFF90BE6D, WIND = 0xFFBDB2FF,
            RAIN = 0xFF4EA8DE, WARN = 0xFFE76F51, GOOD = 0xFF2A9D8F, SUN = 0xFFFFD166, CLOUD = 0xFFC9D6DC, DARK_CLOUD = 0xFF6C7A82;
    /** The degree sign and the long dash, from their code points: the sources are compiled as ASCII. */
    private static final String DEG = String.valueOf((char) 0xB0), DASH = "-",
            MICRO = String.valueOf((char) 0xB5);
    /** The observatory's colours: the tiltmeter's, the GPS station's and the gas meter's. */
    private static final int TILT_INK = 0xFFE9C46A, GPS_INK = 0xFF9AD1D4, GAS_INK = 0xFFD4E157;
    /**
     * The pages, in the order of their tabs. The volcano page comes last so that the numbers a command opens a page by
     * (0 to 4) stay what they were; it is always there, and says what to set up where nothing is.
     */
    private static final String[] TABS = {"now", "charts", "forecast", "fields", "stations", "volcano"};
    /** The page the network's stations are on, the volcano page, and the height of a row of the stations' list. */
    private static final int STATIONS = 4, VOLCANO = 5, ROW = 11;
    /** Where each tab starts and how wide it is: each as wide as its label and an even share of the room left. */
    private final int[] tabX = new int[TABS.length], tabW = new int[TABS.length];

    private final BlockPos pos;
    private CompoundTag data;
    private int tab, left, top, ticks, scroll;
    private net.minecraft.client.gui.components.EditBox nameBox;
    private net.minecraft.client.gui.components.Button back;
    /**
     * Whether the page of stations lists the seismographs in the order they picked up the newest earthquake (the first
     * first) rather than the nearest first. Kept while the game runs: moving between stations opens a new screen.
     */
    private static boolean byArrival;

    private WeatherTerminalScreen(BlockPos pos, CompoundTag data, int tab) {
        super(Component.translatable("gui.fts_geology.terminal.title"));
        this.pos = pos;
        this.data = data;
        this.tab = tab;
    }

    /** A terminal's data from the server: a new screen, or the open one brought up to date. */
    public static void receive(TerminalPacket p) {
        Minecraft mc = Minecraft.getInstance();
        if (p.open()) {
            // Moving between the stations of the network keeps the page that lists them open.
            int tab = p.data().contains("Tab") ? p.data().getInt("Tab")
                    : mc.screen instanceof WeatherTerminalScreen s && s.tab == STATIONS || mc.screen instanceof SeismographScreen ? STATIONS : 0;
            mc.setScreen(new WeatherTerminalScreen(p.pos(), p.data(), tab));
        } else if (mc.screen instanceof WeatherTerminalScreen s && s.pos.equals(p.pos())) {
            s.data = p.data();
        }
    }

    @Override
    protected void init() {
        left = (width - W) / 2;
        top = (height - H) / 2;
        layTabs();
        // On the page of stations: the box to rename this one at the station itself, or the way back from afar.
        String typed = nameBox != null ? nameBox.getValue() : null;
        int by = top + H - 22;
        nameBox = StationUi.nameBox(font, left + 14 + font.width(Component.translatable("gui.fts_geology.station.name")), by, 120,
                pos, data, this::addRenderableWidget);
        if (nameBox != null && typed != null) nameBox.setValue(typed);
        BlockPos via = StationUi.via(pos, data);
        back = via == null ? null : addRenderableWidget(net.minecraft.client.gui.components.Button.builder(
                Component.translatable("gui.fts_geology.station.back"), b -> StationUi.open(via, via))
                .bounds(left + 12, by - 1, font.width(Component.translatable("gui.fts_geology.station.back")) + 12, 14).build());
        // The order of the list: the nearest first, or the newest quake's first arrival first.
        int ow = Math.max(font.width(Component.translatable("gui.fts_geology.station.order.arrival")),
                font.width(Component.translatable("gui.fts_geology.station.order.distance"))) + 12;
        addRenderableWidget(net.minecraft.client.gui.components.Button.builder(orderLabel(), b -> {
            byArrival = !byArrival;
            scroll = 0;
            b.setMessage(orderLabel());
        }).bounds(orderX(ow), by - 1, ow, 14).build());
        showWidgets();
    }

    /**
     * The tabs along the top: each label's own width and an even share of what is left of the row, so that a long
     * label (the stations', in Turkish) fits beside short ones. Should the labels ever not fit at all, the tabs are of
     * one width and the labels cut short.
     */
    private void layTabs() {
        int gap = 3, row = W - 16, n = TABS.length, labels = 0;
        int[] lw = new int[n];
        for (int i = 0; i < n; i++) {
            lw[i] = font.width(Component.translatable("gui.fts_geology.terminal.tab." + TABS[i]));
            labels += lw[i];
        }
        int spare = row - gap * (n - 1) - labels, x = left + 8;
        for (int i = 0; i < n; i++) {
            tabW[i] = spare >= 0 ? lw[i] + spare / n + (i < spare % n ? 1 : 0) : (row - gap * (n - 1)) / n;
            tabX[i] = x;
            x += tabW[i] + gap;
        }
    }

    /** Where the order button goes: at the right, clear of the name box's Save button where there is one. */
    private int orderX(int ow) {
        int x = left + W - 12 - ow;
        if (nameBox != null) {
            int saveEnd = nameBox.getX() + nameBox.getWidth() + 4
                    + font.width(Component.translatable("gui.fts_geology.station.save")) + 12;
            x = Math.max(x, saveEnd + 4);
        }
        return x;
    }

    private static Component orderLabel() {
        return Component.translatable(byArrival ? "gui.fts_geology.station.order.arrival" : "gui.fts_geology.station.order.distance");
    }

    /**
     * The stations as the list shows them: as the server sent them, the nearest first; or, ordered by arrival, the
     * seismographs that picked up the newest quake first, in the order its P wave reached them, then the rest.
     */
    private java.util.List<CompoundTag> rowsInOrder() {
        ListTag list = data.getList("Stations", Tag.TAG_COMPOUND);
        java.util.List<CompoundTag> out = new java.util.ArrayList<>(list.size());
        for (int i = 0; i < list.size(); i++) out.add(list.getCompound(i));
        if (byArrival) {
            // A stable sort: the unranked keep their nearest-first order after the ranked.
            out.sort(java.util.Comparator.comparingInt(c -> c.contains("Rank") ? c.getInt("Rank") : Integer.MAX_VALUE));
        }
        return out;
    }

    /** The name box and the way back are on the page of stations only. */
    private void showWidgets() {
        if (nameBox != null) nameBox.visible = tab == STATIONS;
        for (var w : children()) {
            if (w instanceof net.minecraft.client.gui.components.Button b) b.visible = tab == STATIONS;
        }
    }

    @Override
    public void tick() {
        if (++ticks % 40 == 0) StationUi.request(pos, data);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** The pages from the keyboard too: 1 to 6, or the arrow keys; Enter in the name box renames the station. */
    @Override
    public boolean keyPressed(int key, int scan, int modifiers) {
        if (nameBox != null && nameBox.isFocused() && tab == STATIONS) {
            if (key == 257 || key == 335) {
                StationUi.rename(pos, nameBox);
                return true;
            }
            if (key != 256) return nameBox.keyPressed(key, scan, modifiers);
        }
        if (key >= 49 && key < 49 + TABS.length) {
            tab = key - 49;
            showWidgets();
            return true;
        }
        if (key == 262 || key == 258) {
            tab = (tab + 1) % TABS.length;
            showWidgets();
            return true;
        }
        if (key == 263) {
            tab = (tab + TABS.length - 1) % TABS.length;
            showWidgets();
            return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        for (int i = 0; i < TABS.length; i++) {
            int x = tabX[i];
            if (mx >= x && mx < x + tabW[i] && my >= top + 20 && my < top + 34) {
                tab = i;
                showWidgets();
                click();
                return true;
            }
        }
        if (tab == STATIONS) {
            BlockPos station = stationAt(mx, my);
            if (station != null) {
                click();
                StationUi.open(StationUi.terminal(pos, data), station);
                return true;
            }
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double delta) {
        if (tab == STATIONS) {
            int rows = data.getList("Stations", Tag.TAG_COMPOUND).size();
            scroll = Mth.clamp(scroll - (int) Math.signum(delta), 0, Math.max(0, rows - listRows()));
            return true;
        }
        return super.mouseScrolled(mx, my, scrollX, delta);
    }

    private static void click() {
        Minecraft.getInstance().getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance
                .forUI(net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
    }

    /** The name of the station under the pointer on the map, drawn over everything once the widgets are. */
    private Component mapTip;

    @Override
    public void render(GuiGraphics g, int mx, int my, float partial) {
        mapTip = null;
        super.render(g, mx, my, partial);
        if (mapTip != null) g.renderTooltip(font, mapTip, mx, my);
    }

    /**
     * The panel is drawn with the background. In 1.21 {@link #render} draws the background, blurred, itself: a panel
     * drawn before it was blurred along with the world, and only the name box and the buttons stood out sharp.
     */
    @Override
    public void renderBackground(GuiGraphics g, int mx, int my, float partial) {
        super.renderBackground(g, mx, my, partial);
        g.fill(left, top, left + W, top + H, BG);
        frame(g, left, top, W, H, BORDER);
        g.fill(left + 1, top + 1, left + W - 1, top + 17, HEADER);
        String clock = clock(data.getLong("DayTime"));
        Component heading = data.getString("Name").isEmpty() && StationUi.via(pos, data) == null ? title
                : StationUi.title(data, "gui.fts_geology.station.terminal", pos);
        // Whose weather it reads, where it is PMWeather's: beside the clock, the heading cut short for it.
        String source = data.getBoolean("PmWeather") ? Component.translatable("gui.fts_geology.terminal.source.pmweather").getString() : "";
        int sourceW = source.isEmpty() ? 0 : font.width(source) + 8;
        g.drawString(font, font.plainSubstrByWidth(heading.getString(), W - 24 - font.width(clock) - sourceW), left + 8, top + 5, TEXT, false);
        g.drawString(font, clock, left + W - 8 - font.width(clock), top + 5, DIM, false);
        if (!source.isEmpty()) g.drawString(font, source, left + W - 8 - font.width(clock) - sourceW, top + 5, FAINT, false);
        for (int i = 0; i < TABS.length; i++) {
            int x = tabX[i], tw = tabW[i];
            boolean on = i == tab, hover = mx >= x && mx < x + tw && my >= top + 20 && my < top + 34;
            g.fill(x, top + 20, x + tw, top + 34, on ? BORDER : hover ? 0xFF2B4652 : PANEL);
            String label = font.plainSubstrByWidth(Component.translatable("gui.fts_geology.terminal.tab." + TABS[i]).getString(), tw - 2);
            g.drawString(font, label, x + (tw - font.width(label)) / 2, top + 23, on ? TEXT : DIM, false);
        }
        int cx = left + 8, cy = top + 40, cw = W - 16, ch = H - 48;
        g.fill(cx, cy, cx + cw, cy + ch, PANEL);
        if (data.getBoolean("Empty") && tab != STATIONS) {
            StationUi.centred(g, font, Component.translatable("gui.fts_geology.station.empty"), cx + cw / 2, cy + ch / 2, cw - 24, DIM);
        } else {
            switch (tab) {
                case 0 -> now(g, cx, cy, cw, ch);
                case 1 -> charts(g, cx, cy, cw, ch);
                case 2 -> forecast(g, cx, cy, cw, ch);
                case 3 -> fields(g, cx, cy, cw, ch);
                case VOLCANO -> volcano(g, cx, cy, cw, ch);
                default -> stations(g, cx, cy, cw, ch, mx, my);
            }
        }
    }

    // === The network's stations ===============================================

    /** Rows the list shows at once. */
    private int listRows() {
        return (H - 48 - 30) / ROW;
    }

    /**
     * The stations of the network round the terminal it is seen from, the nearest first: each its kind, its name, how far
     * and which way, and whether it is live or how long since it read; beside them, a little map with north up. A click
     * opens one. Under them, the box to rename this station, or the way back from afar.
     */
    private void stations(GuiGraphics g, int x, int y, int w, int h, int mx, int my) {
        java.util.List<CompoundTag> list = rowsInOrder();
        BlockPos from = StationUi.terminal(pos, data);
        int lw = w / 2 + 30, rows = listRows();
        if (list.isEmpty()) {
            g.drawString(font, Component.translatable("gui.fts_geology.station.none"), x + 6, y + 6, DIM, false);
        }
        for (int i = 0; i < rows && scroll + i < list.size(); i++) {
            CompoundTag c = list.get(scroll + i);
            BlockPos p = new BlockPos(c.getInt("X"), c.getInt("Y"), c.getInt("Z"));
            int ry = y + 4 + i * ROW;
            boolean here = p.equals(pos), hover = mx >= x + 2 && mx < x + lw && my >= ry - 1 && my < ry + ROW - 1;
            int rank = c.contains("Rank") ? c.getInt("Rank") : 0;
            // The first to pick up the newest quake: a gold band under its row.
            if (rank == 1) g.fill(x + 2, ry - 1, x + lw, ry + ROW - 1, 0xFF4A3F1E);
            if (here || hover) g.fill(x + 2, ry - 1, x + lw, ry + ROW - 1, here ? 0xFF2B4652 : 0xFF243844);
            boolean seismo = "SEISMOGRAPH".equals(c.getString("Kind"));
            g.drawString(font, seismo ? "S" : "M", x + 5, ry + 1, seismo ? WARN : PRESSURE, false);
            String kindKey = seismo ? "gui.fts_geology.station.seismograph" : "gui.fts_geology.station.terminal";
            String name = StationUi.name(c, kindKey, p).getString();
            // Its place in the order the newest quake came in: the first, or how long after it.
            if (rank > 0) name = rank + ". " + name;
            int dx = p.getX() - from.getX(), dz = p.getZ() - from.getZ();
            int far = (int) Math.round(Math.sqrt((double) dx * dx + (double) dz * dz));
            String where = p.equals(from) ? Component.translatable("gui.fts_geology.station.this").getString()
                    : far + " " + Component.translatable("prospect.fts_geology.dir."
                    + com.jeladastudios.ftsgeology.instrument.Prospecting.bearingOf(dx, dz)).getString();
            if (byArrival && rank > 0) {
                where = rank == 1 ? Component.translatable("gui.fts_geology.station.first").getString()
                        : Component.translatable("gui.fts_geology.station.lag", String.format(java.util.Locale.ROOT, "%.1f",
                        com.jeladastudios.ftsgeology.instrument.ArrivalOrder.lagSeconds(c.getLong("Lag"), 0))).getString();
            }
            long age = c.getLong("Age");
            boolean live = c.getBoolean("Live");
            int whereW = font.width(where);
            g.drawString(font, font.plainSubstrByWidth(name, lw - 30 - whereW), x + 14, ry + 1, rank == 1 ? SUN : TEXT, false);
            g.drawString(font, where, x + lw - 12 - whereW, ry + 1, rank == 1 ? SUN : DIM, false);
            g.fill(x + lw - 7, ry + 3, x + lw - 3, ry + 7, live ? GOOD : age < 0 ? FAINT : 0xFF8C7A3A);
        }
        if (list.size() > rows) {
            int track = rows * ROW, knob = Math.max(8, track * rows / list.size());
            int ky = y + 3 + (track - knob) * scroll / Math.max(1, list.size() - rows);
            g.fill(x + lw + 1, ky, x + lw + 3, ky + knob, FAINT);
        }
        // The map: the terminal in the middle, north up, the farthest listed at its edge.
        int mx0 = x + lw + 8, size = Math.min(w - lw - 12, h - 30), my0 = y + 4;
        g.fill(mx0, my0, mx0 + size, my0 + size, 0xFF16222A);
        frame(g, mx0, my0, size, size, FAINT);
        int half = size / 2;
        double reach = 64;
        for (CompoundTag c : list) {
            reach = Math.max(reach, Math.hypot(c.getInt("X") - from.getX(), c.getInt("Z") - from.getZ()) * 1.1);
        }
        g.fill(mx0 + half, my0 + 3, mx0 + half + 1, my0 + size - 3, 0xFF22333D);
        g.fill(mx0 + 3, my0 + half, mx0 + size - 3, my0 + half + 1, 0xFF22333D);
        g.drawString(font, "N", mx0 + half - 2, my0 + 2, FAINT, false);
        Component hoverName = null;
        for (CompoundTag c : list) {
            int px = mx0 + half + (int) Math.round((c.getInt("X") - from.getX()) / reach * (half - 4));
            int pz = my0 + half + (int) Math.round((c.getInt("Z") - from.getZ()) / reach * (half - 4));
            boolean seismo = "SEISMOGRAPH".equals(c.getString("Kind"));
            BlockPos p = new BlockPos(c.getInt("X"), c.getInt("Y"), c.getInt("Z"));
            int rank = c.contains("Rank") ? c.getInt("Rank") : 0;
            // The first to pick up the newest quake ringed in gold, the next few numbered.
            if (rank == 1) frame(g, px - 4, pz - 4, 9, 9, SUN);
            if (p.equals(pos)) g.fill(px - 3, pz - 3, px + 4, pz + 4, TEXT);
            g.fill(px - 2, pz - 2, px + 3, pz + 3, seismo ? WARN : PRESSURE);
            if (rank > 1 && rank <= 5) g.drawString(font, Integer.toString(rank), px + 4, pz - 3, SUN, false);
            if (Math.abs(mx - px) <= 3 && Math.abs(my - pz) <= 3) {
                hoverName = StationUi.name(c, seismo ? "gui.fts_geology.station.seismograph" : "gui.fts_geology.station.terminal", p);
            }
        }
        // Under the map: the newest quake the network picked up, and how many stations read it.
        if (data.contains("Quake")) {
            CompoundTag q = data.getCompound("Quake");
            int ty = my0 + size + 4;
            g.drawString(font, font.plainSubstrByWidth(Component.translatable("gui.fts_geology.station.quake",
                    String.format(java.util.Locale.ROOT, "%.1f", q.getFloat("M")), StationUi.ago(q.getLong("Ago"))).getString(),
                    size), mx0, ty, SUN, false);
            g.drawString(font, font.plainSubstrByWidth(Component.translatable("gui.fts_geology.station.read_by",
                    q.getInt("Count")).getString(), size), mx0, ty + 10, DIM, false);
        }
        mapTip = hoverName;
        if (nameBox != null) {
            g.drawString(font, Component.translatable("gui.fts_geology.station.name"), x + 4, top + H - 20, DIM, false);
        }
    }

    /** The station under the mouse in the list or on the map, or null. */
    private BlockPos stationAt(double mx, double my) {
        java.util.List<CompoundTag> rowsShown = rowsInOrder();
        ListTag list = data.getList("Stations", Tag.TAG_COMPOUND);
        int x = left + 8, y = top + 40, w = W - 16, h = H - 48;
        int lw = w / 2 + 30, rows = listRows();
        for (int i = 0; i < rows && scroll + i < rowsShown.size(); i++) {
            int ry = y + 4 + i * ROW;
            if (mx >= x + 2 && mx < x + lw && my >= ry - 1 && my < ry + ROW - 1) {
                CompoundTag c = rowsShown.get(scroll + i);
                return new BlockPos(c.getInt("X"), c.getInt("Y"), c.getInt("Z"));
            }
        }
        BlockPos from = StationUi.terminal(pos, data);
        int mx0 = x + lw + 8, size = Math.min(w - lw - 12, h - 30), my0 = y + 4, half = size / 2;
        double reach = 64;
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            reach = Math.max(reach, Math.hypot(c.getInt("X") - from.getX(), c.getInt("Z") - from.getZ()) * 1.1);
        }
        for (int i = 0; i < list.size(); i++) {
            CompoundTag c = list.getCompound(i);
            int px = mx0 + half + (int) Math.round((c.getInt("X") - from.getX()) / reach * (half - 4));
            int pz = my0 + half + (int) Math.round((c.getInt("Z") - from.getZ()) / reach * (half - 4));
            if (Math.abs(mx - px) <= 3 && Math.abs(my - pz) <= 3) return new BlockPos(c.getInt("X"), c.getInt("Y"), c.getInt("Z"));
        }
        return null;
    }

    // === The readings now =====================================================

    private void now(GuiGraphics g, int x, int y, int w, int h) {
        CompoundTag now = data.getCompound("Now");
        // A storm warning takes a line over the tiles.
        int warned = warning(g, x, y, w);
        y += warned;
        h -= warned;
        int tw = (w - 16) / 3, th = (h - 12) / 2;
        WeatherInstrumentBlock.Instrument[] order = {WeatherInstrumentBlock.Instrument.BAROMETER, WeatherInstrumentBlock.Instrument.THERMOMETER,
                WeatherInstrumentBlock.Instrument.HYGROMETER, WeatherInstrumentBlock.Instrument.ANEMOMETER,
                WeatherInstrumentBlock.Instrument.RAIN_GAUGE, WeatherInstrumentBlock.Instrument.SOIL_PROBE};
        for (int i = 0; i < 6; i++) {
            int tx = x + 4 + (i % 3) * (tw + 4), ty = y + 4 + (i / 3) * (th + 4);
            WeatherInstrumentBlock.Instrument in = order[i];
            boolean has = (data.getInt("Has") & (1 << in.ordinal())) != 0;
            g.fill(tx, ty, tx + tw, ty + th, 0xFF223440);
            frame(g, tx, ty, tw, th, has ? colorOf(in) & 0x80FFFFFF : FAINT);
            g.drawString(font, Component.translatable("block.fts_geology." + in.key()), tx + 5, ty + 4, has ? DIM : FAINT, false);
            if (!has) {
                g.drawString(font, Component.translatable("gui.fts_geology.terminal.missing"), tx + 5, ty + th - 13, FAINT, false);
                continue;
            }
            String big, unit;
            Component sub;
            switch (in) {
                case BAROMETER -> {
                    big = String.format(Locale.ROOT, "%.1f", now.getFloat("Pressure"));
                    unit = "hPa";
                    float t = now.getFloat("Tendency");
                    sub = Component.translatable("gui.fts_geology.terminal.tendency", String.format(Locale.ROOT, "%+.1f", t),
                            Component.translatable("message.fts_geology.trend." + trend(t)));
                }
                case THERMOMETER -> {
                    big = String.format(Locale.ROOT, "%.1f", now.getFloat("Temperature"));
                    unit = DEG + "C";
                    sub = Component.empty();
                }
                case HYGROMETER -> {
                    big = String.format(Locale.ROOT, "%.0f", now.getFloat("Humidity"));
                    unit = "%";
                    sub = now.contains("DewPoint")
                            ? Component.translatable("gui.fts_geology.terminal.dew", String.format(Locale.ROOT, "%.1f", now.getFloat("DewPoint")))
                            : Component.translatable("gui.fts_geology.terminal.relative");
                }
                case ANEMOMETER -> {
                    big = String.format(Locale.ROOT, "%.0f", now.getFloat("Wind"));
                    unit = "kn";
                    sub = Component.translatable("gui.fts_geology.terminal.from",
                            Component.translatable("message.fts_geology.compass." + WeatherInstrumentBlock.compass(now.getFloat("WindFrom"))),
                            String.format(Locale.ROOT, "%.0f", now.getFloat("WindFrom")));
                }
                case RAIN_GAUGE -> {
                    big = String.format(Locale.ROOT, "%.1f", now.getFloat("RainRate"));
                    unit = "mm/h";
                    sub = Component.translatable("gui.fts_geology.terminal.today", String.format(Locale.ROOT, "%.1f", now.getFloat("RainToday")));
                }
                default -> {
                    if (!now.contains("SoilWater")) {
                        big = DASH;
                        unit = "";
                        sub = Component.translatable("message.fts_geology.instrument.soil_probe.none");
                    } else {
                        big = String.format(Locale.ROOT, "%.0f", now.getFloat("SoilWater") * 100);
                        unit = "%";
                        sub = Component.translatable("message.fts_geology.soil." + now.getString("Soil"));
                    }
                }
            }
            g.pose().pushPose();
            g.pose().translate(tx + 5, ty + 17, 0);
            g.pose().scale(2f, 2f, 1f);
            g.drawString(font, big, 0, 0, colorOf(in), false);
            g.pose().popPose();
            g.drawString(font, unit, tx + 7 + font.width(big) * 2, ty + 24, DIM, false);
            text(g, sub, tx + 5, ty + th - 23, tw - 8, DIM);
        }
    }

    // === The day's record ====================================================

    private void charts(GuiGraphics g, int x, int y, int w, int h) {
        CompoundTag hist = data.getCompound("History");
        String[] series = {"PRESSURE", "TEMPERATURE", "HUMIDITY", "WIND", "RAIN"};
        int[] colors = {PRESSURE, TEMP, HUMID, WIND, RAIN};
        String[] units = {"hPa", DEG + "C", "%", "kn", "mm"};
        int rowH = (h - 8) / 5;
        for (int s = 0; s < 5; s++) {
            int ry = y + 4 + s * rowH;
            ListTag l = hist.getList(series[s], Tag.TAG_FLOAT);
            float[] v = new float[l.size()];
            float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE, last = Float.NaN;
            for (int i = 0; i < v.length; i++) {
                v[i] = l.getFloat(i);
                if (Float.isNaN(v[i])) continue;
                lo = Math.min(lo, v[i]);
                hi = Math.max(hi, v[i]);
                last = v[i];
            }
            g.drawString(font, Component.translatable("gui.fts_geology.terminal.series." + series[s].toLowerCase(Locale.ROOT)), x + 5, ry + 2, colors[s], false);
            String now = Float.isNaN(last) ? DASH : String.format(Locale.ROOT, s == 0 || s == 1 ? "%.1f %s" : "%.0f %s", last, units[s]);
            if (s == 4 && !Float.isNaN(last)) now = String.format(Locale.ROOT, "%.1f %s", last, units[s]);
            g.drawString(font, now, x + 5, ry + 12, TEXT, false);
            int px = x + 70, pw = w - 110, ph = rowH - 6;
            g.fill(px, ry + 2, px + pw, ry + 2 + ph, 0xFF18252D);
            if (lo > hi) {
                g.drawString(font, Component.translatable("gui.fts_geology.terminal.no_record"), px + 6, ry + ph / 2 - 2, FAINT, false);
                continue;
            }
            if (s == 4) {
                lo = 0;
                hi = Math.max(hi, 1f);
            } else if (hi - lo < (s == 0 ? 4 : 2)) {
                float mid = (hi + lo) / 2, span = s == 0 ? 2 : 1;
                lo = mid - span;
                hi = mid + span;
            }
            g.drawString(font, fmt(hi), px + pw + 4, ry + 2, DIM, false);
            g.drawString(font, fmt(lo), px + pw + 4, ry + ph - 6, DIM, false);
            float step = pw / (float) Math.max(1, v.length - 1);
            float prevX = Float.NaN, prevY = Float.NaN;
            for (int i = 0; i < v.length; i++) {
                if (Float.isNaN(v[i])) {
                    prevX = Float.NaN;
                    continue;
                }
                float vx = px + i * step, vy = ry + 2 + ph - 1 - (v[i] - lo) / (hi - lo) * (ph - 2);
                if (s == 4) {
                    g.fill((int) vx, (int) vy, (int) (vx + Math.max(1, step - 1)), ry + 2 + ph, colors[s]);
                } else if (!Float.isNaN(prevX)) {
                    line(g, prevX, prevY, vx, vy, colors[s]);
                }
                prevX = vx;
                prevY = vy;
            }
        }
        g.drawString(font, Component.translatable("gui.fts_geology.terminal.last_day"), x + 70, y + h - 11, FAINT, false);
    }

    // === The days ahead ======================================================

    private void forecast(GuiGraphics g, int x, int y, int w, int h) {
        if (!data.contains("Forecast")) {
            text(g, Component.translatable("gui.fts_geology.terminal.need_barometer"), x + 8, y + 10, w - 16, DIM);
            return;
        }
        ListTag fc = data.getList("Forecast", Tag.TAG_COMPOUND);
        boolean temps = data.getBoolean("Temps"), winds = data.getBoolean("Winds");
        int n = fc.size(), colW = (w - 8) / 12;
        long dayTime = data.getLong("DayTime");
        int hourNow = (int) ((dayTime / 1000 + 6) % 24);
        long dayNow = Math.floorDiv(dayTime + 6000, 24000);
        // A storm warning takes a line over the columns; the summary under them stays where it is.
        int rowTop = y + 6 + warning(g, x, y, w);
        for (int i = 0; i < n; i++) {
            CompoundTag p = fc.getCompound(i);
            int colX = x + 4 + i * colW;
            int from = p.getInt("From");
            int hour = (hourNow + from) % 24;
            long day = Math.floorDiv(dayTime + 6000 + from * 1000L, 24000) - dayNow;
            if (i == 0 || hour < 6) {
                Component d = Component.translatable("gui.fts_geology.terminal.day." + Math.min(day, 3));
                g.drawString(font, d, colX + 1, rowTop, TEXT, false);
            }
            if (i % 2 == 0) g.fill(colX, rowTop + 10, colX + colW, y + h - 34, 0x10FFFFFF);
            g.drawString(font, String.format(Locale.ROOT, "%02d", hour), colX + (colW - 10) / 2, rowTop + 12, DIM, false);
            float rain = p.getFloat("Rain"), heavy = p.getFloat("Heavy"), thunder = p.getFloat("Thunder");
            boolean night = hour >= 20 || hour < 5;
            icon(g, colX + (colW - 16) / 2, rowTop + 24, rain, heavy, thunder, night);
            String pct = String.format(Locale.ROOT, "%d%%", Math.round(rain * 100));
            g.drawString(font, pct, colX + (colW - font.width(pct)) / 2, rowTop + 42, rain >= 0.5f ? RAIN : DIM, false);
            if (temps) {
                String t = String.valueOf(Math.round(p.getFloat("Warm")));
                g.drawString(font, t, colX + (colW - font.width(t)) / 2, rowTop + 54, TEMP, false);
                String c = String.valueOf(Math.round(p.getFloat("Cold")));
                g.drawString(font, c, colX + (colW - font.width(c)) / 2, rowTop + 64, 0xFF8FB8DE, false);
            }
            if (winds) {
                String k = String.format(Locale.ROOT, "%d", Math.round(p.getFloat("Wind")));
                g.drawString(font, k, colX + (colW - font.width(k)) / 2, rowTop + 76, WIND, false);
            }
        }
        int ly = rowTop + 88;
        g.drawString(font, Component.translatable("gui.fts_geology.terminal.legend", temps ? DEG + "C" : DASH, winds ? "kn" : DASH), x + 6, ly, FAINT, false);
        // Where the forecast is PMWeather's, its wind row is the wind now (with its storms moved on): said under the legend.
        if (winds && data.getBoolean("WindNow")) {
            g.drawString(font, font.plainSubstrByWidth(Component.translatable("gui.fts_geology.terminal.wind_now").getString(), w - 12),
                    x + 6, ly + 10, WIND & 0xB0FFFFFF, false);
        }
        text(g, summary(fc), x + 6, y + h - 32, w - 12, TEXT);
    }

    /**
     * The storm warning at the top of a page, where PMWeather keeps the weather and the station has one (see
     * StormWarning): a tornado's or a severe storm's type and wind, how far and which way, when it comes or that it is
     * moving away, and whether it grows or weakens; or hail or thunder near. Drawn in one line, slid along where it is longer than the page (TextSlide); gives
     * how much lower the page's own drawing starts, nothing without a warning.
     */
    private int warning(GuiGraphics g, int x, int y, int w) {
        if (!data.contains("Warning")) return 0;
        CompoundTag wt = data.getCompound("Warning");
        String kind = wt.getString("Kind");
        Component line;
        if (kind.equals("tornado") || kind.equals("severe")) {
            net.minecraft.network.chat.MutableComponent type = Component.translatable("gui.fts_geology.terminal.storm.type." + wt.getString("Type"));
            if (wt.contains("Ef")) type = type.append(" ").append(Component.translatable("gui.fts_geology.terminal.storm.ef", wt.getInt("Ef")));
            else if (wt.contains("Category")) type = type.append(" ").append(Component.translatable("gui.fts_geology.terminal.storm.category", wt.getInt("Category")));
            float km = wt.getFloat("Km");
            String far = km < 10 ? String.format(Locale.ROOT, "%.1f", km) : String.format(Locale.ROOT, "%.0f", km);
            Component toward = Component.translatable("message.fts_geology.compass." + WeatherInstrumentBlock.compass(wt.getFloat("Toward")));
            net.minecraft.network.chat.MutableComponent tail = Component.empty();
            if (wt.getBoolean("Leaving")) tail.append(Component.translatable("gui.fts_geology.terminal.storm.leaving")).append(", ");
            else if (wt.contains("Eta")) tail.append(Component.translatable("gui.fts_geology.terminal.storm.arrives",
                    String.format(Locale.ROOT, "%.1f", wt.getFloat("Eta")))).append(", ");
            tail.append(Component.translatable(wt.getBoolean("Dying") ? "gui.fts_geology.terminal.storm.weakening" : "gui.fts_geology.terminal.storm.growing"));
            line = Component.translatable("gui.fts_geology.terminal.warning." + kind, type, far, toward, tail);
        } else {
            line = Component.translatable("gui.fts_geology.terminal.warning." + kind);
        }
        int ink = kind.equals("tornado") || kind.equals("severe") ? WARN : SUN;
        // A tornado's line blinks, as a siren would.
        if (kind.equals("tornado") && (ticks / 10) % 2 == 1) ink = TEXT;
        g.fill(x + 2, y + 2, x + w - 2, y + 13, 0xFF2A1E1E);
        // A line longer than the page slides to its end and back, so the whole of it can be read.
        int over = font.width(line) - (w - 12);
        g.enableScissor(x + 5, y + 2, x + w - 5, y + 13);
        g.drawString(font, line.getString(), x + 6 - TextSlide.shift(over, ticks), y + 4, ink, false);
        g.disableScissor();
        return 12;
    }

    /** What the next day holds, in a sentence or two. */
    private Component summary(ListTag fc) {
        double dry12 = 1, dry24 = 1, heavy = 0, thunder = 0;
        int firstWet = -1;
        for (int i = 0; i < fc.size(); i++) {
            CompoundTag p = fc.getCompound(i);
            int from = p.getInt("From");
            float r = p.getFloat("Rain");
            if (from < 12) dry12 *= 1 - r;
            if (from < 24) {
                dry24 *= 1 - r;
                heavy = Math.max(heavy, p.getFloat("Heavy"));
                thunder = Math.max(thunder, p.getFloat("Thunder"));
                if (firstWet < 0 && r >= 0.5f) firstWet = from;
            }
        }
        float tendency = data.getCompound("Now").getFloat("Tendency");
        String pressure = tendency < -1.5 ? "falling_fast" : tendency < -0.5 ? "falling" : tendency > 1.5 ? "rising_fast" : tendency > 0.5 ? "rising" : "steady";
        Component air = Component.translatable("gui.fts_geology.terminal.summary.pressure." + pressure);
        String rain12 = String.format(Locale.ROOT, "%d", Math.round((1 - dry12) * 100)), rain24 = String.format(Locale.ROOT, "%d", Math.round((1 - dry24) * 100));
        Component when = firstWet < 0 ? Component.translatable("gui.fts_geology.terminal.summary.dry")
                : firstWet == 0 ? Component.translatable("gui.fts_geology.terminal.summary.wet_now")
                : Component.translatable("gui.fts_geology.terminal.summary.wet_in", firstWet);
        Component extra = thunder > 0.35 ? Component.translatable("gui.fts_geology.terminal.summary.thunder")
                : heavy > 0.4 ? Component.translatable("gui.fts_geology.terminal.summary.heavy") : Component.empty();
        return Component.translatable("gui.fts_geology.terminal.summary", air, rain12, rain24, when, extra);
    }

    // === The fields ==========================================================

    private void fields(GuiGraphics g, int x, int y, int w, int h) {
        CompoundTag now = data.getCompound("Now");
        int ly = y + 8;
        if (now.contains("SoilWater")) {
            float water = now.getFloat("SoilWater");
            g.drawString(font, Component.translatable("gui.fts_geology.terminal.soil_water"), x + 8, ly, DIM, false);
            int bx = x + 8, bw = w - 16;
            g.fill(bx, ly + 11, bx + bw, ly + 21, 0xFF18252D);
            int col = water < 0.35f ? WARN : water > 0.9f ? RAIN : GOOD;
            g.fill(bx, ly + 11, bx + (int) (bw * Mth.clamp(water, 0, 1)), ly + 21, col);
            String pct = String.format(Locale.ROOT, "%d%%", Math.round(water * 100));
            g.drawString(font, pct, bx + bw - font.width(pct) - 3, ly + 12, TEXT, false);
            g.drawString(font, Component.translatable("gui.fts_geology.terminal.soil_line",
                    Component.translatable("message.fts_geology.soil." + now.getString("Soil")), now.getInt("Table")), x + 8, ly + 25, DIM, false);
            ly += 40;
        }
        ListTag advice = data.getList("Advice", Tag.TAG_STRING);
        for (int i = 0; i < advice.size(); i++) {
            String key = advice.getString(i);
            int col = switch (key) {
                case "irrigate", "drought", "frost", "heat", "storm", "waterlogged" -> WARN;
                case "wait_for_rain", "soil_fine", "dry_window" -> GOOD;
                default -> DIM;
            };
            g.fill(x + 8, ly + 2, x + 12, ly + 6, col);
            ly += text(g, Component.translatable("gui.fts_geology.terminal.advice." + key), x + 16, ly, w - 26, TEXT) + 4;
            if (ly > y + h - 10) break;
        }
    }

    // === The volcano observatory =============================================

    /** The observatory's instruments, in the order of the page's cards. */
    private static final WeatherInstrumentBlock.Instrument[] OBSERVATORY = {WeatherInstrumentBlock.Instrument.TILTMETER,
            WeatherInstrumentBlock.Instrument.GPS, WeatherInstrumentBlock.Instrument.GAS_METER};

    /**
     * The volcano page: the alert across the top, then a card for each of the tiltmeter, the GPS station and the gas
     * meter -- what it reads now and a small chart of its day's record, with how far that moved in the day (warm where
     * it rose, as a waking volcano's readings do). The GPS station's plate motion has no chart: the plates stand still in
     * play. With none of the three within reach, what to set up and where.
     */
    /** The key of an observatory instrument's main reading in the terminal's volcano data. */
    private static String readingKey(WeatherInstrumentBlock.Instrument in) {
        return switch (in) {
            case TILTMETER -> "Tilt";
            case GPS -> "Drift";
            default -> "CO2";
        };
    }

    private void volcano(GuiGraphics g, int x, int y, int w, int h) {
        CompoundTag v = data.getCompound("Volcano"), hist = data.getCompound("History");
        int has = data.getInt("Has");
        boolean any = false;
        for (WeatherInstrumentBlock.Instrument in : OBSERVATORY) any |= (has & (1 << in.ordinal())) != 0;
        if (!any) {
            text(g, Component.translatable("gui.fts_geology.terminal.volcano.none"), x + 8, y + 10, w - 16, DIM);
            return;
        }
        String alert = v.getString("Alert");
        int ac = alertColour(alert);
        g.fill(x + 4, y + 4, x + w - 4, y + 18, 0xFF223440);
        g.fill(x + 4, y + 4, x + 8, y + 18, ac);
        if (!alert.isEmpty()) {
            g.drawString(font, font.plainSubstrByWidth(Component.translatable("message.fts_geology.alert." + alert).getString(), w - 20),
                    x + 12, y + 7, ac, false);
        }
        int tw = (w - 16) / 3, ty = y + 22, th = h - 26;
        for (int i = 0; i < OBSERVATORY.length; i++) {
            WeatherInstrumentBlock.Instrument in = OBSERVATORY[i];
            int tx = x + 4 + i * (tw + 4);
            // A station's copy kept by an older version has the instrument but none of its readings: shown as not
            // connected rather than as a row of zeros that look read.
            boolean on = (has & (1 << in.ordinal())) != 0 && v.contains(readingKey(in));
            g.fill(tx, ty, tx + tw, ty + th, 0xFF223440);
            frame(g, tx, ty, tw, th, on ? colorOf(in) & 0x80FFFFFF : FAINT);
            String block = in == WeatherInstrumentBlock.Instrument.GPS ? "gps_station" : in.key();
            g.drawString(font, font.plainSubstrByWidth(Component.translatable("block.fts_geology." + block).getString(), tw - 8),
                    tx + 5, ty + 4, on ? DIM : FAINT, false);
            if (!on) {
                g.drawString(font, Component.translatable("gui.fts_geology.terminal.missing"), tx + 5, ty + th - 13, FAINT, false);
                continue;
            }
            String big, unit;
            Component sub, second = null;
            int sy = ty + 60, sh = th - 64;
            switch (in) {
                case TILTMETER -> {
                    float t = v.getFloat("Tilt");
                    big = String.format(Locale.ROOT, t >= 10 ? "%.0f" : "%.1f", t);
                    unit = MICRO + "rad";
                    // Under a microradian it is only the earth tide rocking the ground: no way it rises toward.
                    if (t < 1f) {
                        sub = Component.translatable("gui.fts_geology.terminal.volcano.level");
                    } else {
                        sub = Component.translatable("gui.fts_geology.terminal.volcano.toward");
                        second = Component.empty().append(compassName(v.getFloat("TiltToward")))
                                .append(String.format(Locale.ROOT, " %.0f", v.getFloat("TiltToward")) + DEG);
                    }
                    spark(g, tx + 4, sy, tw - 8, sh, hist, "TILT", null, 1f, false, colorOf(in), "%+.1f", MICRO + "rad", 0.5f);
                }
                case GPS -> {
                    big = String.format(Locale.ROOT, "%.0f", v.getFloat("Drift"));
                    unit = Component.translatable("gui.fts_geology.terminal.volcano.mm_year").getString();
                    sub = Component.translatable("gui.fts_geology.terminal.volcano.drift", compassName(v.getFloat("DriftToward")));
                    second = Component.translatable("gui.fts_geology.terminal.volcano.uplift", String.format(Locale.ROOT, "%+.0f", v.getFloat("Uplift")));
                    spark(g, tx + 4, sy, tw - 8, sh, hist, "UPLIFT", null, 2f, true, colorOf(in), "%+.0f", "cm", 1f);
                }
                default -> {
                    big = String.format(Locale.ROOT, "%.0f", v.getFloat("CO2"));
                    unit = "ppm";
                    sub = Component.translatable("gui.fts_geology.terminal.volcano.co2");
                    second = Component.literal(String.format(Locale.ROOT, "SO2 %.1f ppm", v.getFloat("SO2")));
                    int half = (sh - 4) / 2;
                    spark(g, tx + 4, sy, tw - 8, half, hist, "CO2", "CO2", 40f, true, colorOf(in), "%+.0f", "ppm", 20f);
                    spark(g, tx + 4, sy + half + 4, tw - 8, half, hist, "SO2", "SO2", 1f, true, SUN, "%+.1f", "ppm", 0.2f);
                }
            }
            g.pose().pushPose();
            g.pose().translate(tx + 5, ty + 16, 0);
            g.pose().scale(2f, 2f, 1f);
            g.drawString(font, big, 0, 0, colorOf(in), false);
            g.pose().popPose();
            g.drawString(font, font.plainSubstrByWidth(unit, Math.max(0, tw - 10 - font.width(big) * 2)), tx + 7 + font.width(big) * 2, ty + 23, DIM, false);
            g.drawString(font, font.plainSubstrByWidth(sub.getString(), tw - 8), tx + 5, ty + 36, DIM, false);
            if (second != null) g.drawString(font, font.plainSubstrByWidth(second.getString(), tw - 8), tx + 5, ty + 47, TEXT, false);
        }
    }

    /**
     * A small chart of one series' day, as {@link com.jeladastudios.ftsgeology.instrument.DayTrend} reads it, and under
     * it how far it moved in the day: warm where it rose by {@code steady} or more, cool where it fell, dim where it held.
     * A scale never narrower than {@code minSpan} keeps a quiet instrument's noise a flat line. Two charts on one card
     * carry a {@code label} in the corner to tell them apart.
     */
    private void spark(GuiGraphics g, int x, int y, int w, int h, CompoundTag hist, String series, @org.jetbrains.annotations.Nullable String label,
                       float minSpan, boolean fromZero, int colour, String change, String unit, float steady) {
        ListTag l = hist.getList(series, Tag.TAG_FLOAT);
        float[] v = new float[l.size()];
        for (int i = 0; i < v.length; i++) v[i] = l.getFloat(i);
        com.jeladastudios.ftsgeology.instrument.DayTrend trend = com.jeladastudios.ftsgeology.instrument.DayTrend.of(v);
        int ph = h - 11;
        g.fill(x, y, x + w, y + ph, 0xFF18252D);
        float[] scale = trend.scale(minSpan, fromZero);
        if (scale == null) {
            g.drawString(font, font.plainSubstrByWidth(Component.translatable("gui.fts_geology.terminal.volcano.recording").getString(), w - 4),
                    x + 3, y + ph / 2 - 4, FAINT, false);
            return;
        }
        float lo = scale[0], hi = scale[1], step = w / (float) Math.max(1, v.length - 1);
        float prevX = Float.NaN, prevY = Float.NaN;
        for (int i = 0; i < v.length; i++) {
            if (Float.isNaN(v[i])) {
                prevX = Float.NaN;
                continue;
            }
            float vx = x + i * step, vy = y + ph - 2 - (v[i] - lo) / (hi - lo) * (ph - 3);
            if (!Float.isNaN(prevX)) line(g, prevX, prevY, vx, vy, colour);
            else g.fill((int) vx, (int) vy, (int) vx + 1, (int) vy + 2, colour);
            prevX = vx;
            prevY = vy;
        }
        // The label goes on over the line, on a patch of the chart's own ground, so a series climbing to the corner
        // does not run through it.
        if (label != null) {
            int lx = x + w - font.width(label) - 2;
            g.fill(lx - 1, y + 1, x + w, y + 11, 0xFF18252D);
            g.drawString(font, label, lx, y + 2, FAINT, false);
        }
        String dir = trend.direction(steady);
        float c = trend.change();
        String moved = Float.isNaN(c) ? DASH : com.jeladastudios.ftsgeology.instrument.DayTrend.changeText(change, c) + " " + unit;
        int col = "rising".equals(dir) ? WARN : "falling".equals(dir) ? GOOD : DIM;
        g.drawString(font, font.plainSubstrByWidth(Component.translatable("gui.fts_geology.terminal.volcano.change", moved).getString(), w),
                x, y + ph + 2, col, false);
    }

    /** The alert's colour: green, yellow, orange, red; dim for none. */
    private static int alertColour(String alert) {
        return switch (alert) {
            case "green" -> 0xFF6CC47A;
            case "yellow" -> SUN;
            case "orange" -> TEMP;
            case "red" -> WARN;
            default -> DIM;
        };
    }

    private static Component compassName(float degrees) {
        return Component.translatable("message.fts_geology.compass." + WeatherInstrumentBlock.compass(degrees));
    }

    // === Drawing ===========================================================

    /** A small picture of a stretch's weather: sun or moon, cloud, rain, a downpour, thunder. */
    private void icon(GuiGraphics g, int x, int y, float rain, float heavy, float thunder, boolean night) {
        if (rain < 0.5f) {
            int c = night ? 0xFFDCE3F0 : SUN;
            g.fill(x + 3, y + 1, x + 11, y + 9, c);
            g.fill(x + 2, y + 2, x + 12, y + 8, c);
            if (!night) {
                g.fill(x + 6, y - 2, x + 8, y, c);
                g.fill(x + 6, y + 10, x + 8, y + 12, c);
                g.fill(x - 1, y + 4, x + 1, y + 6, c);
                g.fill(x + 13, y + 4, x + 15, y + 6, c);
            } else {
                g.fill(x + 6, y + 1, x + 12, y + 7, 0xFF1C2A33);
            }
            if (rain < 0.25f) return;
        }
        int cloud = thunder > 0.35f || heavy > 0.4f ? DARK_CLOUD : CLOUD;
        g.fill(x + 3, y + 5, x + 15, y + 11, cloud);
        g.fill(x + 5, y + 2, x + 11, y + 6, cloud);
        g.fill(x + 1, y + 7, x + 4, y + 11, cloud);
        if (rain < 0.5f) return;
        int drops = heavy > 0.4f ? 5 : 3;
        for (int i = 0; i < drops; i++) g.fill(x + 3 + i * 3, y + 12, x + 4 + i * 3, y + 15, RAIN);
        if (thunder > 0.35f) {
            g.fill(x + 8, y + 10, x + 10, y + 13, SUN);
            g.fill(x + 6, y + 13, x + 9, y + 14, SUN);
            g.fill(x + 6, y + 14, x + 8, y + 17, SUN);
        }
    }

    private static void line(GuiGraphics g, float x0, float y0, float x1, float y1, int color) {
        int steps = (int) Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)));
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            int px = Math.round(Mth.lerp(t, x0, x1)), py = Math.round(Mth.lerp(t, y0, y1));
            g.fill(px, py, px + 1, py + 2, color);
        }
    }

    private static void frame(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    /** Text wrapped to a width; returns the height it took. */
    private int text(GuiGraphics g, Component c, int x, int y, int w, int color) {
        List<FormattedCharSequence> lines = font.split(c, w);
        for (int i = 0; i < lines.size(); i++) g.drawString(font, lines.get(i), x, y + i * 10, color, false);
        return lines.size() * 10;
    }

    private static int colorOf(WeatherInstrumentBlock.Instrument in) {
        return switch (in) {
            case BAROMETER -> PRESSURE;
            case THERMOMETER -> TEMP;
            case HYGROMETER -> HUMID;
            case ANEMOMETER -> WIND;
            case RAIN_GAUGE -> RAIN;
            case SOIL_PROBE -> GOOD;
            case TILTMETER -> TILT_INK;
            case GPS -> GPS_INK;
            case GAS_METER -> GAS_INK;
        };
    }

    private static String trend(float t) {
        return t < -1.5 ? "falling_fast" : t < -0.5 ? "falling" : t > 1.5 ? "rising_fast" : t > 0.5 ? "rising" : "steady";
    }

    private static String fmt(float v) {
        return Math.abs(v) >= 100 ? String.format(Locale.ROOT, "%.0f", v) : String.format(Locale.ROOT, "%.1f", v);
    }

    /** The game's time of day as a clock: tick 0 is six in the morning. */
    private static String clock(long dayTime) {
        long t = Math.floorMod(dayTime, 24000L);
        int hour = (int) ((t / 1000 + 6) % 24), minute = (int) (t % 1000 * 60 / 1000);
        return String.format(Locale.ROOT, "%02d:%02d", hour, minute);
    }
}
