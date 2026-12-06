package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.AbstractList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.RandomAccess;
import org.apache.logging.log4j.LogManager;

/** Keys in the pinned fastutil entry order. Counts and callback results are read separately. */
public final class UnorderedCraftingCandidates extends AbstractList<AEKey> implements RandomAccess {
    private static final int MAX_RETAINED_KEYS = 16;

    public interface Access {
        List<AEKey> aco$unorderedCraftingKeys();
        ExactMatch aco$findStoredProcessingKey(AEKey template);
    }

    private final int[] positions;
    private final AEKey[] keys;
    private Map<AEKey, ExactMatch> exactKeys;

    private UnorderedCraftingCandidates(int[] positions, AEKey[] keys) {
        this.positions = positions;
        this.keys = keys;
    }

    private Map<AEKey, ExactMatch> indexExactKeys() {
        Class<?> type = keys[0].getClass();
        if (type != AEItemKey.class && type != AEFluidKey.class) return Map.of();
        for (var key : keys) {
            if (key.getClass() != type || (key instanceof AEFluidKey fluid && fluid.hasTag())) return Map.of();
        }
        Map<AEKey, ExactMatch> indexed = new HashMap<>();
        for (var key : keys) indexed.put(key, new ExactMatch(key));
        return indexed;
    }

    @Override
    public AEKey get(int index) {
        return keys[index];
    }

    @Override
    public int size() {
        return keys.length;
    }

    public record ExactMatch(AEKey key) {
        public static final ExactMatch MISSING = new ExactMatch(null);
    }

    /** Null means the group may have custom matching semantics and needs its ordinary scan. */
    public ExactMatch exactMatch(AEKey template) {
        if (template.getClass() != keys[0].getClass() || (template instanceof AEFluidKey fluid && fluid.hasTag())) {
            return null;
        }
        // Preserve the stored representative, even when the declaration is equal to a different object.
        var indexed = exactKeys;
        if (indexed == null) exactKeys = indexed = indexExactKeys();
        return indexed.isEmpty() ? null : indexed.getOrDefault(template, ExactMatch.MISSING);
    }

    public static UnorderedCraftingCandidates observe(
            UnorderedCraftingCandidates previous, Object[] table, int size) {
        if (size <= 0 || size > MAX_RETAINED_KEYS) return null;
        // With the same cardinality, each original key at its original slot proves the
        // entire iteration order is unchanged. Count writes need no invalidation hooks.
        if (previous != null && previous.matches(table, size)) return previous;
        int[] positions = new int[size];
        AEKey[] keys = new AEKey[size];
        int index = 0;
        for (int slot = table.length - 2; slot >= 0 && index < size; slot--) {
            if (table[slot] instanceof AEKey key) {
                positions[index] = slot;
                keys[index++] = key;
            }
        }
        return index == size ? new UnorderedCraftingCandidates(positions, keys) : null;
    }

    private boolean matches(Object[] table, int size) {
        if (positions.length != size || positions[0] >= table.length - 1) return false;
        for (int index = 0; index < size; index++) {
            if (table[positions[index]] != keys[index]) return false;
        }
        return true;
    }

    public static boolean isUnorderedEntrySet(Collection<?> entries) {
        return entries.getClass().getName().equals(
                "it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap$MapEntrySet");
    }

    public static List<AEKey> find(Object variantGroup, Collection<?> entries) {
        Object records = unorderedRecords(variantGroup);
        if (records instanceof Access access && records instanceof Object2LongMap<?> map
                && map.object2LongEntrySet() == entries) {
            return access.aco$unorderedCraftingKeys();
        }
        return null;
    }

    public static Object unorderedRecords(Object variantGroup) {
        var getter = NativeGroup.RECORDS;
        if (getter == null || variantGroup.getClass() != NativeGroup.UNORDERED) return null;
        try {
            return getter.invokeExact(variantGroup);
        } catch (LinkageError ignored) {
            return null;
        } catch (Error | RuntimeException e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class NativeGroup {
        private static final Class<?> UNORDERED = findUnordered();
        private static final MethodHandle RECORDS = findRecords();

        private static Class<?> findUnordered() {
            try {
                return Class.forName("appeng.api.stacks.VariantCounter$UnorderedVariantMap", false,
                        UnorderedCraftingCandidates.class.getClassLoader());
            } catch (ClassNotFoundException | RuntimeException | LinkageError ignored) {
                return null;
            }
        }

        private static MethodHandle findRecords() {
            try {
                if (UNORDERED == null) return null;
                var field = UNORDERED.getDeclaredField("records");
                if (!field.trySetAccessible()) {
                    LogManager.getLogger("ACO").debug("AE2 unordered crafting candidate records are inaccessible.");
                    return null;
                }
                return MethodHandles.lookup().unreflectGetter(field)
                        .asType(MethodType.methodType(Object.class, Object.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                LogManager.getLogger("ACO").debug("AE2 unordered crafting candidate reuse is unavailable.", e);
                return null;
            }
        }
    }
}
