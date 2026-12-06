package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.VarHandle;

/** Only for the previously certified, exact AE2 stock open map. No table is retained by a plan. */
final class FixedItemHashPositions {
    static final int ABSENT = -1, UNAVAILABLE = -2;
    private record Fields(VarHandle keys, VarHandle values, VarHandle mask, VarHandle nullKey) {}
    private static final Fields FIELDS = fields();
    private static final MethodHandle REMOVE_ENTRY = removal();
    private FixedItemHashPositions() {}

    private static Fields fields() {
        try {
            if (!NativeStockCounterAccess.hasPinnedOpenHashTable()) return null;
            var type = Object2LongOpenHashMap.class;
            var lookup = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
            return new Fields(lookup.findVarHandle(type, "key", Object[].class),
                    lookup.findVarHandle(type, "value", long[].class), lookup.findVarHandle(type,"mask",int.class),
                    lookup.findVarHandle(type,"containsNullKey",boolean.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) { return null; }
    }

    private static MethodHandle removal() {
        if (FIELDS == null) return null;
        try {
            var type = Object2LongOpenHashMap.class;
            return MethodHandles.privateLookupIn(type, MethodHandles.lookup())
                    .findVirtual(type, "removeEntry", MethodType.methodType(long.class, int.class))
                    .asType(MethodType.methodType(void.class, type, int.class));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            return null;
        }
    }

    /** Use fastutil's own shifting, shrink and iterator semantics after a proven physical lookup. */
    static boolean removeResolved(Object2LongOpenHashMap<?> table, int slot) {
        if (REMOVE_ENTRY == null) return false;
        try {
            REMOVE_ENTRY.invokeExact(table, slot);
            return true;
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    static Object[] keys(Object table) {
        return FIELDS == null || (boolean) FIELDS.nullKey.get(table) ? null : (Object[]) FIELDS.keys.get(table);
    }

    static int find(Object table, Object[] keys, int previous, AEKey representative, AEKey requested) {
        if (keys == null) return UNAVAILABLE;
        int mask = (int) FIELDS.mask.get(table);
        if (mask < 0 || (long)mask + 2 != keys.length) return UNAVAILABLE;
        if (representative != null && previous >= 0 && previous <= mask && keys[previous] == representative) return previous;
        int slot = HashCommon.mix(requested.hashCode()) & mask;
        for (int tested = 0; tested <= mask; tested++) {
            Object present = keys[slot];
            if (present == null) return ABSENT;
            if (requested.equals(present)) return slot;
            slot = (slot + 1) & mask;
        }
        return UNAVAILABLE;
    }

    static long read(Object2LongOpenHashMap<?> table, AEKey actual, int hint) {
        if (hint >= 0 && FIELDS != null) {
            Object[] keys = (Object[]) FIELDS.keys.get(table);
            if (hint < keys.length - 1 && keys[hint] == actual) {
                return ((long[]) FIELDS.values.get(table))[hint];
            }
        }
        return table.getOrDefault(actual, 0L);
    }

    static long[] valuesAt(Object2LongOpenHashMap<?> table, Object[] observedKeys, Object actual, int position) {
        if (FIELDS == null || observedKeys == null || position < 0 || position >= observedKeys.length - 1
                || observedKeys[position] != actual || FIELDS.keys.get(table) != observedKeys) return null;
        var values = (long[]) FIELDS.values.get(table);
        return values.length == observedKeys.length ? values : null;
    }

    /** No structural write or foreign equality callback. Exhaustion goes to native remove. */
    static long takePartial(Object2LongOpenHashMap<?> table, AEKey actual, int hint, long unit, long maximum) {
        return take(table, actual, hint, unit, maximum, null);
    }

    /** Completes a certified read even when exhaustion requires the native structural removal. */
    static long take(Object2LongOpenHashMap<?> table, AEKey actual, int hint, long unit, long maximum, KeyCounter stock) {
        if (unit <= 0 || maximum <= 0 || table.defaultReturnValue() != 0)
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        Object[] keys = keys(table);
        if (keys == null) return NativeCraftingExtractionAccess.NOT_HANDLED;
        int mask = (int) FIELDS.mask.get(table);
        if (mask < 0 || (long) mask + 2 != keys.length) return NativeCraftingExtractionAccess.NOT_HANDLED;
        int slot = hint >= 0 && hint <= mask && keys[hint] == actual
                ? hint : HashCommon.mix(actual.hashCode()) & mask;
        if (keys[slot] != actual) return NativeCraftingExtractionAccess.NOT_HANDLED;
        long[] values = (long[]) FIELDS.values.get(table);
        if (values.length != keys.length) return NativeCraftingExtractionAccess.NOT_HANDLED;
        long stored = values[slot];
        if (stored < 0) return NativeCraftingExtractionAccess.NOT_HANDLED;
        long copies = Math.min(maximum, stored / unit);
        if (copies == 0) return stock == null ? NativeCraftingExtractionAccess.NOT_HANDLED : 0;
        long extracted = copies * unit;
        if (extracted == stored) {
            if (stock == null) return NativeCraftingExtractionAccess.NOT_HANDLED;
            stock.remove(actual);
        } else {
            values[slot] = stored - extracted;
        }
        return copies;
    }

}
