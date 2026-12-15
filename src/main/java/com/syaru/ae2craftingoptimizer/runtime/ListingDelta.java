package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import com.syaru.ae2craftingoptimizer.mixin.KeyCounterAccessor;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;

/**
 * Update the previous rows in place. Every nonzero key in the new listing is present after merge.
 * Only a larger union can contain a disappeared key, even when one key replaced another.
 * Always read the live listing, including the original variant iterator's zero handling.
 */
final class ListingDelta {
    private ListingDelta() {
    }

    static void refresh(KeyCounter listing, Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals) {
        refresh(listing, rows, totals, null);
    }

    static void refresh(KeyCounter listing, Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals, FilterView filter) {
        int live = countAndMerge(listing, rows, totals, filter);
        if (rows.size() != live) {
            removeMissing(listing, rows, totals, filter);
        }
    }

    private static int countAndMerge(Iterable<Object2LongMap.Entry<AEKey>> listing,
            Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals, FilterView filter) {
        if (!(listing instanceof KeyCounterAccessor buckets)) {
            return merge(listing, rows, totals, filter);
        }
        int live = 0;
        for (var bucket : buckets.aco$lists().values()) {
            live += merge(bucket, rows, totals, filter);
        }
        return live;
    }

    private static int merge(Iterable<Object2LongMap.Entry<AEKey>> entries,
            Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals, FilterView filter) {
        int live = 0;
        for (var entry : entries) {
            long now = entry.getLongValue();
            if (now != 0L && allowed(filter, entry.getKey())) {
                AEKey key = entry.getKey();
                long before = rows.put(key, now);
                change(totals, key, before, now);
                live++;
            }
        }
        return live;
    }

    private static void change(LedgerTotals totals, AEKey key, long before, long after) {
        if (before == after) {
            return;
        }
        long difference = after - before;
        if (((after ^ before) & (after ^ difference)) < 0) {
            totals.replace(key, before, after);
        } else {
            totals.add(key, difference);
        }
    }

    private static boolean allowed(FilterView filter, AEKey key) {
        return filter == null || filter.aco$allowsListedKey(key);
    }

    private static void removeMissing(KeyCounter listing, Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals,
            FilterView filter) {
        var iterator = rows.object2LongEntrySet().fastIterator();
        while (iterator.hasNext()) {
            var old = iterator.next();
            if (listing.get(old.getKey()) == 0L || !allowed(filter, old.getKey())) {
                change(totals, old.getKey(), old.getLongValue(), 0L);
                iterator.remove();
            }
        }
    }
}
