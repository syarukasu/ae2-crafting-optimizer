package com.syaru.ae2craftingoptimizer.optimization;

import com.google.common.base.Function;
import com.google.common.collect.Maps;
import java.util.HashMap;
import java.util.Map;

public final class CompoundTagCopy {
    private static final int JAVA_VERSION = Runtime.version().feature();

    private CompoundTagCopy() {}

    /** Copies native entries in their original traversal order, with one original copy call per value. */
    public static <K, V> HashMap<K, V> copy(Map<K, V> source, Function<? super V, V> copyValue) {
        if (source.getClass() != HashMap.class || (JAVA_VERSION != 17 && JAVA_VERSION != 21 && JAVA_VERSION != 25)) {
            return Maps.newHashMap(Maps.transformValues(source, copyValue));
        }
        int size = source.size();
        if (size == 0) return new HashMap<>();
        // The supported Java 17 build truncates after adding one. Java 21 and 25 round up.
        int capacity = JAVA_VERSION == 17
                ? (int) Math.min((float) size / 0.75f + 1.0f, 1 << 30)
                : (int) Math.min(Math.ceil((double) size / 0.75), 1 << 30);
        HashMap<K, V> result = new HashMap<>(capacity);
        for (var entry : source.entrySet()) result.put(entry.getKey(), copyValue.apply(entry.getValue()));
        return result;
    }
}
