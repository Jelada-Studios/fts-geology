package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleConsumer;

/**
 * The world's own settings, for a singleplayer world: the earthquakes and the volcanoes, from the World settings button
 * of the player's settings (ClientConfigScreen). Players asked to change these in game rather than in
 * saves/&lt;world&gt;/serverconfig/fts_geology.toml by hand. The page only works while a singleplayer world is open: then
 * the world's server runs in this same game, its settings are the very values the page reads, and what the page
 * writes is saved into that world's own file. On a server the settings belong to the server and are changed in its
 * file; a player joined to one only holds a copy, so the button that leads here is greyed out there.
 *
 * <p>Nothing is written while the player moves the controls. Done writes the settings that differ from what the file
 * held when the page opened, on the world's server thread between two of its ticks (server.execute), and saves the
 * file; Cancel, or Escape as on vanilla's game rules page, leaves the world as it was. A setting only the file has a
 * value for that the page's ladder lacks (one typed in by hand) is shown as it is and left alone unless the player
 * moves its slider. Some settings are read again at once (whether quakes and eruptions happen at all), others only
 * when the next event is drawn: a volcano already asleep keeps the quiet time it drew before.</p>
 *
 * <p>Every value here is one of GeyserConfig's own (quakesEnabled, smallQuakes, quakeRecurrenceDays, smallQuakeRate,
 * quakeFeltFloor, volcanoEruptions, volcanoDormantMinTicks and volcanoDormantMaxTicks shown in minutes,
 * yellowstoneEruptions, stratoPlinianChance shown in hundredths, and disabledOres as a line of text under them);
 * the sliders' ladders are in WorldSettingsSteps. The ores turned off reach new chunks only, as the file's own comment
 * says; the ore filter's set of blocks is worked out again at once after the write.</p>
 */
public final class WorldSettingsScreen extends Screen {

    private static final String PREFIX = "screen.fts_geology.world_config.";
    private static final int GREY = 0xA0A0A0;
    /** The width of the ore line's label, in front of its text box. */
    private static final int ORE_LABEL = 100;
    private final Screen parent;
    /** Whether the page found a singleplayer world it can change when it was opened. */
    private final boolean ready;
    private final List<Entry<?>> entries = new ArrayList<>();
    private Entry<Boolean> quakes, smallQuakes, eruptions, yellowstone;
    private Entry<Double> quakeDays, smallRate, feltFloor, plinian;
    private Entry<Integer> dormantMin, dormantMax;
    private Entry<List<? extends String>> ores;
    private StepSlider dormantMinSlider, dormantMaxSlider;
    /** Where the note under the controls starts, set by init. */
    private int noteY;
    /** Whether the whole note fits between the ore line and the buttons, set by init; if not it is Done's tooltip only. */
    private boolean noteFits;

    public WorldSettingsScreen(Screen parent) {
        super(Component.translatable("screen.fts_geology.world_config"));
        this.parent = parent;
        // available() asks whether the world's settings are loaded (not yet while the world is opening, no longer
        // while it is closing). Asked, not caught: NeoForge throws an illegal state for an unloaded value (its cache is
        // cleared when the file goes), and the spec's own answer says the same before any value is touched.
        boolean found = available(Minecraft.getInstance());
        if (found) {
            quakes = entry(GeyserConfig.QUAKES_ENABLED);
            smallQuakes = entry(GeyserConfig.SMALL_QUAKES);
            quakeDays = entry(GeyserConfig.QUAKE_RECURRENCE_DAYS);
            smallRate = entry(GeyserConfig.SMALL_QUAKE_RATE);
            feltFloor = entry(GeyserConfig.QUAKE_FELT_FLOOR);
            eruptions = entry(GeyserConfig.VOLCANO_ERUPTIONS);
            dormantMin = entry(GeyserConfig.VOLCANO_DORMANT_MIN_TICKS);
            dormantMax = entry(GeyserConfig.VOLCANO_DORMANT_MAX_TICKS);
            yellowstone = entry(GeyserConfig.YELLOWSTONE_ERUPTIONS);
            plinian = entry(GeyserConfig.STRATO_PLINIAN_CHANCE);
            ores = entry(GeyserConfig.DISABLED_ORES);
        }
        this.ready = found;
    }

