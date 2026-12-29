package com.jeladastudios.ftsgeology.config;

import com.jeladastudios.ftsgeology.GeysersMod;
import net.minecraftforge.event.server.ServerStartingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/**
 * Test builds only (the release takes this out, see the release list): a test build's settings put into a world's
 * fts_geology.toml once, as the server starts, where the file still holds an older build's default for them, so a
 * server run with the test jar needs no hand editing. A value someone set by hand (anything but that old default) is
 * left as it is. Round 280: large stratovolcanoes' own Plinian eruptions (stratoPlinianChance 0.08, 30 game days
 * between them, none in a world younger than 30 days) and the server report (serverReports).
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class TestSettings {
    private TestSettings() {}

    /** The round whose settings this build puts in. */
    static final int ROUND = 280;

    @SubscribeEvent
    public static void onStarting(ServerStartingEvent event) {
        try {
            if (GeyserConfig.TEST_SETTINGS_ROUND.get() >= ROUND) return;
            StringBuilder told = new StringBuilder();
            told.append(put(GeyserConfig.STRATO_PLINIAN_CHANCE, 0.0, 0.08));
            told.append(put(GeyserConfig.STRATO_PLINIAN_GAP_DAYS, 3.0, 30.0));
            told.append(put(GeyserConfig.STRATO_PLINIAN_MIN_WORLD_DAYS, 0.0, 30.0));
            if (!GeyserConfig.SERVER_REPORTS.get()) {
                GeyserConfig.SERVER_REPORTS.set(true);
                told.append(" serverReports=true");
            }
            GeyserConfig.TEST_SETTINGS_ROUND.set(ROUND);
            GeyserConfig.SPEC.save();
            GeysersMod.LOGGER.info("Test build settings of round {} put into fts_geology.toml:{}", ROUND,
                    told.length() == 0 ? " none needed" : told);
        } catch (IllegalStateException e) {
            GeysersMod.LOGGER.debug("Test build settings not put in: {}", e.toString());
        }
    }

    /** A value set to {@code to} if it still holds the old default {@code was}; what was changed, for the log. */
    private static String put(net.minecraftforge.common.ForgeConfigSpec.DoubleValue value, double was, double to) {
        double now = value.get();
        double next = settled(now, was, to);
        if (next == now) return "";
        value.set(next);
        return " " + String.join(".", value.getPath()) + "=" + next;
    }

    /** What a value becomes: {@code to} where it is still the old default {@code was}, else what it is. */
    static double settled(double now, double was, double to) {
        return now == was ? to : now;
    }
}
