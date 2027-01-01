// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.relief.ClimatePatches;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefClimate;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefPreview;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefStartPlace;
import com.jeladastudios.ftsgeology.worldgen.relief.StartPlace;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * On the world creation screen's World tab, with FT's Geology (Relief) picked: the new world's biome size and
 * temperature offset ({@link ReliefClimate}), two sliders side by side under the tab's rows (under the rivers' button
 * when that is there). They start at what the game's defaultconfigs give a new world, or the mod's own values; the
 * screen hands its choice on only once a slider is moved, so an untouched screen leaves a pack's defaultconfigs in
 * charge. The world keeps what it was made with.
 *
 * <p>Under them (or beside them, a third each, where the screen has no room for another row) the start place
 * ({@link StartPlace}, round 402): where the new world's first spawn goes. It starts at what defaultconfigs give
 * (reliefStartPlace), else RANDOM, and like the sliders hands its choice on only once it is changed. Its last entry,
 * and the small button beside it, open the map ({@link StartMapScreen}, round 416) the place is picked on.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClimateButtons {

    private ClimateButtons() {}

    /** The sizes a player picks from: a quarter of today's patches to four times them. */
    static final double[] SIZES = {0.25, 0.33, 0.5, 0.67, 0.75, 1.0, 1.25, 1.5, 2.0, 2.5, 3.0, 4.0};
    /** The offsets, a tenth of the climate's unit at a time. */
    static final double[] OFFSETS = new double[21];

    static {
        for (int i = 0; i < OFFSETS.length; i++) OFFSETS[i] = Math.round((i - 10) * 0.1 * 100.0) / 100.0;
    }

    private static Step sizeSlider, offsetSlider;
    private static CycleButton<StartPlace> startButton;
    private static StartPlace startPlace = StartPlace.RANDOM;
    private static MapButton mapButton;
    /** The place picked on the map, and what the map was of: another seed or climate, and it means nothing. */
    private static ReliefPreview.Spot picked;
    private static Object pickedOf;
    /** Whether a slider has been moved, so that its value and not the config's is what the world gets. */
    private static boolean slid;
    private static double size = ClimatePatches.SIZE_DEFAULT, offset = ClimatePatches.OFFSET_DEFAULT;
    private static WeakReference<CreateWorldScreen> screenSeen = new WeakReference<>(null);

    /** Whether a widget is one of these sliders (for the rivers' button, which lays itself out under the tab's rows). */
    static boolean owns(AbstractWidget w) {
        return w != null && (w == sizeSlider || w == offsetSlider || w == startButton || w == mapButton);
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof CreateWorldScreen screen)) return;
        // A new screen starts from what a new world would get; the same one laid out again (a resize) keeps the choice.
        if (screenSeen.get() != screen) {
            screenSeen = new WeakReference<>(screen);
            double[] start = fromDefaultConfigs();
            size = nearest(SIZES, start[0]);
            offset = nearest(OFFSETS, start[1]);
            ReliefClimate.choose(Double.NaN, Double.NaN);
            startPlace = startFromDefaultConfigs();
            ReliefStartPlace.choose(null);
            picked = null;
            pickedOf = null;
            slid = false;
        }
        sizeSlider = new Step(0, 0, 100, SIZES, size, "fts_geology.climate.size", v -> size = v);
        offsetSlider = new Step(0, 0, 100, OFFSETS, offset, "fts_geology.climate.offset", v -> offset = v);
        sizeSlider.setTooltip(Tooltip.create(Component.translatable("fts_geology.climate.size.tooltip")));
        offsetSlider.setTooltip(Tooltip.create(Component.translatable("fts_geology.climate.offset.tooltip")));
        startButton = CycleButton.<StartPlace>builder(p -> p == StartPlace.MAP && picked != null
                        ? Component.translatable("fts_geology.start.map.at", picked.x(), picked.z())
                        : Component.translatable("fts_geology.start." + p.id()))
                .withValues(StartPlace.values())
                .withInitialValue(startPlace)
                .withTooltip(p -> Tooltip.create(Component.translatable("fts_geology.start." + p.id() + ".tooltip")))
                .create(0, 0, 100, 20, Component.translatable("fts_geology.start.label"), (b, v) -> {
                    startPlace = v;
                    if (v == StartPlace.MAP) {
                        if (picked != null) ReliefStartPlace.choosePoint(picked.x(), picked.z());
                        else openMap(screen);
                    } else {
                        ReliefStartPlace.choose(v);
                    }
                });
        mapButton = new MapButton(() -> openMap(screen));
        boolean show = shown(screen);
        sizeSlider.visible = show;
        offsetSlider.visible = show;
        startButton.visible = show;
        mapButton.visible = show;
        event.addListener(sizeSlider);
        event.addListener(offsetSlider);
        event.addListener(startButton);
        event.addListener(mapButton);
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Pre event) {
        if (sizeSlider == null || !(event.getScreen() instanceof CreateWorldScreen screen) || screenSeen.get() != screen) return;
        boolean show = shown(screen) && place(screen);
        if (picked != null && !java.util.Objects.equals(pickedOf, pictured(screen))) {
            // The seed or the climate is another now: that ground is not there any more.
            picked = null;
            if (startPlace == StartPlace.MAP) back();
        }
        sizeSlider.visible = show;
        offsetSlider.visible = show;
        startButton.visible = show;
        mapButton.visible = show;
    }

    /** On the World tab, with the relief world picked. */
    private static boolean shown(CreateWorldScreen screen) {
        if (!RiverSystemButton.onWorldTab(screen)) return false;
        try {
            var type = screen.getUiState().getWorldType();
            return type != null && type.preset() != null && type.preset().is(ReliefByDefault.RELIEF);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /**
     * Under the tab's last row (and the rivers' button), as wide as its rows, half each: false where the screen has no
     * room for them over its own buttons.
     */
    private static boolean place(CreateWorldScreen screen) {
        int left = Integer.MAX_VALUE, right = Integer.MIN_VALUE, bottom = Integer.MIN_VALUE;
        AbstractWidget rivers = RiverSystemButton.widget();
        for (var child : screen.children()) {
            if (!(child instanceof AbstractWidget w) || owns(w) || w == rivers || !w.visible) continue;
            if (w.getY() < 30 || w.getY() + w.getHeight() > screen.height - 40) continue;
            left = Math.min(left, w.getX());
            right = Math.max(right, w.getX() + w.getWidth());
            bottom = Math.max(bottom, w.getY() + w.getHeight());
        }
        if (bottom == Integer.MIN_VALUE || right - left < 100) return false;
        int y = bottom + 8;
        if (rivers != null && rivers.visible) y += rivers.getHeight() + 4;
        if (y + 20 > screen.height - 36) return false;
        if (y + 44 <= screen.height - 36) {
            // Room for a row of its own: the start place under the sliders, as wide as the rows.
            int half = (right - left - 4) / 2;
            sizeSlider.setX(left);
            sizeSlider.setY(y);
            sizeSlider.setWidth(half);
            offsetSlider.setX(left + half + 4);
            offsetSlider.setY(y);
            offsetSlider.setWidth(right - left - half - 4);
            startButton.setX(left);
            startButton.setY(y + 24);
            startButton.setWidth(right - left - 24);
            mapButton.setX(right - 20);
            mapButton.setY(y + 24);
            return true;
        }
        int third = (right - left - 8) / 3;
        sizeSlider.setX(left);
        sizeSlider.setY(y);
        sizeSlider.setWidth(third);
        offsetSlider.setX(left + third + 4);
        offsetSlider.setY(y);
        offsetSlider.setWidth(third);
        startButton.setX(left + 2 * third + 8);
        startButton.setY(y);
        startButton.setWidth(right - left - 2 * third - 8 - 22);
        mapButton.setX(right - 20);
        mapButton.setY(y);
        return true;
    }

    // === The map (round 416) ===============================================

    /** Opens the map of the world the screen is set to; closed without a place taken, the choice goes back to RANDOM. */
    private static void openMap(CreateWorldScreen screen) {
        // Null where the settings could not be read: the map's screen opens all the same, and says that there is no map.
        ReliefPreview.Setup setup = setup(screen);
        writeSeed(screen);
        Object of = pictured(screen);
        net.minecraft.client.Minecraft.getInstance().setScreen(new StartMapScreen(screen, setup, picked, spot -> {
            if (spot != null) {
                picked = spot;
                pickedOf = of;
            }
            if (picked == null) {
                back();
                return;
            }
            startPlace = StartPlace.MAP;
            ReliefStartPlace.choosePoint(picked.x(), picked.z());
            startButton.setValue(startPlace);
        }));
    }

    /** From the map's entry, no place taken: on to the first of the list, as another click on the button would. */
    private static void back() {
        startPlace = StartPlace.RANDOM;
        ReliefStartPlace.choose(startPlace);
        startButton.setValue(startPlace);
    }

    /** Everything a relief world's ground depends on, as the screen has it now: the picked place holds for no other. */
    private static Object pictured(CreateWorldScreen screen) {
        try {
            var options = screen.getUiState().getSettings().options();
            return java.util.List.of(options.seed(), options.generateStructures(), size, offset);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    /** What the map is set up from: the registries the server would have, the screen's generator, seed and climate. */
    private static ReliefPreview.Setup setup(CreateWorldScreen screen) {
        try {
            var context = screen.getUiState().getSettings();
            var complete = context.selectedDimensions().bake(context.datapackDimensions());
            var access = context.worldgenRegistries()
                    .replaceFrom(net.minecraft.server.RegistryLayer.DIMENSIONS, complete.dimensionsRegistryAccess()).compositeAccess();
            var stem = access.registryOrThrow(net.minecraft.core.registries.Registries.LEVEL_STEM)
                    .get(net.minecraft.world.level.dimension.LevelStem.OVERWORLD);
            if (stem == null) return null;
            var type = stem.type().value();
            double[] world = slid ? new double[] {size, offset} : fromDefaultConfigs();
            return new ReliefPreview.Setup(access, stem.generator(), type.minY(), type.height(), context.options().seed(),
                    context.options().generateStructures(), world[0], world[1]);
        } catch (RuntimeException | Error e) {
            GeysersMod.LOGGER.error("Start map: the world creation screen's settings could not be read", e);
            return null;
        }
    }

    /**
     * An empty seed field means one the game has drawn already and does not show: written into the field as the map
     * opens, so the world made is the one on the map, and the player can keep its number.
     */
    private static void writeSeed(CreateWorldScreen screen) {
        var state = screen.getUiState();
        if (!state.getSeed().isBlank()) return;
        String seed = Long.toString(state.getSettings().options().seed());
        for (var child : screen.children()) {
            // The World tab's one text field; it hands what it is given on to the screen itself.
            if (child instanceof net.minecraft.client.gui.components.EditBox box && box.visible && box.getValue().isBlank()) {
                box.setValue(seed);
                break;
            }
        }
        if (!state.getSeed().equals(seed)) state.setSeed(seed);
    }

    /** The small button with the game's drawn map on it. */
    private static final class MapButton extends net.minecraft.client.gui.components.AbstractButton {
        private static final net.minecraft.world.item.ItemStack ICON = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.FILLED_MAP);
        private final Runnable press;

        MapButton(Runnable press) {
            super(0, 0, 20, 20, Component.translatable("fts_geology.start.map"));
            this.press = press;
            setTooltip(Tooltip.create(Component.translatable("fts_geology.start.map.tooltip")));
        }

        @Override
        public void onPress() {
            press.run();
        }

        @Override
        public void renderString(net.minecraft.client.gui.GuiGraphics g, net.minecraft.client.gui.Font font, int colour) {
            g.renderItem(ICON, getX() + 2, getY() + 2);
        }

        @Override
        protected void updateWidgetNarration(net.minecraft.client.gui.narration.NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }

    private static void moved() {
        slid = true;
        ReliefClimate.choose(size, offset);
    }

    /**
     * What a new world gets from the game's defaultconfigs/fts_geology.toml, as {size, offset}; the mod's own values for
     * any it does not set. Read as text: the server's config is not loaded on the title screen.
     */
    private static double[] fromDefaultConfigs() {
        double[] v = {ClimatePatches.SIZE_DEFAULT, ClimatePatches.OFFSET_DEFAULT};
        try {
            Path file = FMLPaths.GAMEDIR.get().resolve("defaultconfigs").resolve("fts_geology.toml");
            if (!Files.isRegularFile(file)) return v;
            String text = Files.readString(file, StandardCharsets.UTF_8);
            v[0] = ClimatePatches.size(value(text, "reliefBiomeSize", v[0]));
            v[1] = ClimatePatches.offset(value(text, "reliefTemperatureOffset", v[1]));
        } catch (Exception e) {
            GeysersMod.LOGGER.debug("Climate sliders: defaultconfigs not read ({})", e.toString());
        }
        return v;
    }

    /** The start place a new world gets from defaultconfigs/fts_geology.toml; RANDOM where it sets none. */
    private static StartPlace startFromDefaultConfigs() {
        try {
            Path file = FMLPaths.GAMEDIR.get().resolve("defaultconfigs").resolve("fts_geology.toml");
            if (!Files.isRegularFile(file)) return StartPlace.RANDOM;
            Matcher m = Pattern.compile("(?m)^\\s*reliefStartPlace\\s*=\\s*\"?([A-Za-z_]+)").matcher(Files.readString(file, StandardCharsets.UTF_8));
            return m.find() ? StartPlace.parse(m.group(1)) : StartPlace.RANDOM;
        } catch (Exception e) {
            return StartPlace.RANDOM;
        }
    }

    static double value(String toml, String key, double fallback) {
        Matcher m = Pattern.compile("(?m)^\\s*" + key + "\\s*=\\s*([-+0-9.eE]+)").matcher(toml);
        if (!m.find()) return fallback;
        try {
            return Double.parseDouble(m.group(1));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /** The step of a ladder nearest a value. */
    static double nearest(double[] ladder, double v) {
        double best = ladder[0];
        for (double s : ladder) if (Math.abs(s - v) < Math.abs(best - v)) best = s;
        return best;
    }

    private static final class Step extends AbstractSliderButton {
        private final double[] ladder;
        private final String key;
        private final java.util.function.DoubleConsumer onChange;

        Step(int x, int y, int width, double[] ladder, double start, String key, java.util.function.DoubleConsumer onChange) {
            super(x, y, width, 20, Component.empty(), indexOf(ladder, start) / (double) (ladder.length - 1));
            this.ladder = ladder;
            this.key = key;
            this.onChange = onChange;
            updateMessage();
        }

        private static int indexOf(double[] ladder, double v) {
            int best = 0;
            for (int i = 0; i < ladder.length; i++) if (Math.abs(ladder[i] - v) < Math.abs(ladder[best] - v)) best = i;
            return best;
        }

        private double current() {
            return ladder[(int) Math.round(value * (ladder.length - 1))];
        }

        @Override
        protected void updateMessage() {
            double v = current();
            String shown = key.endsWith("size") ? String.format(Locale.ROOT, "%.2fx", v) : String.format(Locale.ROOT, "%+.1f", v);
            setMessage(Component.translatable(key, shown));
        }

        @Override
        protected void applyValue() {
            onChange.accept(current());
            moved();
        }
    }
}
