package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import it.unimi.dsi.fastutil.objects.Object2LongAVLTreeMap;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Set;

/** Reads quantity from the native fuzzy index when the requested row is its only live representative. */
final class NativeSortedCraftingRows {
    private static final String GROUP = "appeng.api.stacks.VariantCounter$FuzzyVariantMap";
    private static final String RECORDS = "appeng.api.stacks.AEKey2LongMap$AVLTreeMap";
    private static final String COMPARATOR = "appeng.api.stacks.FuzzySearch$KeyComparator";

    private NativeSortedCraftingRows() {}

    static long quantity(Object group, AEKey key) {
        if (key.getClass() != AEItemKey.class || !group.getClass().getName().equals(GROUP)) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        var access = Physical.ACCESS;
        if (access == null || group.getClass() != access.group()
                || !(access.table().get(group) instanceof Object2LongAVLTreeMap<?> rows)
                || rows.getClass() != access.records()) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        var comparator = rows.comparator();
        if (comparator == null || comparator.getClass() != access.comparator()) {
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        }
        return soleAmount(rows, key);
    }

    static long soleAmount(Object2LongAVLTreeMap<?> rows, Object key) {
        if (rows.size() != 1 || rows.firstKey() != key) return NativeCraftingExtractionAccess.NOT_HANDLED;
        // Neither the default-value case nor comparator-only aliases are used. The key was
        // returned by native candidate selection, and its removal still goes through KeyCounter.
        return rows.getLong(key);
    }

    private record Access(Class<?> group, Class<?> records, Class<?> comparator, VarHandle table) {}

    private static final class Physical {
        private static final Access ACCESS = verify();

        private static Access verify() {
            if (!NativeStockCounterAccess.hasPinnedSortedTable()
                    || !pinned(GROUP, "1ee879353f147e3b344cd949010d1f8f1f920fc9dec56b1d677ef9ee58aed7dd")
                    || !pinned(RECORDS, "5eb4485575c56f6ef8fc6c8efcfd986fd96899e262e0a3626401828399264300")
                    || !pinned(COMPARATOR, "ab735592b0fa98bed65e3c4cab6ea16a25ae46046e6a1679115a081376bc5eac")) {
                return null;
            }
            try {
                var loader = KeyCounter.class.getClassLoader();
                var group = Class.forName(GROUP, false, loader);
                var records = Class.forName(RECORDS, false, loader);
                if (records.getSuperclass() != Object2LongAVLTreeMap.class) return null;
                var comparator = Class.forName(COMPARATOR, false, loader);
                var table = MethodHandles.privateLookupIn(group, MethodHandles.lookup()).findVarHandle(group, "records", records);
                return new Access(group, records, comparator, table);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }

        private static boolean pinned(String type, String hash) {
            return OptionalAddonMixinContracts.matchesClass("ae2", type.replace('.', '/') + ".class", hash)
                    && ScopedTransformOwners.matchesPhysical(type, Set.of(), Set.of());
        }
    }
}
