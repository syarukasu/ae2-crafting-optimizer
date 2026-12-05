package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongAVLTreeMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;

/** Saturating positive writes to an existing native primary group. */
public interface NativeStockCounterAccess {
    boolean aco$tryAddPositiveStoredAmount(AEKey key, long amount);

    default boolean aco$tryProjectPositiveStoredAmount(AEKey key, long amount) {
        return false;
    }

    default Iterator<Object2LongMap.Entry<AEKey>> aco$iterateStoredEntries() {
        return null;
    }

    static Iterator<Object2LongMap.Entry<AEKey>> storedEntries(KeyCounter counter) {
        if ((Object) counter instanceof NativeStockCounterAccess access) {
            var nativeEntries = access.aco$iterateStoredEntries();
            if (nativeEntries != null) return nativeEntries;
        }
        return counter.iterator();
    }

    interface Variant {
        void aco$addPositiveStoredAmount(AEKey key, long amount);

        default boolean aco$tryProjectPositiveStoredAmount(AEKey key, long amount) {
            return false;
        }
    }

    interface Records {
        boolean aco$mergePositiveStoredAmount(AEKey key, long amount, boolean saturateNegative);
    }

    final class NativeVariants {
        public static final Class<?> UNORDERED = find("UnorderedVariantMap");
        public static final Class<?> FUZZY = find("FuzzyVariantMap");

        private NativeVariants() {}

        private static Class<?> find(String name) {
            try {
                return Class.forName("appeng.api.stacks.VariantCounter$" + name, false, KeyCounter.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError | SecurityException unavailable) {
                return null;
            }
        }
    }

    /** Both native long projections use addition, with different treatment of a negative prior value. */
    static long mergePositive(long previous, long amount, boolean saturateNegative) {
        long combined = previous + amount;
        return combined < 0 || combined < previous || (saturateNegative && previous < 0)
                ? Long.MAX_VALUE : combined;
    }

    static boolean hasPinnedOpenHashTable() {
        return OpenHashTable.MATCHES;
    }

    static boolean hasPinnedSortedTable() {
        return SortedTable.MATCHES;
    }

    final class OpenHashTable {
        private static final boolean MATCHES = matchesAuditedBytes(Object2LongOpenHashMap.class,
                "fea2d1d6ee52178554c7bcbd2085b24459fc05c63d055afd753383bfe5d1d388");

        private OpenHashTable() {}
    }

    final class SortedTable {
        private static final boolean MATCHES = matchesAuditedBytes(Object2LongAVLTreeMap.class,
                "84989cfa310125faafad3eff90bc8fdea24c960bd0004e9d8d913e57584ca220");

        private SortedTable() {}
    }

    private static boolean matchesAuditedBytes(Class<?> type, String digest) {
        try (var bytes = type.getResourceAsStream(type.getSimpleName() + ".class")) {
            return bytes != null && digest.equals(HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes.readAllBytes())));
        } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
