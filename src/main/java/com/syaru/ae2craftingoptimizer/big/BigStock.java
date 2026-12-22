package com.syaru.ae2craftingoptimizer.big;

import appeng.api.config.FuzzyMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.math.BigInteger;

/**
 * The network stock a plan starts from ({@code NetworkCraftingSimulationState}). Built from AE2's
 * long view it plans exactly as AE2 does; with exact amounts set it plans the whole order.
 */
public final class BigStock extends BigSimState {
    private final BigCounter list = new BigCounter();
    /** The provider generation a subset snapshot was taken under (-1 for a whole snapshot). */
    private long generation = -1;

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

    /**
     * Only the families of {@code keys} (every variant of each key's primary key), in AE2's order within
     * each family: a plan that reads no other key plans on it exactly as on the whole inventory.
     */
    public static BigStock ofSubset(KeyCounter cached, AEKey[] keys) {
        BigStock stock = new BigStock();
        ObjectOpenHashSet<Object> families = new ObjectOpenHashSet<>();
        for (AEKey key : keys) {
            if (families.add(key.getPrimaryKey())) {
                stock.addFamily(cached, key);
            }
        }
        return stock;
    }

    private void addFamily(KeyCounter cached, AEKey key) {
        for (Object2LongMap.Entry<AEKey> entry : cached.findFuzzy(key, FuzzyMode.IGNORE_ALL)) {
            if (entry.getLongValue() > 0) {
                list.add(entry.getKey(), BigInteger.valueOf(entry.getLongValue()));
            }
        }
    }

    /**
     * The stock a plan of {@code what} starts from (server thread). When a compiled DAG of {@code what} is
     * cached for the service's current provider generation and no planner policy takes part, only the
     * families that DAG reads are copied, O(V) instead of O(network); the plan then checks that the
     * generation did not change before it runs ({@link BigPlan#STALE} otherwise).
     */
    public static BigStock snapshot(ICraftingService service, KeyCounter cached, AEKey what, boolean policies) {
        CompiledDag dag = policies ? null : DagCache.cached(service, what);
        if (dag == null) {
            return of(cached);
        }
        BigStock stock = ofSubset(cached, dag.snapshot());
        stock.generation = DagCache.generation(service);
        return stock;
    }

    /** Whether this is a subset snapshot whose provider generation is no longer the service's. */
    boolean stale(ICraftingService service) {
        return generation >= 0 && DagCache.generation(service) != generation;
    }

    /** Replaces the amount of {@code key} by its exact value (beyond what a long can report). */
    public void exact(AEKey key, BigInteger amount) {
        list.set(key, amount);
    }

    /** Lowers the amount of {@code key} to {@code max} when it holds more (what the network would really give). */
    public void cap(AEKey key, BigInteger max) {
        if (list.get(key).compareTo(max) > 0) {
            list.set(key, max);
        }
    }

    /** The snapshot's amount of {@code key}. */
    BigInteger amount(AEKey key) {
        return list.get(key);
    }

    /** Whether the snapshot holds a key other than {@code node} that {@code input} accepts. */
    boolean alternate(AEKey node, IPatternDetails.IInput input, PlanWorld world) {
        for (GenericStack stack : input.getPossibleInputs()) {
            if (list.anyOther(stack.what(), node, key -> world.valid(input, key))) {
                return true;
            }
        }
        return false;
    }

    /** The snapshot's keys of {@code key}'s family, in AE2's order. */
    Iterable<AEKey> family(AEKey key) {
        return list.fuzzy(key);
    }

    /** Whether a key of {@code key}'s family holds an amount beyond a long (AE2 would cache it wide). */
    boolean wideFamily(AEKey key) {
        return list.wideFamily(key);
    }

    boolean wide() {
        return list.wide();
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
