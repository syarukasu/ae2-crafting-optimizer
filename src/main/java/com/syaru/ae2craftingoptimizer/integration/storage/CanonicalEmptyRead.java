package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Reuses one canonical EMPTY result of a read, on the thread that constructed this object.
 *
 * Caller contract (generic code cannot enforce it):
 * - emptyNow is a side-effect-free, COMPLETE proof that nativeRead would, right now,
 *   produce empty contents with no side effects. It inspects live state.
 * - emptyView is pure, and false for any non-empty, disposed or otherwise unusable view.
 * - Every accepted V is read-only, interchangeable across sources, holds no reference
 *   to its source, callbacks or mutable source state, and stays valid if returned again
 *   (disposal by a consumer is a no-op, or makes emptyView false).
 * - V is consumed privately, on the owner thread, and never exposed to arbitrary code.
 */
public final class CanonicalEmptyRead<V> {
    private final Thread owner = Thread.currentThread();
    private V canonical;
    private boolean active;
    private boolean reentered;

    public <S> V read(S source, Predicate<S> emptyNow,
                      Function<S, V> nativeRead, Predicate<V> emptyView) {
        // Foreign thread: touch no mutable state.
        if (Thread.currentThread() != owner) {
            return nativeRead.apply(source);
        }
        // Nested call: bypass, and poison the outer attempt.
        if (active) {
            reentered = true;
            canonical = null;
            return nativeRead.apply(source);
        }

        active = true;
        reentered = false;
        try {
            // Fresh proof for THIS source on THIS call; no source history is consulted.
            boolean empty = emptyNow.test(source);
            if (!empty || reentered) {
                return nativeRead.apply(source);
            }

            V cached = canonical;
            if (cached != null) {
                boolean stillEmpty = emptyView.test(cached);
                if (stillEmpty && !reentered) {
                    return cached;
                }
                canonical = null;
            }

            // The only native read on this path. Nothing below replays it.
            V result = nativeRead.apply(source);
            if (!reentered
                    && result != null
                    && emptyView.test(result)
                    && !reentered
                    && emptyNow.test(source)
                    && !reentered) {
                canonical = result;
            }
            return result;
        } finally {
            active = false;
        }
    }
}
