package com.syaru.ae2craftingoptimizer.unified.plan;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.MEStorage;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.big.BigCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;

/**
 * Whether the network gives a normal order's requester what its plan takes from it, asked per used key only
 * ({@code SIMULATE}, O(used keys), never the whole inventory): AE2 plans a normal order on its cached inventory unless
 * its config asks for simulated extraction, and a cached amount a storage would not give (a stale composite of an
 * external tank, a storage bus that cannot extract) passes the plan and fails the job's extraction when it starts.
 * Nothing is asked without an action source (the order then plans on no stock at all) or where AE2 already planned on
 * simulated extraction.
 */
final class UsedStockCheck {
    private UsedStockCheck() {
    }

    /**
     * The used keys of a plan {@code storage} gives {@code source} less of, each with what it gives; empty when it
     * gives every one, or when nothing needs to be asked ({@code source} null, or {@code simulated} already).
     */
    static Object2LongMap<AEKey> shortfalls(MEStorage storage, IActionSource source, BigCounter used,
            boolean simulated) {
        Object2LongOpenHashMap<AEKey> shortfalls = new Object2LongOpenHashMap<>();
        if (source == null || simulated) {
            return shortfalls;
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : used.entries()) {
            long wanted = entry.getValue().min(BigInteger.valueOf(Long.MAX_VALUE)).longValue();
            long given = storage.extract(entry.getKey(), wanted, Actionable.SIMULATE, source);
            if (given < wanted) {
                shortfalls.put(entry.getKey(), Math.max(given, 0L));
            }
        }
        return shortfalls;
    }

    /** Merges {@code found} into {@code caps}, each key at the lowest amount either holds. */
    static void merge(Object2LongOpenHashMap<AEKey> caps, Object2LongMap<AEKey> found) {
        for (Object2LongMap.Entry<AEKey> entry : found.object2LongEntrySet()) {
            long known = caps.containsKey(entry.getKey()) ? caps.getLong(entry.getKey()) : Long.MAX_VALUE;
            caps.put(entry.getKey(), Math.min(known, entry.getLongValue()));
        }
    }
}
