package com.syaru.ae2craftingoptimizer.v3.mask;

import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import java.util.Arrays;

/**
 * Unified O(1) bitset gate for {@code CraftingService.insertIntoCpus} (M2).
 *
 * <p>Aggregates waited {@code keyId}s across both standard AE2 CPUs and AdvancedAE Quantum Computers.
 * Uses per-key reference counts so multiple concurrent jobs waiting on the same key never clear each
 * other's bit prematurely.
 */
public final class WaitingBitMask {

    private static final int INITIAL_SLOTS = 64;
    private static final int WORD_SHIFT = 6;
    /**
     * The server-wide mask of every tracked CPU and v3 job, over {@code KeyIndex.GLOBAL} ids: a clear bit
     * proves that no tracked CPU or v3 job of any grid waits for the key.
     */
    public static final WaitingBitMask SHARED = new WaitingBitMask();
    /** Of {@link #SHARED}, what CPU logics wait for themselves, for jobs of their own: none of it is a v3 job's. */
    public static final WaitingBitMask LOGICS = new WaitingBitMask();

    private long[] waitingBits;
    private int[] refCounts;
    private int specialWaiters;

    /** Creates an empty waiting mask. */
    public WaitingBitMask() {
        this.waitingBits = new long[1];
        this.refCounts = new int[INITIAL_SLOTS];
        this.specialWaiters = 0;
    }

    /**
     * Registers one waiter on {@code keyId}.
     *
     * @param keyId non-negative dense key ID
     */
    public void registerWait(final int keyId) {
        requireValidId(keyId);
        ensureCapacity(keyId + 1);
        final int next = this.refCounts[keyId] + 1;
        this.refCounts[keyId] = next;
        if (next == 1) {
            this.waitingBits[keyId >>> WORD_SHIFT] |= 1L << (keyId & 63);
        }
    }

    /**
     * Unregisters one waiter on {@code keyId}; clears the bit only when ref-count hits zero.
     *
     * @param keyId non-negative dense key ID
     */
    public void unregisterWait(final int keyId) {
        requireValidId(keyId);
        if (keyId >= this.refCounts.length) {
            return;
        }
        final int current = this.refCounts[keyId];
        if (current <= 0) {
            return;
        }
        final int next = current - 1;
        this.refCounts[keyId] = next;
        if (next == 0) {
            this.waitingBits[keyId >>> WORD_SHIFT] &= ~(1L << (keyId & 63));
        }
    }

    /** Marks a special-path waiter (e.g., ae2lt / Thunderbolt Overload pending) active. */
    public void beginSpecialWaiter() {
        this.specialWaiters++;
    }

    /** Clears one special-path waiter reference. */
    public void endSpecialWaiter() {
        if (this.specialWaiters > 0) {
            this.specialWaiters--;
        }
    }

    /**
     * O(1) hot-path test invoked at the top of {@code insertIntoCpus}.
     *
     * @param keyId dense key ID (or negative if unseen)
     * @return {@code true} if AE2 / unified CPUs should inspect this insertion; {@code false} to skip
     */
    public boolean shouldDispatchToCpus(final int keyId) {
        if (!AcoFlags.ENABLE_WAITING_MASK) {
            return true;
        }
        final boolean special = this.specialWaiters > 0;
        final boolean dispatch = special || isWaited(keyId);
        if (AcoFlags.ENABLE_DIAG) {
            Diag.maskQuery(dispatch, special);
        }
        return dispatch;
    }

    /**
     * Number of waiters registered on {@code keyId}.
     *
     * @param keyId dense key ID
     * @return reference count, 0 for unseen ids
     */
    public int refCount(final int keyId) {
        return keyId >= 0 && keyId < this.refCounts.length ? this.refCounts[keyId] : 0;
    }

    /**
     * Number of active special waiters.
     *
     * @return special waiter count
     */
    public int specialWaiters() {
        return this.specialWaiters;
    }

    /**
     * Returns whether any waiter is currently registered for {@code keyId}.
     *
     * @param keyId dense key ID
     * @return {@code true} if bit is set
     */
    public boolean isWaited(final int keyId) {
        if (keyId < 0 || keyId >= this.refCounts.length) {
            return false;
        }
        return (this.waitingBits[keyId >>> WORD_SHIFT] & (1L << (keyId & 63))) != 0L;
    }

    /** Resets all tracked waits (used on grid teardown or full rebuild). */
    public void clearAll() {
        Arrays.fill(this.waitingBits, 0L);
        Arrays.fill(this.refCounts, 0);
        this.specialWaiters = 0;
    }


    private void ensureCapacity(final int minSlots) {
        if (minSlots <= this.refCounts.length) {
            return;
        }
        int nextCap = this.refCounts.length;
        while (nextCap < minSlots) {
            nextCap <<= 1;
        }
        this.refCounts = Arrays.copyOf(this.refCounts, nextCap);
        this.waitingBits = Arrays.copyOf(this.waitingBits, (nextCap + 63) >>> WORD_SHIFT);
    }

    private static void requireValidId(final int keyId) {
        if (keyId < 0) {
            throw new IllegalArgumentException("keyId must be non-negative: " + keyId);
        }
    }
}
