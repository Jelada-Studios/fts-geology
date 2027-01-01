// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.client;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.network.ClientReportPacket;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import com.jeladastudios.ftsgeology.network.ReportPacket;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * This game's side of the server's report (ServerReport): while the server keeps one (ReportPacket.wanted) and an
 * eruption is drawn, a minute of how it drew it (frames a second, the clouds' GPU time, particles, render distance,
 * the shader pack, Distant Horizons) sent to the server (ClientReportPacket); and a report asked for with
 * {@code /geology report}, its parts put together and saved in {@code <game folder>/fts_geology_reports/}, a link to it
 * in the chat.
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID, value = Dist.CLIENT)
public final class ClientReport {
    private ClientReport() {}

    /** Whether the server keeps a report: told as this game joins. */
    private static boolean wanted;

    /** The figures gathered while an eruption is drawn, a sample a second. */
    private static int seconds, fpsLow = Integer.MAX_VALUE, particles;
    private static double fpsSum, cloudMs;
    private static boolean caldera, plinian, small;
    private static int tick;

    /** The report being put together: its id, its parts so far. */
    private static int reportId = -1;
    private static String[] parts;
    private static int got;

    public static void receive(ReportPacket p) {
        if (p.total() == 0) {
            wanted = "1".equals(p.text());
            return;
        }
        if (p.total() > ReportPacket.MAX_PARTS || p.index() < 0 || p.index() >= p.total()) return;
        if (p.id() != reportId || parts == null || parts.length != p.total()) {
            reportId = p.id();
            parts = new String[p.total()];
            got = 0;
        }
        if (parts[p.index()] == null) got++;
        parts[p.index()] = p.text();
        if (got == parts.length) save();
    }

    private static void save() {
        StringBuilder sb = new StringBuilder();
        for (String s : parts) sb.append(s);
        parts = null;
        reportId = -1;
        Minecraft mc = Minecraft.getInstance();
        try {
            Path dir = FMLPaths.GAMEDIR.get().resolve("fts_geology_reports");
            Files.createDirectories(dir);
            Path file = dir.resolve("report-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + ".txt");
            Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
            // Made here, not by the server: a link to open a file is the game's own to give.
            Component link = Component.literal(file.getFileName().toString()).withStyle(Style.EMPTY
                    .withColor(ChatFormatting.AQUA).withUnderlined(true)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_FILE, file.toAbsolutePath().toString())));
            if (mc.player != null) mc.player.displayClientMessage(
                    Component.translatable("message.fts_geology.report.saved", link), false);
        } catch (IOException e) {
            if (mc.player != null) mc.player.displayClientMessage(
                    Component.translatable("message.fts_geology.report.failed", e.toString()).withStyle(ChatFormatting.RED), false);
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        wanted = false;
        parts = null;
        reportId = -1;
        clear();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !wanted) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || ++tick % 20 != 0) return;
        var scene = ClientCalderaPreview.scene();
        boolean drawn = scene != null || ClientEruptions.anyErupting();
        if (drawn) {
            int fps = mc.getFps();
            seconds++;
            fpsSum += fps;
            fpsLow = Math.min(fpsLow, fps);
            if (scene != null) cloudMs = Math.max(cloudMs, CloudBudget.lastMs());
            particles = Math.max(particles, count(mc.particleEngine.countParticles()));
            if (scene != null) {
                if (scene.kind() == com.jeladastudios.ftsgeology.volcano.preview.EruptionProfile.Kind.PLINIAN) plinian = true;
                else caldera = true;
            }
            if (ClientEruptions.anyErupting()) small = true;
        }
        // A minute of it, or what there was when it ended (ten seconds at least).
        if (seconds >= 60 || (!drawn && seconds >= 10)) send(mc);
        else if (!drawn) clear();
    }

    /** The particle count the game gives as text (F3's "P:"), 0 if it is not a number. */
    private static int count(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static void send(Minecraft mc) {
        StringBuilder what = new StringBuilder();
        if (caldera) what.append("caldera ");
        if (plinian) what.append("plinian ");
        if (small) what.append("small");
        ModNetwork.CHANNEL.sendToServer(new ClientReportPacket(seconds, (float) (fpsSum / seconds), fpsLow,
                (float) cloudMs, particles, mc.options.getEffectiveRenderDistance(), what.toString().trim(), shader(), dh()));
        clear();
    }

    private static void clear() {
        seconds = 0;
        fpsSum = 0;
        fpsLow = Integer.MAX_VALUE;
        cloudMs = 0;
        particles = 0;
        caldera = plinian = small = false;
    }

    /** The shader pack in use (Oculus or Iris, by reflection), "none" without one. */
    private static String shader() {
        if (!ShaderWater.packInUse()) return "none";
        for (String root : new String[]{"net.irisshaders.iris", "net.coderbot.iris"}) {
            try {
                Object name = Class.forName(root + ".Iris").getMethod("getCurrentPackName").invoke(null);
                if (name != null) return name.toString();
            } catch (ReflectiveOperationException | LinkageError | RuntimeException ignored) {
                // The other root, or a build without it.
            }
        }
        return "on";
    }

    private static String dh() {
        if (!net.minecraftforge.fml.ModList.get().isLoaded("distanthorizons")) return "none";
        try {
            return ShaderWater.packInUse() ? com.jeladastudios.ftsgeology.compat.dh.OculusDhDepth.state()
                    : com.jeladastudios.ftsgeology.compat.dh.DhDepth.state();
        } catch (Throwable t) {
            return "installed";
        }
    }
}
