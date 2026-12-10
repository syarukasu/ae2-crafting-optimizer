package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.MEInventoryHandler;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import com.syaru.ae2craftingoptimizer.api.MountTable;

/** Resolves the read-only listing path of a subnet and tracks its AE2 handler settings. */
final class SubnetPath {
    private final MEStorage mount;
    private FilterView filter;
    private long version;

    SubnetPath(MEStorage mount) {
        this.mount = mount;
    }

    MountTable find(boolean capture) {
        return find(mount, null, CellBinding.MAX_UNWRAP_DEPTH, capture);
    }

    private MountTable find(MEStorage current, FilterView seen, int remaining, boolean capture) {
        if (current instanceof MountTable table) {
            return accept(table, seen, capture);
        }
        if (current == null || remaining == 0) {
            return null;
        }
        if (filtered(current)) {
            return throughFilter(current, seen, remaining, capture);
        }
        MEStorage next = CellBinding.step(current);
        return next == current ? null : find(next, seen, remaining - 1, capture);
    }

    private MountTable throughFilter(MEStorage current, FilterView seen, int remaining, boolean capture) {
        if (seen != null || !(current instanceof DelegateView delegates)) {
            return null;
        }
        MEStorage next = delegates.aco$delegate();
        return next == current ? null : find(next, (FilterView) current, remaining - 1, capture);
    }
    private static boolean filtered(MEStorage storage) {
        return storage instanceof MEInventoryHandler && storage instanceof FilterView view && view.aco$filtersListing();
    }

    private MountTable accept(MountTable table, FilterView seen, boolean capture) {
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

    private static boolean watchable(MountTable table, FilterView seen) {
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
    }
}
