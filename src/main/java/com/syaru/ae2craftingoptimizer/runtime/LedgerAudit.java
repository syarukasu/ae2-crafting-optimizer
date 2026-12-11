package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.LedgerHost;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import it.unimi.dsi.fastutil.objects.Object2LongMap;

/** Diagnostics only ({@code -Daco.diag=true}): checks a ledger against AE2's listing and the independent truth. */
final class LedgerAudit {
    private LedgerAudit() {
    }

    /** Counts the published values that differ from a full AE2 listing and the exact sums that differ from the truth. */
    static void check(LedgerHost host, MountTable table, FlatNetworkLedger ledger) {
        Diag.add(Diag.Counter.LEDGER_RECONCILE_ERRORS, reconcile(host, ledger.totals()));
        Diag.add(Diag.Counter.LEDGER_BIGINT_ERRORS, ledger.totals().mismatches(LedgerTruth.of(table, ledger)));
    }

    /** Compares the cached inventory with a full AE2 listing; returns the mismatching keys. */
    private static long reconcile(LedgerHost host, LedgerTotals totals) {
        KeyCounter fresh = new KeyCounter();
        host.aco$storage().getAvailableStacks(fresh);
        KeyCounter cached = host.aco$cachedStacks();
        long errors = 0;
        for (Object2LongMap.Entry<AEKey> entry : fresh) {
            errors += cached.get(entry.getKey()) == expected(entry, totals) ? 0 : 1;
        }
        for (Object2LongMap.Entry<AEKey> entry : cached) {
            errors += fresh.get(entry.getKey()) == 0 && entry.getLongValue() != 0 ? 1 : 0;
        }
        return errors;
    }

    /** AE2 wraps sums beyond Long.MAX_VALUE; the ledger saturates them, so such rows compare to its total. */
    private static long expected(Object2LongMap.Entry<AEKey> listed, LedgerTotals totals) {
        return listed.getLongValue() < 0 ? totals.published(listed.getKey()) : listed.getLongValue();
    }
}
