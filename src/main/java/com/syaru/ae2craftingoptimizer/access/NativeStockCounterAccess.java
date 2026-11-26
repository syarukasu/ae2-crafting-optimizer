package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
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

    /** Both native long projections use addition, with different treatment of a negative prior value. */
    static long mergePositive(long previous, long amount, boolean saturateNegative) {
        long combined = previous + amount;
        return combined < 0 || combined < previous || (saturateNegative && previous < 0)
                ? Long.MAX_VALUE : combined;
    }

    static boolean hasPinnedOpenHashTable() {
        return OpenHashTable.MATCHES;
    }

    final class OpenHashTable {
        private static final String AUDITED_BYTES =
                "fea2d1d6ee52178554c7bcbd2085b24459fc05c63d055afd753383bfe5d1d388";
        private static final boolean MATCHES = matchesAuditedBytes();

        private OpenHashTable() {}

        private static boolean matchesAuditedBytes() {
            try (var bytes = Object2LongOpenHashMap.class.getResourceAsStream("Object2LongOpenHashMap.class")) {
                return bytes != null && AUDITED_BYTES.equals(HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(bytes.readAllBytes())));
            } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
