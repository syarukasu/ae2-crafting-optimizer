package com.syaru.ae2craftingoptimizer.runtime;

import java.util.Arrays;

/**
 * Server-wide count of crafting CPUs waiting for each key id of {@link KeyIndex#GLOBAL}. A clear
 * bit proves that no tracked CPU of any grid waits for the key; grids with CPUs that cannot be
 * described by exact keys keep their own special-waiter count ({@link GridWaiting}).
 */
public final class WaitingBitMask {
    private static int[] refCounts = new int[256];
    private static long[] bits = new long[4];

    private WaitingBitMask() {
    }

    /** One more CPU waits for {@code id}. */
    public static void retain(int id) {
        if (id >= refCounts.length) {
            refCounts = Arrays.copyOf(refCounts, Math.max(id + 1, refCounts.length * 2));
            bits = Arrays.copyOf(bits, (refCounts.length + 63) >>> 6);
        }
        if (refCounts[id]++ == 0) {
            bits[id >>> 6] |= 1L << id;
        }
    }

    /** One CPU stopped waiting for {@code id}. */
    public static void release(int id) {
        if (id < refCounts.length && refCounts[id] > 0 && --refCounts[id] == 0) {
            bits[id >>> 6] &= ~(1L << id);
        }
    }

    /** Whether any tracked CPU waits for {@code id}; ids that were never indexed are never waited for. */
    public static boolean isWaited(int id) {
        return id >= 0 && id < refCounts.length && (bits[id >>> 6] & 1L << id) != 0;
    }

    /** CPUs waiting for {@code id} (fixtures and diagnostics). */
    public static int refCount(int id) {
        return id >= 0 && id < refCounts.length ? refCounts[id] : 0;
    }
}
