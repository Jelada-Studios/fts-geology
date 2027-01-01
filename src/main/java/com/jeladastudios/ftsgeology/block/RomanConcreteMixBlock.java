// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.block;

import com.jeladastudios.ftsgeology.config.GeyserConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ConcretePowderBlock;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Roman concrete before it sets: lime burnt from limestone, the volcanic ash of Pozzuoli and rough stones, mixed dry.
 *
 * <p>This is vanilla's concrete powder with one thing added. The Romans' mortar of lime and pozzolana sets by reacting
 * with water, so it sets in the sea and in a river at once -- the rule it inherits: on landing in water, when placed
 * against water, when water comes next to it. Vitruvius has harbour piers poured into the sea, and the piers of
 * Caesarea were. Out of water it also sets on its own, slowly, as lime mortar takes up water and carbon dioxide from
 * the air: in about {@code romanConcreteCureDays} game days on average, wherever it lies -- in the open, under a roof or
 * underground alike, since the air of a cellar is as damp as the air outside.</p>
 *
 * <p>Setting in water is vanilla's code; setting out of it is a random tick, so it costs nothing where no mix lies and
 * goes on only where blocks are ticked, near a player. A mix with nothing under it is left for its fall: it sets where
 * it lands. The {@link ConcretePowderBlock} constructor takes the set block itself, not a supplier, so Roman concrete
 * is registered before the mix.</p>
 */
public class RomanConcreteMixBlock extends ConcretePowderBlock {

    private final BlockState hardened;

    public RomanConcreteMixBlock(Block concrete, Properties props) {
        super(concrete, props);
        this.hardened = concrete.defaultBlockState();
    }

    @Override
    public boolean isRandomlyTicking(BlockState state) {
        return true;
    }

    @Override
    public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        double days;
        try {
            days = GeyserConfig.ROMAN_CONCRETE_CURE_DAYS.get();
        } catch (IllegalStateException e) {
            return;                                   // config not loaded yet
        }
        int speed = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        if (random.nextDouble() >= BuildingMaterials.cureChance(days, speed)) return;
        if (FallingBlock.isFree(level.getBlockState(pos.below()))) return;   // about to fall: let it land first
        level.setBlock(pos, hardened, Block.UPDATE_ALL);
    }
}
