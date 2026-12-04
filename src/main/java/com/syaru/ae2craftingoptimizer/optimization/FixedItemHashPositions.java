package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExtractionAccess;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/** Only for the previously certified, exact AE2 stock open map. No table is retained by a plan. */
final class FixedItemHashPositions {
    static final int ABSENT = -1, UNAVAILABLE = -2;
    private record Fields(VarHandle keys, VarHandle values, VarHandle mask, VarHandle nullKey) {}
    private static final Fields FIELDS = fields();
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

    static long read(Object2LongOpenHashMap<?> table, Object[] keys, AEKey actual, int hint) {
        if (hint >= 0 && keys != null && FIELDS != null) {
            if (hint < keys.length - 1 && keys[hint] == actual) {
                return ((long[]) FIELDS.values.get(table))[hint];
            }
        }
        return table.getOrDefault(actual, 0L);
    }

    /** No structural write or foreign equality callback. Exhaustion goes to native remove. */
    static long takePartial(Object2LongOpenHashMap<?> table, Object actual, int hint, long unit, long maximum) {
        if (unit <= 0 || maximum <= 0 || table.defaultReturnValue() != 0)
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        Object[] keys = keys(table);
        if (keys == null) return NativeCraftingExtractionAccess.NOT_HANDLED;
        int mask = (int) FIELDS.mask.get(table);
        if (mask < 0 || (long) mask + 2 != keys.length) return NativeCraftingExtractionAccess.NOT_HANDLED;
        int slot = hint >= 0 && hint <= mask && keys[hint] == actual
                ? hint : HashCommon.mix(actual.hashCode()) & mask;
        if (keys[slot] != actual) return NativeCraftingExtractionAccess.NOT_HANDLED;
        return takePartialValue(table, keys.length, slot, unit, maximum);
    }

    /** Reuse a validated slot after checking that the owner still exposes the same live table. */
    static long takePartial(Object2LongOpenHashMap<?> table, Object[] observedKeys, Object actual, int pos,
            long unit, long maximum) {
        if (unit <= 0 || maximum <= 0 || table.defaultReturnValue() != 0)
            return NativeCraftingExtractionAccess.NOT_HANDLED;
        if (observedKeys == null || pos < 0 || pos >= observedKeys.length - 1
                || keys(table) != observedKeys || observedKeys[pos] != actual) {
            return takePartial(table, actual, pos, unit, maximum);
        }
        return takePartialValue(table, observedKeys.length, pos, unit, maximum);
    }

    private static long takePartialValue(Object2LongOpenHashMap<?> table, int keyCount, int slot, long unit,
            long maximum) {
        long[] values = (long[]) FIELDS.values.get(table);
        if (values.length != keyCount) return NativeCraftingExtractionAccess.NOT_HANDLED;
        long stored = values[slot];
        if (stored <= 0) return NativeCraftingExtractionAccess.NOT_HANDLED;
        long copies = Math.min(maximum, stored / unit);
        long extracted = copies * unit;
        if (copies == 0 || extracted == stored) return NativeCraftingExtractionAccess.NOT_HANDLED;
        values[slot] = stored - extracted;
        return copies;
    }

}
