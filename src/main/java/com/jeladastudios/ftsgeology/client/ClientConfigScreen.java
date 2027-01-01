// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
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
 * thing to try on a machine where the rivers cost frames. The geysers' steam and the eruptions have a page each; the
 * eruptions' page is also opened by a key of its own (unbound until the player gives it one), for the middle of an
 * eruption. Beside their two buttons a World settings button leads to the open world's own earthquake and volcano
 * settings (WorldSettingsScreen); it works inside a singleplayer world only and is greyed out elsewhere, where the
 * server's file holds them. The three share one row, so Done stays where it was and on screen at the smallest scaled
 * height (240).
 */
public final class ClientConfigScreen extends Screen {

    private static final String PREFIX = "screen.fts_geology.client_config.";
    /** The pages: the first the mod list opens, the geysers' steam, the eruptions. */
    private static final int MAIN = 0, GEYSERS = 1, ERUPTIONS = 2;
    private final Screen parent;
    private final int page;

    public ClientConfigScreen(Screen parent) {
        this(parent, MAIN);
    }

    private ClientConfigScreen(Screen parent, int page) {
        super(Component.translatable(page == GEYSERS ? PREFIX + "geysers" : page == ERUPTIONS ? PREFIX + "eruptions"
                : "screen.fts_geology.client_config"));
        this.parent = parent;
        this.page = page;
    }

