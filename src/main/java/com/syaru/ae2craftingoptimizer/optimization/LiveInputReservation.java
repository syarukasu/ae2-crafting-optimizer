package com.syaru.ae2craftingoptimizer.optimization;

import java.util.Arrays;

/** Amounts reserved in this offer. Each call supplies capacity read from the actual receiver. */
public final class LiveInputReservation<K> {
    private Object[] materials;
    private long[] reserved;

    public LiveInputReservation(int slots) {
        materials = new Object[slots];
        reserved = new long[slots];
    }

    public void ensureSlots(int slots) {
        if (reserved.length < slots) {
            materials = new Object[slots];
            reserved = new long[slots];
        }
    }

    public void clear() {
        Arrays.fill(materials, null);
        Arrays.fill(reserved, 0);
    }

    public long take(int slot, K key, long offered, long liveRoom) {
        Object previous = materials[slot];
        if (previous != null && !previous.equals(key) || liveRoom <= reserved[slot]) return 0;
        long accepted = Math.min(offered, liveRoom - reserved[slot]);
        if (accepted > 0) {
            materials[slot] = key;
            reserved[slot] += accepted;
        }
        return accepted;
    }
}
