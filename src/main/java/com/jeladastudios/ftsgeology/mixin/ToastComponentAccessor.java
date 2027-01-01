// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.mixin;

import net.minecraft.client.gui.components.toasts.ToastComponent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.BitSet;

/** Which of the toasts' slots down the screen's top right are taken now, for the live panel to start under them. */
@Mixin(ToastComponent.class)
public interface ToastComponentAccessor {

    @Accessor("occupiedSlots")
    BitSet fts_geology$occupiedSlots();
}
