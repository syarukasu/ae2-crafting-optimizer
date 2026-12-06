package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.lang.reflect.Field;
import java.util.*;
import java.util.function.Predicate;

/**
 * Conservative witness for in-place amount refresh of one counter: capture after native clear(),
 * ask after native-order replay and removeEmptySubmaps(). It does NOT prove addition order,
 * callbacks, per-source key identity, reentry, header layout, or that the previously published
 * layout was built at this capacity. The caller owns those, must reject removals that could
 * shrink and regrow a table, and must prove addAll shares or clones no index from a mutable source.
 * Sorted (fuzzy) maps are always declined. Not for replay into another counter.
 */
public final class StableVariantRanks {
    private record Saved(Object group, Object records, int capacity) {}

    private final KeyCounter target;
    private final Predicate<Object> acceptedOpen;
    private final Map<Object, Saved> saved;
    private boolean valid;

    boolean isValid() {
        return valid;
    }

    private StableVariantRanks(KeyCounter target, Predicate<Object> acceptedOpen, int groupCount) {
        this.target = target;
        this.acceptedOpen = acceptedOpen;
        this.saved = new IdentityHashMap<>(groupCount);
    }

    /** Never returns null; a failed capture yields a witness that permits nothing. */
    public static StableVariantRanks capture(KeyCounter target) {
        return capture(target, false);
    }

    /** Native clear retains each variant table's capacity. Single variants have no relative rank. */
    public static StableVariantRanks captureBeforeNativeClear(KeyCounter target) {
        return capture(target, true);
    }

    private static StableVariantRanks capture(KeyCounter target, boolean beforeNativeClear) {
        Predicate<Object> acceptedOpen = value -> value.getClass().getName().equals("appeng.api.stacks.AEKey2LongMap$OpenHashMap")
                && value.getClass().getClassLoader() == KeyCounter.class.getClassLoader();
        try {
            var table = groups(target);
            int groupCount = table == null ? 0 : beforeNativeClear ? Math.min(table.size(), 32) : table.size();
            var result = new StableVariantRanks(target, acceptedOpen, groupCount);
            if (table == null) return result;
            Set<Object> groups = Collections.newSetFromMap(new IdentityHashMap<>(groupCount));
            Set<Object> indexes = Collections.newSetFromMap(new IdentityHashMap<>(groupCount));
            for (Map.Entry<?, ?> entry : table.entrySet()) {
                Object primary = entry.getKey();
                Object group = entry.getValue();
                if (primary == null || group == null) return result;
                Object records = records(group);
                if (records == null) return result;
                boolean nativeOpen = records instanceof Object2LongOpenHashMap<?> && acceptedOpen.test(records);
                if (beforeNativeClear && nativeOpen && ((Object2LongOpenHashMap<?>) records).size() <= 1) continue;
                if (!groups.add(group) || !indexes.add(records)) return result;
                int capacity = -1;
                if (nativeOpen && (beforeNativeClear || ((Object2LongOpenHashMap<?>) records).isEmpty())) {
                    var open = (Object2LongOpenHashMap<?>) records;
                    capacity = (Integer) field("n").get(open);
                }
                if (result.saved.put(primary, new Saved(group, records, capacity)) != null) return result;
            }
            result.valid = true;
            return result;
        } catch (Exception | LinkageError | AssertionError failure) {
            return new StableVariantRanks(target, acceptedOpen, 0);
        }
    }

    boolean permits(KeyCounter same, Object primary) {
        if (!valid || same != target || primary == null) return false;
        try {
            Object group = groups(same).get(primary);
            if (group == null) return false;
            Object records = records(group);
            if (!(records instanceof Object2LongOpenHashMap<?> open) || !acceptedOpen.test(records)) return false;
            int size = open.size();
            if (size <= 1) return size == 1; // A single variant has no internal rank to change.
            Saved before = saved.get(primary);
            if (before == null || before.group != group || before.records != records) return false;
            int capacity = (Integer) field("n").get(open);
            // f is read (same fixed ancestor as n) so the fill limit uses the actual load factor.
            float loadFactor = (Float) field("f").get(open);
            return capacity == before.capacity && size <= HashCommon.maxFill(capacity, loadFactor);
        } catch (Exception | LinkageError | AssertionError failure) {
            return false;
        }
    }

    private static java.util.Map<?, ?> groups(KeyCounter counter) {
        return (Object) counter instanceof FilteredStockMerge.Counter access ? access.aco$storageGroups() : null;
    }

    private static Object records(Object group) {
        Object open = com.syaru.ae2craftingoptimizer.optimization.UnorderedCraftingCandidates.unorderedRecords(group);
        return open == null ? group : open;
    }

    boolean containsFuzzy(KeyCounter counter, Object primary) {
        var map = groups(counter);
        Object group = map == null ? null : map.get(primary);
        return group != null && group.getClass().getName().equals("appeng.api.stacks.VariantCounter$FuzzyVariantMap");
    }

    boolean isSorted(KeyCounter counter, Object primary) {
        if (!valid || counter != target) return false;
        var prior = saved.get(primary);
        if (prior == null || !prior.group().getClass().getName().equals("appeng.api.stacks.VariantCounter$FuzzyVariantMap")) {
            return false;
        }
        var table = groups(counter);
        return table != null && table.get(primary) == prior.group()
                && prior.group().getClass().getClassLoader() == KeyCounter.class.getClassLoader()
                && OrderedStockOwners.confirmedSort();
    }

    private static final Field CAPACITY = resolve("n"), LOAD_FACTOR = resolve("f");
    static int openCapacity(Object2LongOpenHashMap<?> records) {
        try {
            return CAPACITY == null ? -1 : CAPACITY.getInt(records);
        } catch (IllegalAccessException | RuntimeException unavailable) {
            return -1;
        }
    }


    private static Field field(String name) { return name.equals("n") ? CAPACITY : LOAD_FACTOR; }

    private static Field resolve(String name) {
        try {
            Field field = Object2LongOpenHashMap.class.getDeclaredField(name);
            return field.trySetAccessible() ? field : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }
}
