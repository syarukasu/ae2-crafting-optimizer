package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;

/**
 * The network stock a plan starts from ({@code NetworkCraftingSimulationState}). Built from AE2's
 * long view it plans exactly as AE2 does; with exact amounts set it plans the whole order.
 */
public final class BigStock extends BigSimState {
    private final BigCounter list = new BigCounter();

    /** AE2's view: the amounts as the network's cached inventory reports them. */
    public static BigStock of(KeyCounter cached) {
        BigStock stock = new BigStock();
        for (Object2LongMap.Entry<AEKey> entry : cached) {
            if (entry.getLongValue() > 0) {
                stock.list.add(entry.getKey(), BigInteger.valueOf(entry.getLongValue()));
            }
        }
        return stock;
    }

    /** Replaces the amount of {@code key} by its exact value (beyond what a long can report). */
    public void exact(AEKey key, BigInteger amount) {
        list.set(key, amount);
    }

    @Override
    protected BigInteger simulateExtractParent(AEKey what, BigInteger max) {
        BigInteger amount = list.get(what);
        return max == null ? amount : amount.min(max);
    }

    @Override
    protected Iterable<AEKey> findFuzzyParent(AEKey input) {
        return list.fuzzy(input);
    }
}
