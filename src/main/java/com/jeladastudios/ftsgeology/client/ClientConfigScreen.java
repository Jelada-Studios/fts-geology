package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.config.ClientConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.ForgeConfigSpec;

import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * The player's own settings, from the mod list's Config button: the sky and what is drawn on the rivers, each a switch
 * that takes effect at once and is kept in config/fts_geology-client.toml. Turning the river effects off is the first
 * thing to try on a machine where the rivers cost frames.
 */
public final class ClientConfigScreen extends Screen {

    private static final String PREFIX = "screen.fts_geology.client_config.";
    private final Screen parent;
    private final boolean geysers;

    public ClientConfigScreen(Screen parent) {
        this(parent, false);
    }

    private ClientConfigScreen(Screen parent, boolean geysers) {
        super(Component.translatable(geysers ? PREFIX + "geysers" : "screen.fts_geology.client_config"));
        this.parent = parent;
        this.geysers = geysers;
    }

    /** The mod list's Config button opens this screen. Called on the client only. */
    public static void register() {
        net.minecraftforge.fml.ModLoadingContext.get().registerExtensionPoint(
                net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory.class,
                () -> new net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory(
                        (mc, parent) -> new ClientConfigScreen(parent)));
    }

    @Override
    protected void init() {
        int x = width / 2 - 155, y = height / 6 + 12, w = 310, h = 20, gap = 24;
        if (geysers) {
            slider("geyserSteamDensity", x, y, w, (int) Math.round(ClientConfig.GEYSER_STEAM_DENSITY.get() * 100),
                    200, "%", v -> ClientConfig.GEYSER_STEAM_DENSITY.set(v / 100.0));
            slider("geyserSteamMaxParticles", x, y + gap, w, ClientConfig.GEYSER_STEAM_MAX_PARTICLES.get(),
                    1500, "", ClientConfig.GEYSER_STEAM_MAX_PARTICLES::set);
            toggle(ClientConfig.GEYSER_STEAM_SHADER_REDUCTION, "geyserSteamShaderReduction", x, y + gap * 2, w, h);
            slider("geyserSteamWindDrift", x, y + gap * 3, w,
                    (int) Math.round(ClientConfig.GEYSER_STEAM_WIND_DRIFT.get() * 100),
                    200, "%", v -> ClientConfig.GEYSER_STEAM_WIND_DRIFT.set(v / 100.0));
            String modeKey = PREFIX + "geyserSteamShaderMode";
            addRenderableWidget(CycleButton.<ClientConfig.SteamShaderMode>builder(mode ->
                            Component.translatable(modeKey + "." + mode.name().toLowerCase(Locale.ROOT)))
                    .withValues(ClientConfig.SteamShaderMode.values())
                    .withInitialValue(ClientConfig.GEYSER_STEAM_SHADER_MODE.get())
                    .withTooltip(mode -> Tooltip.create(Component.translatable(modeKey + ".tooltip")))
                    .create(x, y + gap * 4, w, h, Component.translatable(modeKey),
                            (button, mode) -> ClientConfig.GEYSER_STEAM_SHADER_MODE.set(mode)));
            addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                    .bounds(width / 2 - 100, Math.max(y + gap * 5, height - 28), 200, h).build());
            return;
        }
        y = toggle(ClientConfig.RIVER_FOAM, "riverFoam", x, y, w, h) + gap;
        y = toggle(ClientConfig.RIVER_FOAM_SHEET, "riverFoamSheet", x, y, w, h) + gap;
        y = toggle(ClientConfig.RIVER_DEBRIS, "riverDebris", x, y, w, h) + gap + 8;
        y = toggle(ClientConfig.STORM_CLOUDS, "stormClouds", x, y, w, h) + gap;
        y = toggle(ClientConfig.SHADER_OVERCAST, "shaderOvercast", x, y, w, h) + gap + 8;
        y = toggle(ClientConfig.ERUPTION_CLOUDS, "eruptionClouds", x, y, w, h) + gap;
        String qualityKey = PREFIX + "eruptionCloudQuality";
        addRenderableWidget(CycleButton.<ClientConfig.CloudQuality>builder(quality ->
                        Component.translatable(qualityKey + "." + quality.name().toLowerCase(Locale.ROOT)))
                .withValues(ClientConfig.CloudQuality.values())
                .withInitialValue(ClientConfig.ERUPTION_CLOUD_QUALITY.get())
                .withTooltip(quality -> Tooltip.create(Component.translatable(qualityKey + ".tooltip")))
                .create(x, y, w, h, Component.translatable(qualityKey), (button, quality) -> {
                    ClientConfig.ERUPTION_CLOUD_QUALITY.set(quality);
                    ClientConfig.SPEC.save();
                }));
        y += gap;
        slider("eruptionCloudBudget", x, y, w, ClientConfig.ERUPTION_CLOUD_BUDGET.get(), 20, " ms", v -> {
            ClientConfig.ERUPTION_CLOUD_BUDGET.set(v);
            ClientConfig.SPEC.save();
        });
        y += gap + 8;
        int bottom = Math.max(y, height - 28);
        addRenderableWidget(Button.builder(Component.translatable(PREFIX + "geysers"),
                        b -> minecraft.setScreen(new ClientConfigScreen(this, true)))
                .bounds(x, bottom, 150, h).build());
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(x + 160, bottom, 150, h).build());
    }

    private void slider(String key, int x, int y, int w, int initial, int maximum, String suffix, IntConsumer change) {
        AbstractSliderButton button = new AbstractSliderButton(x, y, w, 20,
                Component.translatable(PREFIX + key, initial + suffix), initial / (double) maximum) {
            @Override
            protected void updateMessage() {
                setMessage(Component.translatable(PREFIX + key, Math.round(value * maximum) + suffix));
            }

            @Override
            protected void applyValue() {
                change.accept((int) Math.round(value * maximum));
            }
        };
        button.setTooltip(Tooltip.create(Component.translatable(PREFIX + key + ".tooltip")));
        addRenderableWidget(button);
    }

    private int toggle(ForgeConfigSpec.BooleanValue value, String key, int x, int y, int w, int h) {
        CycleButton<Boolean> button = CycleButton.onOffBuilder(value.get())
                .withTooltip(v -> Tooltip.create(Component.translatable("screen.fts_geology.client_config." + key + ".tooltip")))
                .create(x, y, w, h, Component.translatable("screen.fts_geology.client_config." + key),
                        (b, v) -> {
                            value.set(v);
                            ClientConfig.SPEC.save();
                        });
        addRenderableWidget(button);
        return y;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        renderBackground(g);
        g.drawCenteredString(font, title, width / 2, 15, 0xFFFFFF);
        super.render(g, mouseX, mouseY, partial);
    }

    @Override
    public void onClose() {
        if (geysers) ClientConfig.SPEC.save();
        if (minecraft != null) minecraft.setScreen(parent);
    }
}
