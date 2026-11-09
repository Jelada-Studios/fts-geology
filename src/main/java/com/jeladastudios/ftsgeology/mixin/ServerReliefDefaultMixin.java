package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.ReliefDefault;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * A new dedicated server's world is FT's Geology (Relief): the default of server.properties' {@code level-type}, used
 * only where the file has none yet (its first start), is the relief world's; see {@link ReliefDefault}. Not required:
 * should another mod change the line, the server starts on vanilla's default as before.
 */
@Mixin(DedicatedServerProperties.class)
public abstract class ServerReliefDefaultMixin {

    @ModifyArg(method = "<init>",
            slice = @Slice(from = @At(value = "CONSTANT", args = "stringValue=level-type")),
            at = @At(value = "INVOKE", ordinal = 0,
                    target = "Lnet/minecraft/server/dedicated/DedicatedServerProperties;get(Ljava/lang/String;Ljava/util/function/Function;Ljava/lang/Object;)Ljava/lang/Object;"),
            index = 2,
            // Never a crash over a default: with no match the server starts as vanilla's would.
            require = 0)
    private Object fts_geology$reliefLevelType(Object vanilla) {
        return vanilla instanceof String s ? ReliefDefault.levelType(s) : vanilla;
    }
}
