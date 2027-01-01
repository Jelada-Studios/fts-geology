// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.gas;

import com.jeladastudios.ftsgeology.gas.world.GasManager;
import com.jeladastudios.ftsgeology.mixin.AbstractFurnaceAccessor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlastFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.SmokerBlockEntity;

/**
 * Gas burnt under a furnace, a smoker or a blast furnace: from a lit burner (a gas valve) facing it, or from a gas pipe
 * run straight into it, its own burner, as a gas oven has. While it has something to cook it burns as much fuel as gives
 * the heat a furnace's fire does -- a hundred kilowatts, twice that for the smoker and the blast furnace, which cook
 * twice as fast -- with air from round it, and the fumes leave by its top or a side. No coal goes in, and with nothing to
 * cook no gas is spent. Methane, biogas and hydrogen all do: hydrogen gives less heat a mole, so more of it goes.
 */
public final class GasFurnaces {

    private GasFurnaces() {}

    /** Heat a furnace takes while it cooks, kJ a tick. */
    static final double HEAT = 5.0;

    /** The sides air comes in by and the fumes go out by: the top first, as a flue. */
    private static final Direction[] FLUE = {Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    /** Heat this furnace takes while cooking, kJ a tick. */
    public static double demand(AbstractFurnaceBlockEntity furnace) {
        return furnace instanceof BlastFurnaceBlockEntity || furnace instanceof SmokerBlockEntity ? HEAT * 2 : HEAT;
    }

    /** Whether the furnace has something to cook now: an input its kind of cooking takes, and room for what comes out. */
    public static boolean wantsHeat(Level level, AbstractFurnaceBlockEntity furnace) {
        ItemStack in = furnace.getItem(0);
        if (in.isEmpty()) return false;
        var recipe = ((AbstractFurnaceAccessor) furnace).fts_geology$quickCheck().getRecipeFor(furnace, level);
        if (recipe.isEmpty()) return false;
        AbstractCookingRecipe r = recipe.get();
        ItemStack result = r.assemble(furnace, level.registryAccess());
        if (result.isEmpty()) return false;
        ItemStack out = furnace.getItem(2);
        if (out.isEmpty()) return true;
        if (!ItemStack.isSameItemSameTags(out, result)) return false;
        return out.getCount() + result.getCount() <= Math.min(out.getMaxStackSize(), furnace.getMaxStackSize());
    }

    /** Furnaces already given their heat this tick: two burners on one furnace do not double it. */
    private static final java.util.Map<net.minecraft.core.GlobalPos, Long> FED = new java.util.HashMap<>();

    /** Forgets the furnaces of a world that has closed: the next one's clock may stand anywhere. */
    public static void clear() {
        FED.clear();
    }

    /** Whether this furnace still wants its heat this tick; it is counted as given from here. */
    public static boolean takeTurn(Level level, BlockPos pos) {
        long now = level.getGameTime();
        Long was = FED.put(net.minecraft.core.GlobalPos.of(level.dimension(), pos.immutable()), now);
        if (FED.size() > 256) FED.values().removeIf(t -> t != now);
        return was == null || was != now;
    }

    /** Moles of a stream like this one that give so many kJ burnt; 0 where it holds no fuel. */
    public static double molesFor(GasMix stream, double kj) {
        double total = stream.total();
        if (total <= 1e-9) return 0;
        double perMole = Combustion.heatContent(stream) / total;
        return perMole > 1e-9 ? kj / perMole : 0;
    }

    /**
     * Burns {@code fuel} under the furnace for one tick with air from round it, the fumes let out there; keeps its fire
     * going where enough heat came out. Returns the heat released, kJ, or 0 where it has no air (shut in on every side).
     */
    public static double burn(ServerLevel level, BlockPos pos, AbstractFurnaceBlockEntity furnace, GasMix fuel) {
        GasManager gm = GasManager.get(level);
        BlockPos flue = null;
        double heat = 0;
        boolean live = gm.simulated(pos);
        // Air drawn in by every open side, as a fire draws it, the fumes up the first (the top, as a chimney): one cell's
        // air alone ran short of oxygen in a minute and the fire went by fits.
        for (Direction d : FLUE) {
            BlockPos p = pos.relative(d);
            if (!gm.isLoaded(p) || gm.isGasTight(level.getBlockState(p), p)) continue;
            GasMix air = gm.airFor(p, live);
            if (air == null) continue;
            if (flue == null) flue = p;
            heat += Combustion.burnWithAir(fuel, air, air.total() * 0.25);
            if (live) gm.markDirty(p);
            if (Combustion.fuelMoles(fuel) < 1e-6) break;
        }
        if (flue == null) return 0;
        // Fumes nothing would carry off are left out of a world no one is near to breathe.
        if (!fuel.isEmpty() && live) gm.release(flue, fuel);
        if (heat >= demand(furnace) * 0.5) {
            keepLit(furnace);
            GasFiredFurnaces.mark(level, pos);
        }
        return heat;
    }

    /**
     * The furnace's fire kept going a little longer, its flame drawn full: no fuel item is burnt while it is. Kept a
     * second ahead, not a few ticks: a gas line that missed a tick let the fire run out, and the furnace burnt the coal
     * in its fuel slot -- and with Pollution of the Realms, that coal's smoke came out of a hydrogen furnace.
     */
    private static void keepLit(AbstractFurnaceBlockEntity furnace) {
        AbstractFurnaceAccessor f = (AbstractFurnaceAccessor) furnace;
        // Both or neither: over a piece of coal still burning, the short length alone drew its flame a screen high.
        if (f.fts_geology$litTime() < LIT_AHEAD) {
            f.fts_geology$setLitTime(LIT_AHEAD);
            f.fts_geology$setLitDuration(LIT_AHEAD);
        }
        furnace.setChanged();
        // The furnace shows its fire only where it sees it start, and with the fire kept ahead it never does: shown here.
        // It goes out of itself, as on coal, once the gas stops.
        Level level = furnace.getLevel();
        net.minecraft.world.level.block.state.BlockState state = furnace.getBlockState();
        if (level != null && state.hasProperty(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT)
                && !state.getValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT)) {
            level.setBlock(furnace.getBlockPos(), state.setValue(net.minecraft.world.level.block.AbstractFurnaceBlock.LIT, true), 3);
        }
    }

    /** How far ahead a furnace's fire is kept while gas heats it, ticks. */
    private static final int LIT_AHEAD = 20;
}
