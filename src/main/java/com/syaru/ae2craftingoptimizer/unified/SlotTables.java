package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;

/**
 * A CPU's items outside its job: {@code leftovers} the network could not take back yet (retried every
 * tick; the CPU stays busy until they are stored), and {@code owed}, the part of the job's initial
 * extraction beyond what is taken at submit, drawn from the network as the job uses it.
 */
public final class SlotTables {
    private final BigCountTable leftovers = new BigCountTable();
    private final BigCountTable owed = new BigCountTable();

    public BigCountTable leftovers() {
        return leftovers;
    }

    public BigCountTable owed() {
        return owed;
    }

    boolean isEmpty() {
        return leftovers.nonZeroCount() == 0 && owed.nonZeroCount() == 0;
    }
}
