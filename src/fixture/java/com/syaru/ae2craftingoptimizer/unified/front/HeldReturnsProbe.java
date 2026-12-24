package com.syaru.ae2craftingoptimizer.unified.front;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;

/** Fixture access to a front keeping an ended job's unstored items in its CPU logic ({@link StandardFront}). */
public final class HeldReturnsProbe {
    private HeldReturnsProbe() {
    }

    public static void keep(FrontLogic logic, BigCountTable leftovers) {
        new StandardFront(logic, null).keepUnstored(leftovers);
    }
}
