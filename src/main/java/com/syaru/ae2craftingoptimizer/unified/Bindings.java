package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.runtime.DirectBatchSink;
import com.syaru.ae2craftingoptimizer.runtime.DispatchLane;
import com.syaru.ae2craftingoptimizer.runtime.Lanes;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;

/**
 * The providers of each pattern a v3 job pushes in one tick, in AE2's provider order, as
 * {@link ProviderBinding}s. A binding's provider id indexes this tick's targets and its target id is
 * the pattern id, so the executor's negative cache is per provider and pattern. A binding is
 * fast-batch capable exactly when v2's lane classifier gives the provider a direct sink for the
 * pattern: a plain AE2 pattern provider with one whitelisted target (adjacent inventory, Mekanism
 * input face, GTCEu machine), never a foreign provider (Thunderbolt and similar overload providers).
 */
final class Bindings {
    private final Providers source;
    private final Int2ObjectOpenHashMap<List<ProviderBinding>> byPattern = new Int2ObjectOpenHashMap<>();
    private final ObjectArrayList<ICraftingProvider> providers = new ObjectArrayList<>();
    private final ObjectArrayList<DirectBatchSink> sinks = new ObjectArrayList<>();
    private long tick = Long.MIN_VALUE;

    Bindings(Providers source) {
        this.source = source;
    }

    /** Starts {@code serverTick}: bindings of earlier ticks are dropped. */
    void begin(long serverTick) {
        if (serverTick != tick) {
            tick = serverTick;
            byPattern.clear();
            providers.clear();
            sinks.clear();
        }
    }

    List<ProviderBinding> of(int patternId, IGrid grid) {
        List<ProviderBinding> found = byPattern.get(patternId);
        if (found == null) {
            found = build(patternId, grid);
            byPattern.put(patternId, found);
        }
        return found;
    }

    private List<ProviderBinding> build(int patternId, IGrid grid) {
        IPatternDetails details = PatternIds.details(patternId);
        if (details == null || grid == null) {
            return List.of();
        }
        ObjectArrayList<ProviderBinding> list = new ObjectArrayList<>();
        for (ICraftingProvider provider : source.of(grid, details)) {
            list.add(bind(provider, details, patternId));
        }
        return list;
    }

    private ProviderBinding bind(ICraftingProvider provider, IPatternDetails details, int patternId) {
        DispatchLane lane = Lanes.classify(provider, details);
        DirectBatchSink sink = lane instanceof DispatchLane.FastBatch fast ? fast.sink() : null;
        providers.add(provider);
        sinks.add(sink);
        return new ProviderBinding(providers.size() - 1, patternId, sink != null, false);
    }

    ICraftingProvider provider(ProviderBinding binding) {
        return providers.get(binding.providerId());
    }

    /** The binding's direct sink, or null on the slow lane. */
    DirectBatchSink sink(ProviderBinding binding) {
        return sinks.get(binding.providerId());
    }
}
