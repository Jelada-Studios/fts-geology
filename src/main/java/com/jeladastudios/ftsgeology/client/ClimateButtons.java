package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.worldgen.relief.ClimatePatches;
import com.jeladastudios.ftsgeology.worldgen.relief.ReliefClimate;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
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
    private static double size = ClimatePatches.SIZE_DEFAULT, offset = ClimatePatches.OFFSET_DEFAULT;
    private static WeakReference<CreateWorldScreen> screenSeen = new WeakReference<>(null);

    /** Whether a widget is one of these sliders (for the rivers' button, which lays itself out under the tab's rows). */
    static boolean owns(AbstractWidget w) {
        return w != null && (w == sizeSlider || w == offsetSlider);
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
        }
        sizeSlider = new Step(0, 0, 100, SIZES, size, "fts_geology.climate.size", v -> size = v);
        offsetSlider = new Step(0, 0, 100, OFFSETS, offset, "fts_geology.climate.offset", v -> offset = v);
        sizeSlider.setTooltip(Tooltip.create(Component.translatable("fts_geology.climate.size.tooltip")));
        offsetSlider.setTooltip(Tooltip.create(Component.translatable("fts_geology.climate.offset.tooltip")));
        boolean show = shown(screen);
        sizeSlider.visible = show;
        offsetSlider.visible = show;
        event.addListener(sizeSlider);
        event.addListener(offsetSlider);
    }

    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Pre event) {
        if (sizeSlider == null || !(event.getScreen() instanceof CreateWorldScreen screen) || screenSeen.get() != screen) return;
        boolean show = shown(screen) && place(screen);
        sizeSlider.visible = show;
        offsetSlider.visible = show;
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
        int half = (right - left - 4) / 2;
        sizeSlider.setX(left);
        sizeSlider.setY(y);
        sizeSlider.setWidth(half);
        offsetSlider.setX(left + half + 4);
        offsetSlider.setY(y);
        offsetSlider.setWidth(right - left - half - 4);
        return true;
    }

    private static void moved() {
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
