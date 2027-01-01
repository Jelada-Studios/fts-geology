// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.volcano;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import java.util.Map;

/**
 * Pompeii's dead: whoever a pyroclastic current kills (a volcano's or the caldera's) is left where they fell as an
 * {@link AshCast} (ashCasts; players too with ashCastsOfPlayers). Killed by the current's own blow, or of anything within
 * a little while of being caught in it or thrown down by the caldera's blast (the burns, the fall), for the current then
 * buries them where they lie. Nothing else makes a cast: not a plain fire, a fall or a bomb far from it.
 *
 * <p>Kept to what a town of the dead needs, not a mob farm's worth: people (players, villagers, traders, named or tamed
 * creatures) at most {@link #PEOPLE} a level in any {@link #WINDOW} ticks, every other creature {@link #OTHERS}, and none
 * where {@link #CROWD} casts already lie within {@link #CROWD_REACH} blocks. The rest die as they would have.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public final class AshCasts {

    private AshCasts() {}

    /** The persistent data key with the game time a body was last caught in a current. */
    private static final String CAUGHT = "fts_geology_surge";
    /** How long after being caught a death by fire still counts as the current's, ticks. */
    static final long LINGER = 300;
    /** The most casts of people, and of other creatures, in a level in {@link #WINDOW} ticks. */
    static final int PEOPLE = 100, OTHERS = 24;
    static final long WINDOW = 1200;
    /** No cast where this many lie within this many blocks already. */
    static final int CROWD = 12;
    static final double CROWD_REACH = 16;

    private static final Map<ServerLevel, long[]> MADE = new java.util.WeakHashMap<>();

    /** A body caught in a current now: if it dies of its burns soon after, it is the current's. */
    public static void caught(LivingEntity e) {
        e.getPersistentData().putLong(CAUGHT, e.level().getGameTime());
    }

    /** Whether a death is the current's: its own blow, or anything soon after it (or the blast) caught them. */
    static boolean byCurrent(boolean currentsBlow, long caughtAt, long now) {
        if (currentsBlow) return true;
        return caughtAt > 0 && now >= caughtAt && now - caughtAt <= LINGER;
    }

    /**
     * Whether a creature some way under the top of its column is under the earth (a cave, a cellar cut in rock),
     * where the current's ash and heat do not reach, as against indoors under a roof, where they do: Pompeii's and
     * Herculaneum's dead lay in their houses. Under the earth (or water) when natural rock, soil or water lies over its head below the
     * top {@code top}, or when the top is far above it; indoors when only what was built lies over it.
     */
    public static boolean underGround(net.minecraft.world.level.Level level, LivingEntity e, int top) {
        int from = net.minecraft.util.Mth.floor(e.getEyeY()) + 1;
        if (top - from > 24) return true;
        net.minecraft.core.BlockPos.MutableBlockPos m = new net.minecraft.core.BlockPos.MutableBlockPos();
        for (int y = from; y < top; y++) {
            net.minecraft.world.level.block.state.BlockState s = level.getBlockState(m.set(e.getBlockX(), y, e.getBlockZ()));
            if (earth(s) || !s.getFluidState().isEmpty()) return true;
        }
        return false;
    }

    /** Natural rock and soil: not what villages are built of (planks, cobble, bricks), nor snow, leaves or ash. */
    private static boolean earth(net.minecraft.world.level.block.state.BlockState s) {
        return s.is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD) || s.is(net.minecraft.tags.BlockTags.DIRT)
                || s.is(com.jeladastudios.ftsgeology.hydrology.SoilBlocks.NATURAL_GROUND)
                || s.is(net.minecraft.tags.BlockTags.SAND) || s.is(net.minecraftforge.common.Tags.Blocks.GRAVEL)
                || s.is(net.minecraft.world.level.block.Blocks.CLAY) || s.is(net.minecraft.world.level.block.Blocks.MUD);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled()) return;
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel level)) return;
        if (!GeyserConfig.ASH_CASTS.get()) return;
        boolean player = dead instanceof Player;
        if (player && (!GeyserConfig.ASH_CASTS_OF_PLAYERS.get() || dead.isSpectator())) return;
        if (dead instanceof ArmorStand || dead instanceof EnderDragon || dead instanceof WitherBoss) return;
        long caught = dead.getPersistentData().getLong(CAUGHT);
        if (!byCurrent(event.getSource().is(PyroclasticFlow.DAMAGE), caught, level.getGameTime())) return;
        // Only on the ground the ash buries: not in a cave or a cellar under it.
        int ground = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                dead.getBlockX(), dead.getBlockZ());
        if (dead.getY() < ground - 4 && underGround(level, dead, ground)) return;
        boolean person = player || dead instanceof net.minecraft.world.entity.npc.AbstractVillager
                || dead.hasCustomName() || dead instanceof net.minecraft.world.entity.TamableAnimal t && t.isTame();
        if (level.getEntitiesOfClass(AshCast.class, dead.getBoundingBox().inflate(CROWD_REACH)).size() >= CROWD) return;
        if (!room(level, person)) return;
        level.addFreshEntity(AshCast.of(level, dead));
        // The body is the cast now: the dying one is not seen to fall beside it. A player's own body is left alone.
        if (!player) dead.setInvisible(true);
    }

    /** Whether a level may have one more cast of a person, or of another creature, now; counted if so. */
    private static boolean room(ServerLevel level, boolean person) {
        long[] w = MADE.computeIfAbsent(level, k -> new long[3]);
        long now = level.getGameTime();
        if (now - w[0] > WINDOW || now < w[0]) {
            w[0] = now;
            w[1] = 0;
            w[2] = 0;
        }
        int i = person ? 1 : 2;
        if (w[i] >= (person ? PEOPLE : OTHERS)) return false;
        w[i]++;
        return true;
    }
}
