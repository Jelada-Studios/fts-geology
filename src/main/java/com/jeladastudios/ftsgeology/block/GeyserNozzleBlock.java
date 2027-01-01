// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.eruption.GeyserClass;
import com.jeladastudios.ftsgeology.eruption.GeyserClock;
import com.jeladastudios.ftsgeology.eruption.SteamScald;
import com.jeladastudios.ftsgeology.eruption.VentPlug;
import com.jeladastudios.ftsgeology.util.Loaded;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A small geyser's sinter cone, a block or three high: its mound at the foot, its throat, and its lip with the vent in it
 * at the top. One block with a part, as pointed dripstone is; the part follows what is stacked on it.
 *
 * <h2>Why it costs the server nothing</h2>
 * It has no block entity, no random tick and no scheduled tick. When it plays and what it plays is a clock every client
 * reads from the game time and the lip position (see {@code ClientGeysers}). The server reads the same clock only
 * on contact or when looking under a player for a water column. A turbine or well finds no usable reservoir here.
 *
 * <p>The one exception is a plugged lip: when something is set over the vent, the lip asks for a tick, and keeps
 * asking every two seconds while it stays covered, until its clock comes round to preplay, water or steam; then the plug is thrown out
 * ({@link VentPlug}). An open lip asks for nothing.</p>
 */
@Mod.EventBusSubscriber(modid = GeysersMod.MODID)
public class GeyserNozzleBlock extends Block {

    /** Which piece of the cone this is. */
    public enum Part implements StringRepresentable {
        MOUND("mound"), THROAT("throat"), LIP("lip");

        private final String name;

        Part(String name) {
            this.name = name;
        }

        @Override
        public String getSerializedName() {
            return name;
        }
    }

    public static final EnumProperty<Part> PART = EnumProperty.create("part", Part.class);

    private static final VoxelShape THROAT_SHAPE = Block.box(2, 0, 2, 14, 16, 14);
    private static final VoxelShape LIP_SHAPE = Shapes.or(Block.box(3, 0, 3, 13, 2, 13),
            Block.box(3, 2, 3, 13, 10, 6), Block.box(3, 2, 10, 13, 10, 13),
            Block.box(3, 2, 6, 6, 10, 10), Block.box(10, 2, 6, 13, 10, 10));

