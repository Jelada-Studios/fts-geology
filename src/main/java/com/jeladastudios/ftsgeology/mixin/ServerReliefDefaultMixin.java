// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import com.jeladastudios.ftsgeology.worldgen.relief.ReliefDefault;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Slice;

/**
 * A new dedicated server's world is FT's Geology (Relief): the default of server.properties' {@code level-type}, used
 * only where the file has none yet (its first start), is the relief world's; see {@link ReliefDefault}. Not required:
 * should another mod change the line, the server starts on vanilla's default as before.
 *
 * <p>A hosting panel writes the file before the server first starts, vanilla's own {@code minecraft:normal} in it, and a
 * server left on its default came up in the tall world. So the default as written counts as no choice while the world
 * is still to be made ({@link ReliefDefault#levelTypeFor}): a world already made keeps its own type, and a type named
 * outright (the tall world's, a flat one) is kept.</p>
 */
@Mixin(DedicatedServerProperties.class)
public abstract class ServerReliefDefaultMixin {

    @Shadow @Final public String levelName;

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

    @ModifyArg(method = "<init>",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/server/dedicated/DedicatedServerProperties$WorldDimensionData;<init>(Lcom/google/gson/JsonObject;Ljava/lang/String;)V"),
            index = 1,
            require = 0)
    private String fts_geology$reliefOverDefault(String written) {
        return ReliefDefault.levelTypeFor(written, levelName == null ? "world" : levelName);
    }
}