    /**
     * Whether the world settings can be changed from here: a singleplayer world is open (opened to LAN counts, its
     * host is still this game) and its server is running with its settings loaded. Joined to a server, false.
     */
    public static boolean available(Minecraft mc) {
        if (mc == null || !mc.hasSingleplayerServer()) return false;
        IntegratedServer server = mc.getSingleplayerServer();
        return server != null && server.isRunning() && GeyserConfig.SPEC.isLoaded();
    }

    @Override
    protected void init() {
        int x = width / 2 - 155, y = top(), h = 20, gap = 24, col = 150, right = x + 160;
        if (!ready) {
            addRenderableWidget(Button.builder(Component.translatable("gui.back"), b -> onClose())
                    .bounds(width / 2 - 100, Math.max(height / 2 + 10, height - 28), 200, h).build());
            return;
        }
        // The earthquakes on the left, the volcanoes on the right, five rows each under a heading drawn by render.
        toggle(quakes, "quakesEnabled", x, y, col, h);
        toggle(smallQuakes, "smallQuakes", x, y + gap, col, h);
        slider("quakeRecurrenceDays", x, y + gap * 2, col, WorldSettingsSteps.QUAKE_DAYS, quakeDays.now,
                v -> quakeDays.now = v);
        slider("smallQuakeRate", x, y + gap * 3, col, WorldSettingsSteps.SMALL_QUAKE_RATE, smallRate.now,
                v -> smallRate.now = v);
        slider("quakeFeltFloor", x, y + gap * 4, col, WorldSettingsSteps.FELT_FLOOR, feltFloor.now,
                v -> feltFloor.now = v);

        toggle(eruptions, "volcanoEruptions", right, y, col, h);
        dormantMinSlider = slider("volcanoDormantMin", right, y + gap, col, WorldSettingsSteps.DORMANT_MINUTES,
                WorldSettingsSteps.minutes(dormantMin.now), v -> dormant(WorldSettingsSteps.ticks(v), true));
        dormantMaxSlider = slider("volcanoDormantMax", right, y + gap * 2, col, WorldSettingsSteps.DORMANT_MINUTES,
                WorldSettingsSteps.minutes(dormantMax.now), v -> dormant(WorldSettingsSteps.ticks(v), false));
        toggle(yellowstone, "yellowstoneEruptions", right, y + gap * 3, col, h);
        slider("stratoPlinianChance", right, y + gap * 4, col, WorldSettingsSteps.PLINIAN_PERCENT,
                plinian.now * 100.0, v -> plinian.now = v / 100.0);

        // The ores turned off, a line of text across both columns with its label in front (drawn by render).
        EditBox oreBox = new EditBox(font, x + ORE_LABEL, y + gap * 5, 310 - ORE_LABEL, h,
                Component.translatable(PREFIX + "disabledOres"));
        oreBox.setMaxLength(1024);
        oreBox.setValue(WorldSettingsSteps.oresText(ores.now));
        oreBox.setHint(Component.translatable(PREFIX + "disabledOres.hint"));
        oreBox.setTooltip(Tooltip.create(Component.translatable(PREFIX + "disabledOres.tooltip")));
        oreBox.setResponder(text -> ores.now = WorldSettingsSteps.ores(text));
        addRenderableWidget(oreBox);

        // Done and Cancel stand at the foot of the screen, as on vanilla's pages, whatever the note's length: at the
        // smallest scaled height (240, a 1280x720 screen or a 1440p one on auto scale) the note does not fit between
        // the ore line and them. It is drawn only where it fits whole, and is always Done's tooltip as well.
        noteY = y + gap * 6 + 4;
        int buttons = height - 28;
        int lines = font.split(Component.translatable(PREFIX + "note"), 310).size();
        noteFits = noteY + lines * 10 - 1 <= buttons - 2;
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> {
                    apply();
                    back();
                })
                .tooltip(Tooltip.create(Component.translatable(PREFIX + "note")))
                .bounds(width / 2 - 155, buttons, 150, h).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.cancel"), b -> back())
                .bounds(width / 2 + 5, buttons, 150, h).build());
    }

    /**
     * The volcanoes' shortest or longest quiet time moved to {@code ticks}: the other follows where they would cross,
     * and its slider is shown again.
     */
    private void dormant(int ticks, boolean movedShortest) {
        int[] pair = WorldSettingsSteps.ordered(movedShortest ? ticks : dormantMin.now,
                movedShortest ? dormantMax.now : ticks, movedShortest);
        if (pair[0] != dormantMin.now) {
            dormantMin.now = pair[0];
            if (!movedShortest && dormantMinSlider != null) dormantMinSlider.show(WorldSettingsSteps.minutes(pair[0]));
        }
        if (pair[1] != dormantMax.now) {
            dormantMax.now = pair[1];
            if (movedShortest && dormantMaxSlider != null) dormantMaxSlider.show(WorldSettingsSteps.minutes(pair[1]));
        }
    }

    /**
     * Writes what the player changed into the world's settings and saves its file. The writes are handed to the
     * world's server, which runs them between two ticks, so no tick sees half of them; the values are taken here, on
     * the game's own thread, before the page goes.
     */
    private void apply() {
        List<Runnable> writes = new ArrayList<>();
        List<String> names = new ArrayList<>();
        List<List<String>> paths = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        boolean oresChanged = ores != null && ores.changed();
        for (Entry<?> e : entries) {
            if (!e.changed()) continue;
            writes.add(e.write());
            paths.add(e.config.getPath());
            values.add(e.now);
            names.add(String.join(".", e.config.getPath()) + "=" + e.now);
        }
        if (writes.isEmpty() || minecraft == null || !available(minecraft)) return;
        IntegratedServer server = minecraft.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            // The world may have closed between Done and this task: its settings are gone, and set would fail.
            if (!GeyserConfig.SPEC.isLoaded()) {
                GeysersMod.LOGGER.warn("World settings not written: the world's settings are no longer loaded");
                return;
            }
            try {
                for (Runnable w : writes) w.run();
                java.nio.file.Path own = saveToWorld(server, paths, values);
                // The ore filter keeps its set of blocks until told: worked out again from the new list.
                if (oresChanged) com.jeladastudios.ftsgeology.worldgen.OreFilter.invalidate();
                GeysersMod.LOGGER.info("World settings changed in game and saved to {}: {}", own, names);
            } catch (RuntimeException | java.io.IOException e) {
                // Unloaded halfway (NeoForge throws an illegal state for an unloaded value): logged.
                GeysersMod.LOGGER.warn("World settings could not be written: {}", e.toString());
            }
        });
    }

    /**
     * Saves the changed settings into the world's own serverconfig/fts_geology.toml. NeoForge 1.21 loads a server's
     * settings from the game's config/fts_geology.toml, shared by every world, unless the world holds its own copy in
     * serverconfig, which then wins; saving the loaded settings would change every world of the game. So the values are
     * set in memory only (they act at once) and written into the world's own file, made from the shared one first if
     * the world has none yet: from the next start on the world loads its own file, and the shared one stays as it was.
     */
    private static java.nio.file.Path saveToWorld(IntegratedServer server, List<List<String>> paths, List<Object> values)
            throws java.io.IOException {
        java.nio.file.Path dir = server.getWorldPath(new net.minecraft.world.level.storage.LevelResource("serverconfig"));
        java.nio.file.Path own = dir.resolve("fts_geology.toml");
        if (!java.nio.file.Files.exists(own)) {
            java.nio.file.Files.createDirectories(dir);
            java.nio.file.Path shared = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get().resolve("fts_geology.toml");
            if (java.nio.file.Files.exists(shared)) java.nio.file.Files.copy(shared, own);
        }
        com.electronwill.nightconfig.toml.TomlFormat toml = com.electronwill.nightconfig.toml.TomlFormat.instance();
        com.electronwill.nightconfig.core.CommentedConfig file = java.nio.file.Files.exists(own)
                ? toml.createParser().parse(own, com.electronwill.nightconfig.core.file.FileNotFoundAction.THROW_ERROR)
                : com.electronwill.nightconfig.core.CommentedConfig.inMemory();
        for (int i = 0; i < paths.size(); i++) file.set(paths.get(i), values.get(i));
        toml.createWriter().write(file, own, com.electronwill.nightconfig.core.io.WritingMode.REPLACE);
        return own;
    }

    /** Where the first row of controls stands: under the title and the column headings. */
    private int top() {
        return height / 6 + 8;
    }

    private void back() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    /** Escape leaves the world's settings as they were, as Cancel does. */
    @Override
    public void onClose() {
        back();
    }

    private void toggle(Entry<Boolean> entry, String key, int x, int y, int w, int h) {
        addRenderableWidget(CycleButton.onOffBuilder(entry.now)
                .withTooltip(v -> Tooltip.create(Component.translatable(PREFIX + key + ".tooltip")))
                .create(x, y, w, h, Component.translatable(PREFIX + key), (b, v) -> entry.now = v));
    }

    private StepSlider slider(String key, int x, int y, int w, double[] steps, double initial, DoubleConsumer change) {
        StepSlider slider = new StepSlider(x, y, w, key, steps, initial, change);
        slider.setTooltip(Tooltip.create(Component.translatable(PREFIX + key + ".tooltip")));
        addRenderableWidget(slider);
        return slider;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        // The screen draws its own background in render here (1.21), so the controls come first and the text over
        // them: drawn before, the background's blur would cover it.
        super.render(g, mouseX, mouseY, partial);
        g.drawCenteredString(font, title, width / 2, 15, 0xFFFFFF);
        if (!ready) {
            int y = height / 2 - 20;
            for (FormattedCharSequence line : font.split(Component.translatable(PREFIX + "unavailable"), 310)) {
                g.drawCenteredString(font, line, width / 2, y, GREY);
                y += 10;
            }
        } else {
            int x = width / 2 - 155, top = top() - 12;
            g.drawString(font, Component.translatable(PREFIX + "quakes"), x, top, 0xFFFFFF);
            g.drawString(font, Component.translatable(PREFIX + "volcanoes"), x + 160, top, 0xFFFFFF);
            g.drawString(font, Component.translatable(PREFIX + "disabledOres"), x, top() + 24 * 5 + 6, 0xFFFFFF);
            if (noteFits) {
                int y = noteY;
                for (FormattedCharSequence line : font.split(Component.translatable(PREFIX + "note"), 310)) {
                    g.drawString(font, line, x, y, GREY);
                    y += 10;
                }
            }
        }
    }

    private <T> Entry<T> entry(ModConfigSpec.ConfigValue<T> config) {
        Entry<T> e = new Entry<>(config);
        entries.add(e);
        return e;
    }

    /** One world setting: what the file held when the page opened and what the page holds now. */
    private static final class Entry<T> {
        final ModConfigSpec.ConfigValue<T> config;
        final T was;
        T now;

        Entry(ModConfigSpec.ConfigValue<T> config) {
            this.config = config;
            this.was = config.get();
            this.now = was;
        }

        boolean changed() {
            if (was instanceof Double a && now instanceof Double b) return !WorldSettingsSteps.same(a, b);
            return !was.equals(now);
        }

        /** The write for the server thread, the value taken now. */
        Runnable write() {
            final T value = now;
            return () -> config.set(value);
        }
    }

    /**
     * A slider over one of WorldSettingsSteps' ladders. It shows the value it stands for, which until the player
     * moves it is what the file holds, even where the ladder has no such step.
     */
    private final class StepSlider extends AbstractSliderButton {
        private final String key;
        private final double[] steps;
        private final DoubleConsumer change;
        private double shown;

        StepSlider(int x, int y, int w, String key, double[] steps, double initial, DoubleConsumer change) {
            super(x, y, w, 20, Component.empty(),
                    WorldSettingsSteps.positionOf(steps, WorldSettingsSteps.nearest(steps, initial)));
            this.key = key;
            this.steps = steps;
            this.change = change;
            this.shown = initial;
            updateMessage();
        }

        /** Stands for {@code v} without telling the page: another control moved this one. */
        void show(double v) {
            shown = v;
            value = WorldSettingsSteps.positionOf(steps, WorldSettingsSteps.nearest(steps, v));
            updateMessage();
        }

        @Override
        protected void updateMessage() {
            setMessage(Component.translatable(PREFIX + key, WorldSettingsSteps.text(shown)));
        }

        @Override
        protected void applyValue() {
            double v = steps[WorldSettingsSteps.stepAt(steps, value)];
            if (v == shown) return;
            shown = v;
            change.accept(v);
        }
    }
}
