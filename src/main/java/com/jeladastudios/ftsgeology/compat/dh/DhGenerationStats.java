// FT's Geology (c) Jelada Studios. Source-available, see LICENSE. No AI may be used to change or republish this code.
package com.jeladastudios.ftsgeology.compat.dh;

import com.jeladastudios.ftsgeology.GeysersMod;
import com.jeladastudios.ftsgeology.config.GeyserConfig;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/** Optional work timings follow only DH workers; ordinary terrain readers are not counted. */
public final class DhGenerationStats {
    public enum Metric { RAM, DISK, COMPUTED, WAITED, COMPARED, COMPUTE_NS, READ_NS, WRITE_NS, COMPRESS_NS, MAP_NS, FILL_NS }
    private static final ThreadLocal<DhGenerationStats> CURRENT = new ThreadLocal<>();
    private final LongAdder[] values = counters(Metric.values().length), details = counters(13);
    private final LongAdder done = new LongAdder(), cancelled = new LongAdder(), failed = new LongAdder();
    private final LongAdder columns = new LongAdder(), area = new LongAdder(), latency = new LongAdder();
    private final long opened = System.nanoTime();
    private final AtomicLong nextLog = new AtomicLong(opened + 30_000_000_000L);

    private static LongAdder[] counters(int count) {
        LongAdder[] out = new LongAdder[count];
        for (int i = 0; i < count; i++) out[i] = new LongAdder();
        return out;
    }
    static boolean enabled() { return GeyserConfig.DH_STATS.get(); }
    static void enter(DhGenerationStats stats) { CURRENT.set(stats); }
    static void leave() { CURRENT.remove(); }
    public static long start() { return CURRENT.get() == null ? 0 : System.nanoTime(); }
    public static void add(Metric metric, long value) {
        DhGenerationStats stats = CURRENT.get();
        if (stats != null) stats.values[metric.ordinal()].add(value);
    }
    public static void elapsed(Metric metric, long start) {
        if (start != 0) add(metric, System.nanoTime() - start);
    }
    static long coveredArea(long columns, int detail) { return columns * (1L << (detail * 2)); }
    void requested(int detail) { details[Math.max(0, Math.min(12, detail))].increment(); }
    void finished(String level, int detail, long count, long began, boolean wasCancelled, Throwable error) {
        if (wasCancelled) cancelled.increment();
        else if (error != null) failed.increment();
        else { done.increment(); columns.add(count); area.add(coveredArea(count, detail)); }
        latency.add(System.nanoTime() - began);
        long now = System.nanoTime(), due = nextLog.get();
        if (now < due || !nextLog.compareAndSet(due, now + 30_000_000_000L)) return;
        StringBuilder mix = new StringBuilder();
        for (int i = 0; i < details.length; i++) if (details[i].sum() > 0) mix.append(i).append(':').append(details[i].sum()).append(' ');
        GeysersMod.LOGGER.info("DH stats {} (generator lifetime, wall {} ms): detail {}; done {} cancelled {} failed {}; columns {} area {} block^2 (overlaps included); RAM {} disk {} computed {} waited {} compared {}; overlapping summed ms compute {} read {} write {} compression {} map {} fill {}; summed submission-to-callback latency ms {} (not throughput)",
                level, (now - opened) / 1_000_000, mix, done.sum(), cancelled.sum(), failed.sum(), columns.sum(), area.sum(),
                value(Metric.RAM), value(Metric.DISK), value(Metric.COMPUTED), value(Metric.WAITED), value(Metric.COMPARED),
                ms(Metric.COMPUTE_NS), ms(Metric.READ_NS), ms(Metric.WRITE_NS), ms(Metric.COMPRESS_NS), ms(Metric.MAP_NS), ms(Metric.FILL_NS), latency.sum() / 1_000_000);
    }
    private long value(Metric metric) { return values[metric.ordinal()].sum(); }
    private long ms(Metric metric) { return value(metric) / 1_000_000; }
}
