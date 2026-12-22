package com.syaru.ae2craftingoptimizer.unified;

import com.mojang.logging.LogUtils;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;
import org.slf4j.Logger;

/**
 * A log of failures thinned per key: the first failure of a key is written, then at most one per {@link #interval}
 * with how many of the same key were left out since. The keys remembered are bounded ({@link #MAX_KEYS}, the least
 * recently failed forgotten first), so a stream of distinct failures never grows the log's memory.
 */
final class FailureLog {
    /** The most keys remembered at once. */
    static final int MAX_KEYS = 256;
    private static final Logger LOG = LogUtils.getLogger();
    private static final long MINUTE = 60_000_000_000L;
    private final Map<String, long[]> seen = new LinkedHashMap<>(16, 0.75f, true);
    private final LongSupplier clock;
    private final long interval;
    private final Sink sink;

    /** Where a written line goes. */
    interface Sink {
        void write(boolean warn, String line, Throwable cause);
    }

    FailureLog(LongSupplier clock, long interval, Sink sink) {
        this.clock = clock;
        this.interval = interval;
        this.sink = sink;
    }

    /** The server's log, a minute between two lines of one key. */
    static FailureLog standard() {
        return new FailureLog(System::nanoTime, MINUTE, FailureLog::slf4j);
    }

    private static void slf4j(boolean warn, String line, Throwable cause) {
        if (!warn) {
            LOG.debug(line);
        } else if (cause == null) {
            LOG.warn(line);
        } else {
            LOG.warn(line + " (" + cause + ')');
        }
    }

    /** A warning of {@code key}, written unless one of the same key was written less than an interval ago. */
    void warn(String key, String line, Throwable cause) {
        write(true, key, line, cause);
    }

    /** A debug line of {@code key}, thinned the same way. */
    void debug(String key, String line) {
        write(false, key, line, null);
    }

    private synchronized void write(boolean warn, String key, String line, Throwable cause) {
        long now = clock.getAsLong();
        long[] state = seen.get(key);
        if (state != null && now - state[0] < interval) {
            state[1]++;
            return;
        }
        long left = state == null ? 0 : state[1];
        seen.put(key, new long[] {now, 0});
        trim();
        sink.write(warn, left == 0 ? line : line + " (" + left + " more of the same since the last line)", cause);
    }

    private void trim() {
        while (seen.size() > MAX_KEYS) {
            seen.remove(seen.keySet().iterator().next());
        }
    }

    /** How many keys are remembered. */
    synchronized int size() {
        return seen.size();
    }
}
