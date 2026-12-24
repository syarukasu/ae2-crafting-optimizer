package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.InfinityCellView;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;

/** Diagnostics only ({@code -Daco.diag=true}): checks a ledger against AE2's listing and the independent truth. */
final class LedgerAudit {
    private LedgerAudit() {
    }

    /** Counts the published values that differ from a full AE2 listing and the exact sums that differ from the truth. */
    static void check(LedgerHost host, LedgerHost.Mounts table, FlatNetworkLedger ledger) {
        Diag.add(Diag.Counter.LEDGER_RECONCILE_ERRORS, reconcile(host, ledger.totals()));
        Diag.add(Diag.Counter.LEDGER_BIGINT_ERRORS, ledger.totals().mismatches(Truth.of(table, ledger)));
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

    /**
     * Diagnostics only: the exact network sum per key, computed without the ledger's numbers. An infinity
     * cell that its mount lists unchanged contributes its raw BigInteger rows through the cell's own
     * uncached lookup; a storage bus that its ledger serves from another grid's ledger ({@link SubnetFeed})
     * contributes that grid's exact sum, computed the same way from that grid's own mounts and filtered by
     * the listing path; every other mount contributes a fresh listing of its own as 64-bit values.
     *
     * <p>From the ledger it reads only which source a mount has (served from another grid or listed), the
     * same structural question as which mounts are tracked cells; every amount is computed afresh. Storage
     * buses served that way never form a cycle (an edge that closes one is listed), and a chain deeper
     * than {@link PullCascade#MAX_DEPTH} is listed, so the recursion ends.</p>
     */
    private static final class Truth {
        private Truth() {
        }

        static Map<AEKey, BigInteger> of(LedgerHost.Mounts table, FlatNetworkLedger ledger) {
            return of(table, ledger, 0);
        }

        private static Map<AEKey, BigInteger> of(LedgerHost.Mounts table, FlatNetworkLedger ledger, int depth) {
            Map<AEKey, BigInteger> truth = new Object2ObjectOpenHashMap<>();
            for (List<MEStorage> priority : table.aco$mounts().values()) {
                for (MEStorage mount : priority) {
                    add(truth, mount, ledger, depth);
                }
            }
            return truth;
        }

        private static void add(Map<AEKey, BigInteger> truth, MEStorage mount, FlatNetworkLedger ledger, int depth) {
            SubnetFeed feed = ledger.feedOf(mount);
            if (feed != null && feed.armed() && depth < PullCascade.MAX_DEPTH) {
                addFed(truth, feed, depth + 1);
                return;
            }
            TrackedCell cell = CellBinding.trackedCell(mount);
            if (cell instanceof InfinityCellView infinity && !ForeignMixins.ledgerVetoed(cell.getClass())) {
                addRaw(truth, infinity);
            } else {
                addListing(truth, mount);
            }
        }

        /** The exact sum of the grid that {@code feed} reads, as its listing path lets it through. */
        private static void addFed(Map<AEKey, BigInteger> truth, SubnetFeed feed, int depth) {
            Map<AEKey, BigInteger> subnet = of(feed.table(), feed.host().aco$ledger(), depth);
            for (Map.Entry<AEKey, BigInteger> row : subnet.entrySet()) {
                if (row.getValue().signum() != 0 && feed.allows(row.getKey())) {
                    truth.merge(row.getKey(), row.getValue(), BigInteger::add);
                }
            }
        }
        private static void addRaw(Map<AEKey, BigInteger> truth, InfinityCellView cell) {
            for (Map.Entry<AEKey, BigInteger> row : cell.aco$uncachedRows().entrySet()) {
                if (row.getValue().signum() > 0) {
                    truth.merge(row.getKey(), row.getValue(), BigInteger::add);
                }
            }
        }

        private static void addListing(Map<AEKey, BigInteger> truth, MEStorage mount) {
            KeyCounter listing = new KeyCounter();
            mount.getAvailableStacks(listing);
            for (Object2LongMap.Entry<AEKey> row : listing) {
                if (row.getLongValue() != 0) {
                    truth.merge(row.getKey(), BigInteger.valueOf(row.getLongValue()), BigInteger::add);
                }
            }
        }
    }
}
