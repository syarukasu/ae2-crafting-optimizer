package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;

/**
 * The provider round robin steps AE2 would have taken for tasks the pass left out because they lack
 * stock. Each AE2 pass over such a task calls {@code getProviders(details).iterator()} and takes one
 * provider before giving up; AE2's list is a cycle limited to one round, so {@code n} steps are worth
 * {@code n mod size}. The steps are owed and taken at once before anyone else can see the cycle: when
 * the task is next looped over, and when the CPU's tick ends.
 */
final class CursorDebt {
    private final Object2LongOpenHashMap<IPatternDetails> owed = new Object2LongOpenHashMap<>();
    private Function<IPatternDetails, ? extends Iterable<?>> providers = details -> List.of();
    private long taken;

    /** The pass's {@code CraftingService.getProviders}. */
    void providers(Function<IPatternDetails, ? extends Iterable<?>> providerLists) {
        providers = providerLists;
    }

    void owe(IPatternDetails details, long steps) {
        if (steps > 0) {
            owed.addTo(details, steps);
        }
    }

    /** Takes the steps owed for {@code details}, if any. */
    void settle(IPatternDetails details) {
        if (!owed.isEmpty() && owed.containsKey(details)) {
            step(providers.apply(details), owed.removeLong(details));
        }
    }

    /** Takes every step owed: the CPU's tick ends. */
    void settleAll() {
        for (Object2LongMap.Entry<IPatternDetails> entry : owed.object2LongEntrySet()) {
            step(providers.apply(entry.getKey()), entry.getLongValue());
        }
        owed.clear();
    }

    /**
     * {@code steps} single-provider rounds of {@code list}: the round count is taken modulo its size.
     * Each round asks a new iterator for its first provider, which moves AE2's cycle by one.
     */
    private void step(Iterable<?> list, long steps) {
        int size = size(list);
        for (long i = size == 0 ? 0 : steps % size; i > 0; i--) {
            if (list.iterator().next() != null) {
                taken++;
            }
        }
    }

    /** How many single-provider rounds were taken so far (each moved a provider cycle by one). */
    long taken() {
        return taken;
    }

    /** A whole round of the cycle: its size, and the cycle is back where it was. */
    static int size(Iterable<?> list) {
        int size = 0;
        Iterator<?> it = list.iterator();
        while (it.hasNext()) {
            it.next();
            size++;
        }
        return size;
    }
}
