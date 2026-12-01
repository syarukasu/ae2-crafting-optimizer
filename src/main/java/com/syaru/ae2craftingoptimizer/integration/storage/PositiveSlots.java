package com.syaru.ae2craftingoptimizer.integration.storage;

import java.util.Arrays;

/**
 * Per-refresh proofs that a slot of the old map's key array was matched by identity with a positive value.
 * A false answer always means: use the native path.
 *
 * Only slot stamps are stored, not keys. The caller must therefore call invalidate() before any callback
 * or other operation that can mutate the bound array, including iterator removal that shifts entries.
 * The caller also guards iterator identity and generation, so an old iterator cannot use a newer refresh.
 *
 * Calls from a foreign thread only set the volatile poison flag. The owner reads that flag without locking.
 * Poison is best effort for calls racing with begin(); this class does not make the maps thread-safe.
 */
public final class PositiveSlots<K> {
    private final Thread owner;
    private volatile boolean poisoned;
    private Object[] bound;
    private int[] stamps = new int[0];
    private int epoch;
    private int count;

    public PositiveSlots() {
        owner = Thread.currentThread();
    }

    public void begin(Object[] keys) {
        if (!owned()) return;
        release();
        poisoned = false;
        if (keys == null) return;
        if (stamps.length < keys.length) stamps = new int[keys.length];
        advance();
        bound = keys;
    }

    /** Call at the first visit of an eligible pure key, after the native lookup has found its slot. */
    public void note(Object[] currentTable, int slot, K currentKey, long value) {
        if (!usable(currentTable) || slot < 0 || slot >= currentTable.length) return;
        boolean marked = stamps[slot] == epoch;
        if (value > 0 && currentKey != null && currentTable[slot] == currentKey) {
            if (!marked) {
                stamps[slot] = epoch;
                count++;
            }
        } else if (marked) {
            stamps[slot] = 0;
            count--;
        }
    }

    public boolean skip(Object[] currentTable, int slot, K oldKey) {
        return usable(currentTable) && slot >= 0 && slot < currentTable.length
                && stamps[slot] == epoch && oldKey != null && currentTable[slot] == oldKey;
    }

    /** Drops existing proofs; later rows may add new ones against the same bound array. */
    public void invalidate() {
        if (!owned() || bound == null) return;
        advance();
        count = 0;
    }

    public void stop() {
        if (owned()) release();
    }

    public void end() {
        if (owned()) release();
    }

    public int provenCount() {
        return active() ? count : 0;
    }

    public boolean hasProof() {
        return active() && count > 0;
    }

    /** nativeSize must be the old map's size, counting only keys held in this array. */
    public boolean coversEveryOldKey(Object[] currentTable, int nativeSize) {
        return usable(currentTable) && count == nativeSize;
    }

    private boolean owned() {
        if (Thread.currentThread() == owner) return true;
        poisoned = true;
        return false;
    }

    private boolean active() {
        if (!owned()) return false;
        if (poisoned) release();
        return bound != null;
    }

    private boolean usable(Object[] currentTable) {
        if (!active()) return false;
        if (currentTable == bound) return true;
        release();
        return false;
    }

    private void release() {
        bound = null;
        count = 0;
    }

    private void advance() {
        if (++epoch == 0) {
            Arrays.fill(stamps, 0);
            epoch = 1;
        }
    }
}
