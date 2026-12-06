package com.syaru.ae2craftingoptimizer.integration.storage;

import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Fast views of fastutil 8.5.9 Object2LongOpenHashMap internals (Java 17).
 * Field descriptors, iterator layout and find/getLong equivalence are pinned to the deployed fastutil 8.5.9 JAR.
 * Assumptions:
 * - The integrator verifies exact classfile digests and methods; only shapes are checked here.
 * - MapIterator.last may be package-private, so its visibility is deliberately not constrained.
 * - Maps are exact Object2LongOpenHashMap instances, not subclasses, and are not mutated concurrently.
 * - keys() is a live, read-only-by-contract view. Any mutation may move slots or replace the table.
 * - slot() is only for exact, pure, untagged keys. Exceptions from hashCode/equals propagate unchanged.
 * - slot() also returns -1 when unsupported, and -1 is a valid native miss. Check keys(map) != null first.
 * - A named fastutil module must open its objects package to this module, and this module must read it.
 */
public final class OpenTablePort {
    private static final VarHandle KEY, VALUE, SIZE_N, MASK, LAST;
    private static final MethodHandle FIND;
    private static final Class<?> KEY_ITERATOR;
    private static final boolean AVAILABLE;

    static {
        VarHandle key = null, value = null, n = null, mask = null, last = null;
        MethodHandle find = null;
        Class<?> iterator = null;
        boolean available = false;
        try {
            Class<?> map = Object2LongOpenHashMap.class;
            MethodHandles.Lookup access = MethodHandles.privateLookupIn(map, MethodHandles.lookup());
            key = field(access, map, "key", Object[].class);
            value = field(access, map, "value", long[].class);
            n = field(access, map, "n", int.class);
            mask = field(access, map, "mask", int.class);
            Method method = map.getDeclaredMethod("find", Object.class);
            require(method.getReturnType() == int.class && !Modifier.isStatic(method.getModifiers()));
            find = access.unreflect(method);
            iterator = Class.forName(map.getName() + "$KeyIterator", false, map.getClassLoader());
            Class<?> parent = Class.forName(map.getName() + "$MapIterator", false, map.getClassLoader());
            require(iterator.getSuperclass() == parent && ObjectIterator.class.isAssignableFrom(iterator));
            last = field(MethodHandles.privateLookupIn(parent, MethodHandles.lookup()), parent, "last", int.class);
            available = true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unsupported) {
            // Initialization only: leave the fast path disabled.
        }
        KEY = key; VALUE = value; SIZE_N = n; MASK = mask; LAST = last;
        FIND = find; KEY_ITERATOR = iterator; AVAILABLE = available;
    }

    private OpenTablePort() {}

    public static boolean available() { return AVAILABLE; }

    /** Live key table of length n + 1 (last element is the null-key slot), or null if unsupported. */
    public static Object[] keys(Object2LongOpenHashMap<?> map) {
        if (!supports(map)) return null;
        Object[] keys = (Object[]) KEY.get(map);
        long[] values = (long[]) VALUE.get(map);
        int n = (int) SIZE_N.get(map);
        boolean valid = n > 0 && (n & (n - 1)) == 0 && (int) MASK.get(map) == n - 1;
        return valid && keys.length == n + 1 && values.length == n + 1 ? keys : null;
    }

    /** The complete table shape is checked when the owner opens the visit. */
    public static boolean stillBound(Object2LongOpenHashMap<?> map, Object[] keys) {
        return supports(map) && keys != null && (Object[]) KEY.get(map) == keys;
    }

    /** Native signed result: slot if found, otherwise -(insertionPoint + 1). One native lookup. */
    public static int slot(Object2LongOpenHashMap<?> map, Object key) {
        if (!supports(map)) return -1;
        try {
            return (int) FIND.invokeExact(map, key);
        } catch (Throwable failure) {
            throw OpenTablePort.<RuntimeException>rethrow(failure);
        }
    }

    /** The slot must come from this unchanged map. Never performs a second lookup. */
    public static long number(Object2LongOpenHashMap<?> map, int slot) {
        if (slot < 0) return map.defaultReturnValue();
        if (!supports(map)) throw new IllegalStateException("Unsupported map for slot access");
        return ((long[]) VALUE.get(map))[slot];
    }

    /**
     * Publishes a prepared clone of an empty native map. The owner has proved the native
     * table layout and exclusive server-thread access, and staged all allocations first.
     */
    public static boolean seedEmpty(Object2LongOpenHashMap<?> target, Object2LongOpenHashMap<?> staged) {
        var state = EmptyTable.FIELDS;
        if (state == null || !supports(target) || !supports(staged) || !target.isEmpty()
                || staged.isEmpty() || target.defaultReturnValue() != staged.defaultReturnValue()
                || (boolean) state.nullKey.get(target) || (boolean) state.nullKey.get(staged)
                || (int) state.minimum.get(target) != (int) state.minimum.get(staged)
                || (float) state.loadFactor.get(target) != (float) state.loadFactor.get(staged)
                || keys(target) == null || keys(staged) == null) return false;
        // Keep the native object and its existing entry/key/value views. Nothing runs a
        // callback between the assignments, and the clone has exactly the native insert order.
        KEY.set(target, (Object[]) KEY.get(staged));
        VALUE.set(target, (long[]) VALUE.get(staged));
        SIZE_N.set(target, (int) SIZE_N.get(staged));
        MASK.set(target, (int) MASK.get(staged));
        state.maximum.set(target, (int) state.maximum.get(staged));
        state.size.set(target, staged.size());
        return true;
    }

    private record EmptyTable(VarHandle nullKey, VarHandle minimum, VarHandle loadFactor,
                              VarHandle maximum, VarHandle size) {
        private static final EmptyTable FIELDS = read();

        private static EmptyTable read() {
            try {
                var map = Object2LongOpenHashMap.class;
                var access = MethodHandles.privateLookupIn(map, MethodHandles.lookup());
                return new EmptyTable(field(access, map, "containsNullKey", boolean.class),
                        field(access, map, "minN", int.class), field(access, map, "f", float.class),
                        field(access, map, "maxFill", int.class), field(access, map, "size", int.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
    }

    /** Checks the iterator class only; the caller must ensure its owner is an exact map. */
    public static boolean isNativeIterator(ObjectIterator<?> it) {
        return AVAILABLE && it != null && it.getClass() == KEY_ITERATOR;
    }

    /**
     * Valid only immediately after a successful it.next(), not inside forEachRemaining.
     * Returns -1 if unsupported, unpositioned, or returning a wrapped entry after iterator removal.
     */
    public static int lastSlot(ObjectIterator<?> it) {
        if (!isNativeIterator(it)) return -1;
        int last = (int) LAST.get((Object) it);
        return last >= 0 ? last : -1;
    }

    private static boolean supports(Object2LongOpenHashMap<?> map) {
        return AVAILABLE && map != null && map.getClass() == Object2LongOpenHashMap.class;
    }

    private static VarHandle field(MethodHandles.Lookup access, Class<?> owner, String name, Class<?> type)
            throws ReflectiveOperationException {
        Field field = owner.getDeclaredField(name);
        require(field.getType() == type && !Modifier.isStatic(field.getModifiers()));
        return access.unreflectVarHandle(field);
    }

    private static void require(boolean condition) {
        if (!condition) throw new IllegalStateException("Unexpected fastutil shape");
    }

    @SuppressWarnings("unchecked")
    private static <T extends Throwable> RuntimeException rethrow(Throwable failure) throws T {
        throw (T) failure;
    }
}
