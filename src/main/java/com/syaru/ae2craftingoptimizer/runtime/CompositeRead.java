package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

/** Each occurrence remembers its own last successful read. Mutable partitions are always re-evaluated. */
final class CompositeRead {
    private final CompositeSnapshot source;
    private final FilterView filter;
    private long revision;
    private long settings;
    private boolean current;

    private CompositeRead(CompositeSnapshot source, FilterView filter) {
        this.source = source;
        this.filter = filter;
    }

    static CompositeRead bind(CompositeRead last, CompositeSnapshot source, FilterView filter) {
        if (last != null && source == last.source && filter == last.filter) {
            return last;
        }
        return new CompositeRead(source, filter);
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
