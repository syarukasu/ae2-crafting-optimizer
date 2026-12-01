package com.syaru.ae2craftingoptimizer.integration.storage;

import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import it.unimi.dsi.fastutil.objects.AbstractObject2LongFunction;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;

/** Reads the live arrays after every callback. Never changes the target map's fields or ABI. */
final class ResidentRecordWrite {
    private static final VarHandle KEYS = field(Object2LongOpenHashMap.class, "key", Object[].class);
    private static final VarHandle VALUES = field(Object2LongOpenHashMap.class, "value", long[].class);
    private static final VarHandle SIZE = field(Object2LongOpenHashMap.class, "size", int.class);
    private static final VarHandle CAPACITY = field(Object2LongOpenHashMap.class, "n", int.class);
    private static final VarHandle MASK = field(Object2LongOpenHashMap.class, "mask", int.class);
    private static final VarHandle FILL = field(Object2LongOpenHashMap.class, "maxFill", int.class);
    private static final VarHandle HAS_NULL = field(Object2LongOpenHashMap.class, "containsNullKey", boolean.class);
    private static final VarHandle DEFAULT = field(AbstractObject2LongFunction.class, "defRetValue", long.class);

    private static VarHandle field(Class<?> owner, String name, Class<?> type) {
        try {
            return MethodHandles.privateLookupIn(owner, MethodHandles.lookup()).findVarHandle(owner, name, type);
        } catch (ReflectiveOperationException | RuntimeException unknown) {
            return null;
        }
    }

    static boolean available() {
        return KEYS != null && VALUES != null && SIZE != null && CAPACITY != null && MASK != null
                && FILL != null && HAS_NULL != null && DEFAULT != null;
    }

    static boolean apply(Object2LongOpenHashMap<?> map, Object incoming, int mixed, long projected, boolean wide) {
        Object[] keys = (Object[]) KEYS.get(map);
        long[] values = (long[]) VALUES.get(map);
        int capacity = (int) CAPACITY.get(map), mask = (int) MASK.get(map);
        if (keys == null || values == null || capacity < 2 || keys.length != capacity + 1
                || values.length != keys.length || mask != capacity - 1 || (boolean) HAS_NULL.get(map)
                || (long) DEFAULT.get(map) != 0 || (int) FILL.get(map) < 1) return false;
        int slot = mixed & mask;
        if (keys[slot] == incoming) {
            long old = values[slot];
            long next = wide ? Long.MAX_VALUE : NativeStockCounterAccess.mergePositive(old, projected, false);
            // A caller can toggle dropZeros on the same VariantCounter. Its zero-row removal belongs to AE2.
            if (next == 0) return false;
            if (old != next) values[slot] = next;
            return true;
        }
        if (keys[slot] != null || (int) SIZE.get(map) != 0) return false;
        keys[slot] = incoming;
        if (values[slot] != projected) values[slot] = projected;
        SIZE.set(map, 1);
        return true;
    }

    private ResidentRecordWrite() {}
}
