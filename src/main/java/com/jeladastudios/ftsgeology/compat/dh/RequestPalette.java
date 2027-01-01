// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/** One worker's palette avoids repeated concurrent cache lookups and retains no pooled DH objects. */
final class RequestPalette<T> {
    private final Map<String, T> values = new HashMap<>();
    private final Function<String, T> resolve;
    RequestPalette(Function<String, T> resolve) { this.resolve = resolve; }
    T get(String id) { return values.computeIfAbsent(id, resolve); }
}
