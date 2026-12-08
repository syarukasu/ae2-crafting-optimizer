package com.syaru.ae2craftingoptimizer.runtime;

/**
 * Server-wide count of crafting CPUs and v3 jobs waiting for each key id of {@link KeyIndex#GLOBAL}
 * (M2), held in one v3 core {@link com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask}. A clear bit
 * proves that no tracked CPU or v3 job of any grid waits for the key; grids with CPUs that cannot be
 * described by exact keys keep their own special-waiter count ({@link GridWaiting}).
 */
public final class WaitingBitMask {
    private static final com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask SHARED =
            new com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask();

    private WaitingBitMask() {
    }

    /** The shared mask, also used by every v3 job. */
    static com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask shared() {
        return SHARED;
    }

    /** One more CPU waits for {@code id}. */
    public static void retain(int id) {
        SHARED.registerWait(id);
    }

    /** One CPU stopped waiting for {@code id}. */
    public static void release(int id) {
        SHARED.unregisterWait(id);
    }

    /** Whether any tracked CPU waits for {@code id}; ids that were never indexed are never waited for. */
    public static boolean isWaited(int id) {
        return SHARED.isWaited(id);
    }

    /** CPUs waiting for {@code id} (fixtures and diagnostics). */
    public static int refCount(int id) {
        return SHARED.refCount(id);
    }
}
