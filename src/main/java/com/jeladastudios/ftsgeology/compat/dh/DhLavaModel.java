// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.block.MoltenLavaBlock;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBlockModelOverrideEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBlockStateWrapperCreatedEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.Method;

/**
 * Keeps the mod's open lava the colour of lava in Distant Horizons 3.5. That version draws the nearest far land with
 * the blocks' own models, and takes any block that holds a fluid without being a plain liquid block for one standing in
 * water: the lava's body was drawn in the water's colour. Told through its API that open lava has no model, it draws the
 * lava as it draws the game's own, a plain body in the lava's colour. Versions before that have neither the models nor
 * the event, and are left alone. The crusts hold no fluid and keep their models.
 */
final class DhLavaModel {

    private DhLavaModel() {}

    /** Called once at setup, with Distant Horizons installed. Does nothing on a version without block models. */
    static void bind() {
        Method allow;
        try {
            Class.forName("com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBlockModelOverrideEvent",
                    false, DhLavaModel.class.getClassLoader());
            allow = DhApiBlockStateWrapperCreatedEvent.EventParam.class.getMethod("setAllowApiModelOverride", boolean.class);
        } catch (ReflectiveOperationException | LinkageError e) {
            return;
        }
        Hooks.bind(allow);
        GeysersMod.LOGGER.info("Distant Horizons: open lava is drawn without a block model");
    }

    private static boolean openLava(IDhApiBlockStateWrapper wrapper) {
        return wrapper.getWrappedMcObject() instanceof BlockState s && s.getBlock() instanceof MoltenLavaBlock
                && !s.getFluidState().isEmpty();
    }

    /** Separate so that the event is only named once it is known to be there. */
    private static final class Hooks {
        static void bind(Method allow) {
            // Distant Horizons asks for a block's model only when the block was marked for it as it was first met.
            DhApi.events.bind(DhApiBlockStateWrapperCreatedEvent.class, new DhApiBlockStateWrapperCreatedEvent() {
                @Override
                public void blockStateWrapperCreated(DhApiEventParam<EventParam> event) {
                    if (!openLava(event.value.getBlockStateWrapper())) return;
                    try {
                        allow.invoke(event.value, true);
                    } catch (ReflectiveOperationException e) {
                        GeysersMod.LOGGER.debug("Distant Horizons did not take the lava's mark", e);
                    }
                }
            });
            DhApi.events.bind(DhApiBlockModelOverrideEvent.class, new DhApiBlockModelOverrideEvent() {
                @Override
                public void onBlockModelOverridden(DhApiEventParam<EventParam> event) {
                    if (openLava(event.value.getBlockStateWrapper())) event.value.clearQuads();
                }
            });
        }
    }
}
