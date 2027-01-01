// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano.preview;

import com.jeladastudios.ftsgeology.network.CalderaPreviewPacket;
import com.jeladastudios.ftsgeology.network.CurrentFieldPacket;
import com.jeladastudios.ftsgeology.network.ModNetwork;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.PacketDistributor;

import java.util.HashMap;
import java.util.Map;

/**
 * Tells the clients where the running eruption's current goes over the land (CurrentFieldPacket), so the cloud they draw
 * comes to each place as the server burns it: once to everyone in the level when the field is worked out (well before
 * the current runs, CurrentShape), and to whoever comes into the level later. An eruption taken up again after a restart
 * has its field worked out and told again the same way. Whether the current keeps to the ellipse is told too, so a
 * client that held a field of the same eruption's lets it go.
 */
final class CurrentNews {

    /** What was told of a level's scene. */
    private record Told(CalderaPreviewPacket scene, boolean follows, CurrentFieldPacket packet) {}

    private static final Map<ServerLevel, Told> TOLD = new HashMap<>();

    private CurrentNews() {}

    /** Every tick a scene runs: its field asked for, and told once it is there. */
    static void tick(ServerLevel level, CalderaPreviewPacket scene) {
        Told told = TOLD.get(level);
        boolean follows = CalderaAftermath.follows(level, scene);
        if (told != null && told.scene == scene && told.follows == follows) return;
        CurrentShape shape = CurrentShape.of(level, scene);
        if (shape == null) return;
        CurrentFieldPacket packet = CurrentFieldPacket.of(scene.seed(), shape.full, shape.field);
        TOLD.put(level, new Told(scene, follows, packet));
        for (ServerPlayer player : level.players()) send(player, packet);
    }

    /** A player came into the level while a scene runs: its field, if it is worked out yet (else {@link #tick} tells it). */
    static void sync(ServerPlayer player) {
        Told told = TOLD.get(player.serverLevel());
        if (told != null) send(player, told.packet);
    }

    static void forget(ServerLevel level) {
        TOLD.remove(level);
    }

    static void forgetAll() {
        TOLD.clear();
    }

    private static void send(ServerPlayer player, CurrentFieldPacket packet) {
        ModNetwork.CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), packet);
    }
}