    public GeyserNozzleBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(PART, Part.LIP));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(PART)) {
            case MOUND -> Shapes.block();
            case THROAT -> THROAT_SHAPE;
            case LIP -> LIP_SHAPE;
        };
    }

    /** The part a nozzle block takes from what stands over and under it. */
    public static Part partFor(boolean nozzleAbove, boolean nozzleBelow) {
        if (!nozzleAbove) return Part.LIP;
        return nozzleBelow ? Part.THROAT : Part.MOUND;
    }

    private Part partAt(LevelAccessor level, BlockPos pos) {
        return partFor(level.getBlockState(pos.above()).is(this), level.getBlockState(pos.below()).is(this));
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        return defaultBlockState().setValue(PART,
                partFor(level.getBlockState(pos.above()).is(this), level.getBlockState(pos.below()).is(this)));
    }

    @Override
    public BlockState updateShape(BlockState state, Direction dir, BlockState other, LevelAccessor level, BlockPos pos,
                                  BlockPos otherPos) {
        if (dir.getAxis() != Direction.Axis.Y) return state;
        return state.setValue(PART, partAt(level, pos));
    }

    /** What the client does with a lip it sees (ClientGeysers); nothing on a server. */
    public static volatile java.util.function.BiConsumer<Level, BlockPos> lipSeen = (level, pos) -> {};

    /** Puts a lip it has not met yet among the ones its client plays, as a player placing one would want. */
    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (state.getValue(PART) == Part.LIP) lipSeen.accept(level, pos);
    }

    @Override
    public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
        super.stepOn(level, pos, state, entity);
        scaldAtLip(level, pos, state, entity);
    }

    @Override
    public void entityInside(BlockState state, Level level, BlockPos pos, Entity entity) {
        super.entityInside(state, level, pos, entity);
        scaldAtLip(level, pos, state, entity);
    }

    private void scaldAtLip(Level level, BlockPos pos, BlockState state, Entity entity) {
        if (!(level instanceof ServerLevel server) || state.getValue(PART) != Part.LIP
                || !(entity instanceof LivingEntity living) || level.getGameTime() % 10L != 0L
                || !SteamScald.enabled() || !SteamScald.canHurt(living)
                || !level.getBlockState(pos.above()).isAir()) return;
        int cls = sizeClass(level, pos, this);
        int phase = GeyserClock.at(pos.asLong(), cls, level.getGameTime())[0];
        float damage = switch (phase) {
            case GeyserClock.WATER -> cls == GeyserClass.SMALL ? 1.5f : 2.0f;
            case GeyserClock.STEAM -> 0.75f;
            default -> 0;
        };
        SteamScald.hurt(server, living, damage);
    }

    private static int sizeClass(Level level, BlockPos lip, Block nozzle) {
        BlockState under = level.getBlockState(lip.below());
        return under.is(nozzle) && under.getValue(PART) == Part.THROAT ? GeyserClass.MEDIUM : GeyserClass.SMALL;
    }

    /** Players above a lip may be in its water column. Contact at lip height is handled by the block. */
    @SubscribeEvent
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || !SteamScald.enabled() || !SteamScald.canHurt(player)) return;
        ServerLevel level = player.serverLevel();
        long now = level.getGameTime();
        if (now % 10L != 0L) return;
        BlockPos feet = player.blockPosition();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        float damage = 0;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int x = feet.getX() + dx, z = feet.getZ() + dz;
                if (!Loaded.at(level, x, z)) continue;
                for (int dy = 1; dy <= 16 && feet.getY() - dy >= level.getMinBuildHeight(); dy++) {
                    cursor.set(x, feet.getY() - dy, z);
                    BlockState state = level.getBlockState(cursor);
                    if (state.isAir()) continue;
                    if (state.getBlock() instanceof GeyserNozzleBlock && state.getValue(PART) == Part.LIP) {
                        long key = cursor.asLong();
                        int cls = sizeClass(level, cursor, state.getBlock());
                        if (GeyserClock.at(key, cls, now)[0] == GeyserClock.WATER) {
                            double h = player.getY() - (cursor.getY() + 0.6);
                            damage = Math.max(damage, GeyserClass.columnScald(cls, h, GeyserClock.columnHeight(key, cls)));
                        }
                    }
                    // A solid cap or intervening floor stops the column here.
                    break;
                }
            }
        }
        SteamScald.hurt(level, player, damage);
    }

    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return false;
    }

    /** How often a covered lip looks again for its water, ticks. */
    static final int PLUG_LOOK = 40;

    @Override
    public void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, BlockPos from, boolean moving) {
        super.neighborChanged(state, level, pos, block, from, moving);
        if (level.isClientSide || state.getValue(PART) != Part.LIP || !from.equals(pos.above())) return;
        if (covered(level, pos) && !level.getBlockTicks().hasScheduledTick(pos, this)) level.scheduleTick(pos, this, PLUG_LOOK);
    }

    @Override
    public void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(PART) != Part.LIP || !VentPlug.enabled() || !covered(level, pos)) return;
        BlockPos[] plug = VentPlug.plugOver(level, pos);
        if (plug == null) return;                     // too thick, or nothing a vent can throw: it stays shut
        int cls = sizeClass(level, pos, this);
        double force = com.jeladastudios.ftsgeology.eruption.PlugRules.force(
                GeyserClock.at(pos.asLong(), cls, level.getGameTime())[0]);
        if (force > 0) {
            VentPlug.launch(level, plug, cls, force);
        } else {
            level.scheduleTick(pos, this, PLUG_LOOK);
        }
    }

    /**
     * A gap does not relay neighbour updates down to the lip. Listen to the change itself and look
     * at only the three cells directly below it, in the same already-loaded chunk. This also works
     * for commands and pistons; open lips still have no periodic scan or scheduled tick.
     */
    @SubscribeEvent
    public static void coverChanged(net.minecraftforge.event.level.BlockEvent.NeighborNotifyEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !VentPlug.enabled()
                || !event.getNotifiedSides().contains(Direction.DOWN) || !Loaded.at(level, event.getPos())) return;
        for (int dy = 1; dy <= com.jeladastudios.ftsgeology.eruption.PlugRules.REACH; dy++) {
            BlockPos lip = event.getPos().below(dy);
            BlockState state = level.getBlockState(lip);
            if (state.getBlock() instanceof GeyserNozzleBlock nozzle && state.getValue(PART) == Part.LIP
                    && nozzle.covered(level, lip) && !level.getBlockTicks().hasScheduledTick(lip, nozzle)) {
                level.scheduleTick(lip, nozzle, PLUG_LOOK);
                break;
            }
        }
    }

    /** Something other than more of the cone stands on the lip. */
    private boolean covered(Level level, BlockPos lip) {
        return VentPlug.hasCover(level, lip);
    }
}
