package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.api.ProviderCycle;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.compat.neoecoae.EcoCrafting;
import com.syaru.ae2craftingoptimizer.runtime.bulk.DirectBatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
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
    private final JobSink.Providers source;
    private final Int2ObjectOpenHashMap<Served> byPattern = new Int2ObjectOpenHashMap<>();
    private final ObjectArrayList<BindingEntry> entries = new ObjectArrayList<>();
    private IGrid grid;
    private long generation = Long.MIN_VALUE;
    /** The generation whose tear cards {@link #readCards} read. */
    private long cards = Long.MIN_VALUE;

    Bindings(JobSink.Providers source) {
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
        Served found = byPattern.get(patternId);
        if (found == null || found.stale) {
            found = build(patternId, currentGrid);
            byPattern.put(patternId, found);
        }
        return found.list;
    }

    /**
     * Once per change of the providers: the job's patterns a provider with a tear card serves take variants of their
     * inputs from now on ({@link PatternIds#loosen}), and their tasks look for them again.
     */
    void readCards(UnifiedJob job, IGrid currentGrid) {
        long now = RuntimeHost.providerGeneration(currentGrid);
        if (now == cards) {
            return;
        }
        cards = now;
        for (TaskState task : job.tasks()) {
            if (carded(of(task.patternId(), currentGrid))) {
                PatternIds.loosen(task.patternId());
                task.clearBlockedVersion();
            }
        }
    }

    private boolean carded(List<ProviderBinding> providers) {
        for (ProviderBinding binding : providers) {
            if (TearCards.holds(provider(binding))) {
                return true;
            }
        }
        return false;
    }

    /** The pattern's list is rebuilt at its next use. */
    void invalidate(int patternId) {
        Served found = byPattern.get(patternId);
        if (found != null) {
            found.stale = true;
        }
    }

    /** Puts {@code task}'s cursor where the round robin of its pattern stands on the grid; where it is without one. */
    void joinCycle(TaskState task, List<ProviderBinding> providers) {
        ProviderCycle cycle = cycle(task);
        Object next = cycle == null ? null : cycle.aco$next();
        if (next == null) {
            return;
        }
        int count = providers.size();
        int from = task.roundRobinCursor() % count;
        for (int step = 0; step < count; step++) {
            if (provider(providers.get((from + step) % count)) == next) {
                task.advanceCursor(step, count);
                return;
            }
        }
    }

    /** The round robin of {@code task}'s pattern on the grid goes on where its cursor stands. */
    void leaveCycle(TaskState task, List<ProviderBinding> providers) {
        ProviderCycle cycle = cycle(task);
        if (cycle != null) {
            cycle.aco$next(provider(providers.get(task.roundRobinCursor() % providers.size())));
        }
    }

    private ProviderCycle cycle(TaskState task) {
        Served found = byPattern.get(task.patternId());
        return found == null ? null : found.cycle;
    }

    private Served build(int patternId, IGrid currentGrid) {
        IPatternDetails details = PatternIds.details(patternId);
        if (details == null || currentGrid == null) {
            return new Served(List.of(), null);
        }
        ObjectArrayList<ProviderBinding> list = new ObjectArrayList<>();
        Iterable<ICraftingProvider> served = source.of(currentGrid, details);
        for (ICraftingProvider provider : served) {
            entries.add(new BindingEntry(provider, details));
            list.add(binding(entries.size() - 1, provider));
        }
        return new Served(list, served instanceof ProviderCycle cycle ? cycle : null);
    }

    private ProviderBinding binding(int id, ICraftingProvider provider) {
        ProviderBinding binding = new ProviderBinding(id, System.identityHashCode(provider), entry(id).isFastEligible(),
                false);
        return EcoCrafting.batches(provider) ? binding.inWholeBatches() : binding;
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

    /** A pattern's providers, and the grid's round robin over them (null: the grid keeps none, each task has its own). */
    private static final class Served {
        private final List<ProviderBinding> list;
        private final ProviderCycle cycle;
        /** A push found a cached lane stale: the list is built again at its next use. */
        private boolean stale;

        Served(List<ProviderBinding> list, ProviderCycle cycle) {
            this.list = list;
            this.cycle = cycle;
        }
    }
}
