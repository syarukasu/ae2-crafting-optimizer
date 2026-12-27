package com.syaru.ae2craftingoptimizer.big;

import appeng.api.config.FuzzyMode;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.math.BigInteger;

/**
 * The network stock a plan starts from: AE2's long view of the network's inventory, with exact amounts set where a
 * key holds more than a long ({@link #exact}) and lowered where the network would give less ({@link #cap}).
 */
public final class BigStock {
    private final BigCounter list = new BigCounter();
    /** The keys of each family, per primary key, read once per snapshot ({@link #family}). */
    private final Object2ObjectOpenHashMap<Object, ObjectArrayList<AEKey>> families = new Object2ObjectOpenHashMap<>();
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
     * The stock a plan of {@code what} starts from (server thread). When a recipe graph of {@code what} is
     * cached for the service's current provider generation and no planner policy takes part, only the
     * families that graph reads are copied, O(V) instead of O(network); the plan then checks that the
     * generation did not change before it runs ({@link BigPlan#STALE} otherwise).
     */
    public static BigStock snapshot(ICraftingService service, KeyCounter cached, AEKey what, boolean policies) {
        RecipeGraph graph = policies ? null : RecipeCache.cached(service, what);
        if (graph == null) {
            return of(cached);
        }
        BigStock stock = ofSubset(cached, graph.snapshot());
        stock.generation = RecipeCache.generation(service);
        return stock;
    }

    /** Whether this is a subset snapshot whose provider generation is no longer the service's. */
    boolean stale(ICraftingService service) {
        return generation >= 0 && RecipeCache.generation(service) != generation;
    }

    /** Replaces the amount of {@code key} by its exact value (beyond what a long can report). */
    public void exact(AEKey key, BigInteger amount) {
        families.clear();
        list.set(key, amount);
    }

    /** Counts {@code amount} more of {@code key} (what is kept for the order beside the network's stock). */
    public void add(AEKey key, BigInteger amount) {
        families.clear();
        list.add(key, amount);
    }

    /** Lowers the amount of {@code key} to {@code max} when it holds more (what the network would really give). */
    public void cap(AEKey key, BigInteger max) {
        if (list.get(key).compareTo(max) > 0) {
            families.clear();
            list.set(key, max);
        }
    }

    /** The snapshot's amount of {@code key}. */
    BigInteger amount(AEKey key) {
        return list.get(key);
    }

    /** Whether the snapshot lists {@code key}. */
    boolean lists(AEKey key) {
        return list.holds(key);
    }

    /** The snapshot's keys of {@code key}'s family, in AE2's order: listed once per family, then reused. */
    Iterable<AEKey> family(AEKey key) {
        return families.computeIfAbsent(key.getPrimaryKey(), primary -> list.fuzzy(key));
    }
}
