package com.syaru.ae2craftingoptimizer.runtime.waiting;

import it.unimi.dsi.fastutil.objects.ReferenceArrayList;

/**
 * What one crafting service is bringing to its CPUs right now, after its v3 jobs were offered it. A job counts
 * an awaited final output as delivered although it takes none of it (the rest goes on to ME storage), so the
 * logic that shows the job must not offer it the same arrival again. Calls nest: a CPU that takes an arrival may
 * make the service insert another key. Server thread only.
 *
 * @param <K> the key type
 */
public final class OfferedArrivals<K> {
    private final ReferenceArrayList<K> keys = new ReferenceArrayList<>();
    private final GridWaiting.NestedSkip rest = new GridWaiting.NestedSkip();
    private long tick = Long.MIN_VALUE;

    /** The skip that the call for the rest of an arrival hands to its own head: the jobs were just offered it. */
    public GridWaiting.NestedSkip rest() {
        return rest;
    }

    /** The service goes on to its CPUs with {@code key}; what a call of an earlier tick left behind is dropped. */
    public void enter(K key, long now) {
        if (tick != now) {
            keys.clear();
            tick = now;
        }
        keys.push(key);
    }

    /** The CPUs were visited. */
    public void leave() {
        if (!keys.isEmpty()) {
            keys.pop();
        }
    }

    /** Whether the arrival that the CPUs are being offered now is {@code key}. */
    public boolean holds(K key, long now) {
        return tick == now && !keys.isEmpty() && keys.top().equals(key);
    }
}
