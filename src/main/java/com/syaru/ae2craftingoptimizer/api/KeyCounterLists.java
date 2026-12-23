package com.syaru.ae2craftingoptimizer.api;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;

/**
 * AE2's {@code KeyCounter}, as its table of rows per primary key. Only ACO's private matrix scratch counters can reattach
 * empty buckets. Borrowed inventories are read-only.
 */
public interface KeyCounterLists {
    Reference2ObjectMap<Object, ? extends Iterable<Object2LongMap.Entry<AEKey>>> aco$lists();
}
