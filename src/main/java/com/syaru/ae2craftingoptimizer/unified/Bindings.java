package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.runtime.DirectBatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;

/**
 * The providers of each pattern a v3 job pushes, in AE2's provider order, as {@link ProviderBinding}s,
 * kept across ticks. A pattern's list is built once and rebuilt only when the grid changes, when its
 * crafting providers change (a provider joining, leaving or changing patterns:
 * {@link RuntimeHost#aco$providerGeneration}), or when a push finds a cached lane stale: the target's
 * chunk generation moved (block, Mekanism side configuration, GTCEu facing) or the provider's
 * blocking mode or crafting lock changed. A binding's provider id indexes the cached entries and its
 * provider identity is the provider's identity hash: the executor's negative cache skips a refused
 * (provider, pattern) pair, and a busy provider (items in its send list) as a whole, for the tick; a
 * busy provider is never a rebuild.
 */
final class Bindings {
    /** Entries beyond which a rebuild starts from scratch, so repeated rebuilds cannot grow the cache. */
    private static final int MAX_ENTRIES = 4096;
    private final Providers source;
    private final Int2ObjectOpenHashMap<List<ProviderBinding>> byPattern = new Int2ObjectOpenHashMap<>();
    private final ObjectArrayList<BindingEntry> entries = new ObjectArrayList<>();
    private IGrid grid;
    private long generation = Long.MIN_VALUE;

    Bindings(Providers source) {
        this.source = source;
    }

    List<ProviderBinding> of(int patternId, IGrid currentGrid) {
        long currentGeneration = RuntimeHost.providerGeneration(currentGrid);
        if (currentGrid != grid || currentGeneration != generation || entries.size() > MAX_ENTRIES) {
            grid = currentGrid;
            generation = currentGeneration;
            byPattern.clear();
            entries.clear();
        }
        List<ProviderBinding> found = byPattern.get(patternId);
        if (found == null) {
            found = build(patternId, currentGrid);
            byPattern.put(patternId, found);
        }
        return found;
    }

    /** The pattern's list is rebuilt at its next use. */
    void invalidate(int patternId) {
        byPattern.remove(patternId);
    }

    private List<ProviderBinding> build(int patternId, IGrid currentGrid) {
        IPatternDetails details = PatternIds.details(patternId);
        if (details == null || currentGrid == null) {
            return List.of();
        }
        ObjectArrayList<ProviderBinding> list = new ObjectArrayList<>();
        for (ICraftingProvider provider : source.of(currentGrid, details)) {
            entries.add(new BindingEntry(provider, details));
            list.add(new ProviderBinding(entries.size() - 1, System.identityHashCode(provider),
                    entry(entries.size() - 1).isFastEligible(), false));
        }
        return list;
    }

    BindingEntry entry(int providerId) {
        return entries.get(providerId);
    }

    ICraftingProvider provider(ProviderBinding binding) {
        return entry(binding.providerId()).provider();
    }

    /** The binding's direct sink, or null on the slow lane. */
    DirectBatchSink sink(ProviderBinding binding) {
        return entry(binding.providerId()).sink();
    }
}
