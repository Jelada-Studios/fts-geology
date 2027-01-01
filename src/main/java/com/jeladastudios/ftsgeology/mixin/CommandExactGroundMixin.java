// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.ServerThreadGround;
import com.mojang.brigadier.ParseResults;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A command reads the relief world's true ground while it runs -- a player's {@code /locate} or {@code /place}, a tool
 * of the mod's -- not the light tiles the server's thread reads otherwise (see {@link ServerThreadGround}). Only while
 * it runs: every command a player types, a command block runs or another command runs from inside it comes through
 * here, and the ground goes back to the light tiles as soon as it returns, so a repeating command block costs the rest
 * of the tick nothing. A command that throws past the method is set right at the next tick's start.
 */
@Mixin(Commands.class)
public abstract class CommandExactGroundMixin {

    @Inject(method = "performCommand", at = @At("HEAD"))
    private void fts_geology$commandStarts(ParseResults<CommandSourceStack> parsed, String command,
                                           CallbackInfoReturnable<Integer> cir) {
        ServerThreadGround.enterCommand();
    }

    @Inject(method = "performCommand", at = @At("RETURN"))
    private void fts_geology$commandDone(ParseResults<CommandSourceStack> parsed, String command,
                                         CallbackInfoReturnable<Integer> cir) {
        ServerThreadGround.exitCommand();
    }
}
