package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;

/**
 * Verifies O(1) waiting bitmask short-circuiting, multi-job ref counting, and special waiter fallback.
 */
public final class WaitingBitMaskFixture {

    private WaitingBitMaskFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("WaitingBitMaskFixture: PASS");
    }

    public static void runAll() {
        final WaitingBitMask mask = new WaitingBitMask();
        FixtureAssert.check(!mask.shouldDispatchToCpus(0), "empty mask blocks key 0");
        FixtureAssert.check(!mask.shouldDispatchToCpus(-1), "absent key blocked");

        mask.registerWait(99);
        mask.registerWait(99);
        FixtureAssert.check(mask.shouldDispatchToCpus(99), "waited key passes");
        FixtureAssert.check(!mask.shouldDispatchToCpus(98), "neighbor key blocked");

        mask.unregisterWait(99);
        FixtureAssert.check(mask.shouldDispatchToCpus(99), "refcount 1 still passes");
        mask.unregisterWait(99);
        FixtureAssert.check(!mask.shouldDispatchToCpus(99), "refcount 0 re-blocks");

        mask.beginSpecialWaiter();
        FixtureAssert.check(mask.shouldDispatchToCpus(500), "special waiter forces pass-through");
        mask.endSpecialWaiter();
        FixtureAssert.check(!mask.shouldDispatchToCpus(500), "special waiter cleared re-blocks");
    }
}
