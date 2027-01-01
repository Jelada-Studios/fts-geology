// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.seibel.distanthorizons.api.methods.events.abstractEvents;

import com.seibel.distanthorizons.api.interfaces.block.IDhApiBlockStateWrapper;
import com.seibel.distanthorizons.api.methods.events.interfaces.IDhApiEvent;
import com.seibel.distanthorizons.api.methods.events.interfaces.IDhApiEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;

/**
 * The outline of an event of Distant Horizons' API 7.4 (3.5.0), only as much of it as the mod names: the API the mod is
 * compiled against (7.2) does not have it yet. Compiled against and never shipped; in the game this is Distant
 * Horizons' own class.
 */
public abstract class DhApiBlockModelOverrideEvent implements IDhApiEvent<DhApiBlockModelOverrideEvent.EventParam> {

    public abstract void onBlockModelOverridden(DhApiEventParam<EventParam> event);

    @Override
    public final void fireEvent(DhApiEventParam<EventParam> event) {
        onBlockModelOverridden(event);
    }

    public abstract static class EventParam implements IDhApiEventParam {
        public abstract IDhApiBlockStateWrapper getBlockStateWrapper();

        public abstract void clearQuads();
    }
}
