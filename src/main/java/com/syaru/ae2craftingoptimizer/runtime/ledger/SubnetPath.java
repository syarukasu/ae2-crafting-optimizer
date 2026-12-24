package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.MEInventoryHandler;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

/** Resolves the read-only listing path of a subnet and tracks its AE2 handler settings. */
final class SubnetPath {
    private final MEStorage mount;
    private FilterView filter;
    private long version;
    private Read cached;
    private boolean found;
    private boolean readable;

    SubnetPath(MEStorage mount) {
        this.mount = mount;
    }

    LedgerHost.Mounts find(boolean capture) {
        found = false;
        readable = true;
        LedgerHost.Mounts result = find(mount, null, CellBinding.MAX_UNWRAP_DEPTH, capture);
        if (!found) {
            cached = null;
        }
        return result;
    }

    Read cached() {
        return cached;
    }

    private LedgerHost.Mounts find(MEStorage current, FilterView seen, int remaining, boolean capture) {
        if (current instanceof LedgerHost.Mounts table) {
            return accept(table, seen, capture);
        }
        if (current == null || remaining == 0) {
            return null;
        }
        if (current instanceof CompositeSnapshot.View view) {
            readExternal(view, seen);
            return null;
        }
        return descend(current, seen, remaining, capture);
    }

    private LedgerHost.Mounts descend(MEStorage current, FilterView seen, int remaining, boolean capture) {
        if (filtered(current)) {
            return throughFilter(current, seen, remaining, capture);
        }
        if (current instanceof FilterView plain && !plain.aco$canWatchListing()) {
            readable = false;
        }
        MEStorage next = CellBinding.step(current);
        return next == current ? null : find(next, seen, remaining - 1, capture);
    }

    /** A busy handler or an AE2 cache needing a rebuild must run its ordinary listing. */
    private void readExternal(CompositeSnapshot.View view, FilterView seen) {
        if (!readable || !view.aco$canReadCache() || !usable(seen)) {
            return;
        }
        CompositeSnapshot snapshot = view.aco$cache();
        if (snapshot.published() != null) {
            cached = Read.bind(cached, snapshot, seen);
            found = true;
        }
    }

    private LedgerHost.Mounts throughFilter(MEStorage current, FilterView seen, int remaining, boolean capture) {
        if (seen != null || !(current instanceof DelegateView delegates)) {
            return null;
        }
        MEStorage next = delegates.aco$delegate();
        return next == current ? null : find(next, (FilterView) current, remaining - 1, capture);
    }
    private static boolean filtered(MEStorage storage) {
        return storage instanceof MEInventoryHandler && storage instanceof FilterView view && view.aco$filtersListing();
    }

    private LedgerHost.Mounts accept(LedgerHost.Mounts table, FilterView seen, boolean capture) {
        if (!watchable(table, seen)) {
            return null;
        }
        long seenVersion = seen == null ? 0 : seen.aco$listingVersion();
        if (capture) {
            filter = seen;
            version = seenVersion;
        }
        return filter == seen && version == seenVersion ? table : null;
    }

    private static boolean watchable(LedgerHost.Mounts table, FilterView seen) {
        return !table.aco$mountsInUse() && !ForeignMixins.ledgerVetoed(table.getClass()) && usable(seen);
    }
    private static boolean usable(FilterView seen) {
        return seen == null || seen.aco$canWatchListing() && !ForeignMixins.ledgerVetoed(seen.getClass())
                && !ForeignMixins.ledgerVetoed(MEInventoryHandler.class);
    }

    boolean allows(AEKey key) {
        return filter == null || filter.aco$allowsListedKey(key);
    }

    void clear() {
        filter = null;
        version = 0;
        cached = null;
    }

    /** Each occurrence remembers its own last successful read. Mutable partitions are always re-evaluated. */
    static final class Read {
        private final CompositeSnapshot source;
        private final FilterView filter;
        private long revision;
        private long settings;
        private boolean current;

        private Read(CompositeSnapshot source, FilterView filter) {
            this.source = source;
            this.filter = filter;
        }

        static Read bind(Read last, CompositeSnapshot source, FilterView filter) {
            if (last != null && source == last.source && filter == last.filter) {
                return last;
            }
            return new Read(source, filter);
        }

        void refresh(Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals, boolean resync) {
            long version = filter == null ? 0 : filter.aco$listingVersion();
            if (!resync && unchanged(version)) {
                return;
            }
            current = false;
            ListingDelta.refresh(source.published(), rows, totals, filter);
            revision = source.revision();
            settings = version;
            current = filter == null || filter.aco$fixedPartition();
        }

        private boolean unchanged(long version) {
            return current && source.revision() == revision && version == settings;
        }
    }
}