    /** The eruptions' page on its own: what the key opens. */
    public static ClientConfigScreen eruptions(Screen parent) {
        return new ClientConfigScreen(parent, ERUPTIONS);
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
        if (page == GEYSERS) {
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
        if (page == ERUPTIONS) {
            eruptions(x, y, w, h, gap);
            return;
        }
        toggle(ClientConfig.RIVER_FOAM, "riverFoam", x, y, 152, h);
        // The leaves share the foam's row, so the page keeps its height. With seasons the season decides: greyed out.
        String leafKey = PREFIX + "leafColour";
        CycleButton<ClientConfig.LeafColour> leaves = CycleButton.<ClientConfig.LeafColour>builder(colour ->
                        Component.translatable(leafKey + "." + colour.name().toLowerCase(Locale.ROOT)))
                .withValues(ClientConfig.LeafColour.values())
                .withInitialValue(ClientConfig.LEAF_COLOUR.get())
                .withTooltip(colour -> Tooltip.create(Component.translatable(leafKey + ".tooltip")))
                .create(x + 158, y, 152, h, Component.translatable(leafKey), (button, colour) -> {
                    ClientConfig.LEAF_COLOUR.set(colour);
                    ClientConfig.SPEC.save();
                });
        leaves.active = !com.jeladastudios.ftsgeology.compat.SereneSeasons.active();
        addRenderableWidget(leaves);
        y += gap;
        toggle(ClientConfig.RIVER_FOAM_SHEET, "riverFoamSheet", x, y, 152, h);
        // The valleys' morning fog in the same row, so the page keeps its height.
        String fogKey = PREFIX + "morningFog";
        addRenderableWidget(CycleButton.<ClientConfig.MorningFog>builder(fog ->
                        Component.translatable(fogKey + "." + fog.name().toLowerCase(Locale.ROOT)))
                .withValues(ClientConfig.MorningFog.values())
                .withInitialValue(ClientConfig.MORNING_FOG.get())
                .withTooltip(fog -> Tooltip.create(Component.translatable(fogKey + ".tooltip")))
                .create(x + 158, y, 152, h, Component.translatable(fogKey), (button, fog) -> {
                    ClientConfig.MORNING_FOG.set(fog);
                    ClientConfig.SPEC.save();
                }));
        y += gap;
        // The mist at the falls shares the leaves' and twigs' row.
        toggle(ClientConfig.RIVER_DEBRIS, "riverDebris", x, y, 152, h);
        String mistKey = PREFIX + "waterfallMist";
        addRenderableWidget(CycleButton.<ClientConfig.WaterfallMist>builder(mist ->
                        Component.translatable(mistKey + "." + mist.name().toLowerCase(Locale.ROOT)))
                .withValues(ClientConfig.WaterfallMist.values())
                .withInitialValue(ClientConfig.WATERFALL_MIST.get())
                .withTooltip(mist -> Tooltip.create(Component.translatable(mistKey + ".tooltip")))
                .create(x + 158, y, 152, h, Component.translatable(mistKey), (button, mist) -> {
                    ClientConfig.WATERFALL_MIST.set(mist);
                    ClientConfig.SPEC.save();
                }));
        y += gap + 8;
        // Two to a row, so the page keeps its height: what quakes and eruptions do to the player's screen, the shake and
        // their lines (hazardMessages), then the sky's two.
        slider("screenShake", x, y, 152, (int) Math.round(ClientConfig.SCREEN_SHAKE.get() * 100), 100, "%", v -> {
            ClientConfig.SCREEN_SHAKE.set(v / 100.0);
            ClientConfig.SPEC.save();
        });
        toggle(ClientConfig.HAZARD_MESSAGES, "hazardMessages", x + 158, y, 152, h);
        y += gap;
        toggle(ClientConfig.STORM_CLOUDS, "stormClouds", x, y, 152, h);
        y = toggle(ClientConfig.SHADER_OVERCAST, "shaderOvercast", x + 158, y, 152, h) + gap + 8;
        // The three pages in one row, as the eruption page's ready settings are: a row of its own for the world's
        // settings put Done under the foot of a screen 240 high (it stood at height / 6 + 204).
        addRenderableWidget(Button.builder(Component.translatable(PREFIX + "eruptions"),
                        b -> minecraft.setScreen(new ClientConfigScreen(this, ERUPTIONS)))
                .bounds(x, y, 100, h).build());
        addRenderableWidget(Button.builder(Component.translatable(PREFIX + "geysers"),
                        b -> minecraft.setScreen(new ClientConfigScreen(this, GEYSERS)))
                .bounds(x + 105, y, 100, h).build());
        // The world's own settings (WorldSettingsScreen): only inside a singleplayer world, greyed out elsewhere.
        boolean world = WorldSettingsScreen.available(minecraft);
        Button worldButton = Button.builder(Component.translatable(PREFIX + "world"),
                        b -> minecraft.setScreen(new WorldSettingsScreen(this)))
                .bounds(x + 210, y, 100, h).build();
        worldButton.active = world;
        worldButton.setTooltip(Tooltip.create(Component.translatable(PREFIX + (world ? "world.tooltip"
                : "world.unavailable"))));
        addRenderableWidget(worldButton);
        y += gap + 8;
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 100, Math.max(y, height - 28), 200, h).build());
    }

    /**
     * The eruptions' page: three ready settings in a row over the switches they set, then each switch on its own. A
     * ready setting is only a shorthand: it writes the four values under it and the page is laid out again.
     */
    private void eruptions(int x, int y, int w, int h, int gap) {
        String presetKey = PREFIX + "preset";
        String[] names = {"performance", "balanced", "quality"};
        for (int i = 0; i < names.length; i++) {
            EruptionPreset preset = EruptionPreset.values()[i];
            Button button = Button.builder(Component.translatable(presetKey + "." + names[i]), b -> {
                        ClientConfig.SMALL_ERUPTION_CLOUDS.set(preset.smallClouds);
                        ClientConfig.ERUPTION_CLOUD_QUALITY.set(preset.quality);
                        ClientConfig.ERUPTION_CLOUD_BUDGET.set(preset.budget);
                        ClientConfig.ERUPTION_DETAIL_DISTANCE.set(preset.detail);
                        ClientConfig.ERUPTION_PRECURSOR.set(preset.precursor);
                        ClientConfig.SPEC.save();
                        rebuildWidgets();
                    })
                    .bounds(x + i * 105, y, 100, h).build();
            button.setTooltip(Tooltip.create(Component.translatable(presetKey + ".tooltip")));
            addRenderableWidget(button);
        }
        y += gap + 8;
        // The cloud and what rises before a great eruption side by side: a row more put Done under the foot of a
        // screen 240 high.
        int half = (w - 4) / 2;
        toggle(ClientConfig.ERUPTION_CLOUDS, "eruptionClouds", x, y, half, h);
        y = toggle(ClientConfig.ERUPTION_PRECURSOR, "eruptionPrecursor", x + w - half, y, half, h) + gap;
        // The small eruptions' look and the steam where lava meets water share a row too (round 395).
        String smallKey = PREFIX + "smallEruptions";
        addRenderableWidget(CycleButton.<Boolean>builder(cloud ->
                        Component.translatable(smallKey + (cloud ? ".cloud" : ".particles")))
                .withValues(Boolean.FALSE, Boolean.TRUE)
                .withInitialValue(ClientConfig.SMALL_ERUPTION_CLOUDS.get())
                .withTooltip(cloud -> Tooltip.create(Component.translatable(smallKey + ".tooltip")))
                .create(x, y, half, h, Component.translatable(smallKey), (button, cloud) -> {
                    ClientConfig.SMALL_ERUPTION_CLOUDS.set(cloud);
                    ClientConfig.SPEC.save();
                }));
        String steamKey = PREFIX + "lavaSteam";
        addRenderableWidget(CycleButton.<ClientConfig.LavaSteam>builder(steam ->
                        Component.translatable(steamKey + "." + steam.name().toLowerCase(Locale.ROOT)))
                .withValues(ClientConfig.LavaSteam.values())
                .withInitialValue(ClientConfig.LAVA_STEAM.get())
                .withTooltip(steam -> Tooltip.create(Component.translatable(steamKey + ".tooltip")))
                .create(x + w - half, y, half, h, Component.translatable(steamKey), (button, steam) -> {
                    ClientConfig.LAVA_STEAM.set(steam);
                    ClientConfig.SPEC.save();
                }));
        y += gap;
        String qualityKey = PREFIX + "eruptionCloudQuality";
        addRenderableWidget(CycleButton.<ClientConfig.CloudQuality>builder(quality ->
                        Component.translatable(qualityKey + "." + quality.name().toLowerCase(Locale.ROOT)))
                .withValues(ClientConfig.CloudQuality.values())
                .withInitialValue(ClientConfig.ERUPTION_CLOUD_QUALITY.get())
                .withTooltip(quality -> Tooltip.create(Component.translatable(qualityKey + ".tooltip")))
                .create(x, y, half, h, Component.translatable(qualityKey), (button, quality) -> {
                    ClientConfig.ERUPTION_CLOUD_QUALITY.set(quality);
                    ClientConfig.SPEC.save();
                }));
        // The evenings after a great one, in the same row.
        toggle(ClientConfig.RED_SUNSETS, "redSunsets", x + w - half, y, half, h);
        y += gap;
        slider("eruptionCloudBudget", x, y, w, ClientConfig.ERUPTION_CLOUD_BUDGET.get(), 20, " ms", v -> {
            ClientConfig.ERUPTION_CLOUD_BUDGET.set(v);
            ClientConfig.SPEC.save();
        });
        y += gap;
        // A share of the usual distance, 25% to 200%: the slider's own zero is never reached.
        slider("eruptionDetailDistance", x, y, w, (int) Math.round(ClientConfig.ERUPTION_DETAIL_DISTANCE.get() * 100), 25, 200, "%", v -> {
            ClientConfig.ERUPTION_DETAIL_DISTANCE.set(EruptionPreset.detail(v));
            ClientConfig.SPEC.save();
        });
        y += gap + 8;
        addRenderableWidget(Button.builder(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 100, Math.max(y, height - 28), 200, h).build());
    }

    private void slider(String key, int x, int y, int w, int initial, int maximum, String suffix, IntConsumer change) {
        slider(key, x, y, w, initial, 0, maximum, suffix, change);
    }

    /** A slider from 0 to {@code maximum} that stops at {@code minimum}: dragged under it, it goes back to the least. */
    private void slider(String key, int x, int y, int w, int initial, int minimum, int maximum, String suffix, IntConsumer change) {
        AbstractSliderButton button = new AbstractSliderButton(x, y, w, 20,
                Component.translatable(PREFIX + key, initial + suffix), initial / (double) maximum) {
            @Override
            protected void updateMessage() {
                setMessage(Component.translatable(PREFIX + key, Math.round(value * maximum) + suffix));
            }

            @Override
            protected void applyValue() {
                value = Math.max(value, minimum / (double) maximum);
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
        if (page == GEYSERS) ClientConfig.SPEC.save();
        if (minecraft != null) minecraft.setScreen(parent);
    }
}
