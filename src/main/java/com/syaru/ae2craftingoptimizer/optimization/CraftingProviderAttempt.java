package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.world.level.Level;

/** Continues the provider cycle and its admission observations within one CPU wave. */
public final class CraftingProviderAttempt {
    private IdentityHashMap<IPatternDetails, Route> routes;
    private boolean live;

    public Route route(IPatternDetails pattern) {
        if (routes == null) routes = new IdentityHashMap<>();
        return routes.computeIfAbsent(pattern, key -> new Route(null));
    }

    public Route find(IPatternDetails pattern) {
        return routes == null ? null : routes.get(pattern);
    }

    public boolean hasLiveWork() {
        return live;
    }

    public void afterNativeAcceptance() {
        if (routes != null) routes.values().forEach(Route::invalidateAdmissions);
    }

    public void invalidateInputSelections() {
        if (routes != null) routes.values().forEach(Route::invalidateInputSelection);
    }

    public final class Route {
        private Iterable<ICraftingProvider> source;
        private final List<Candidate> visited = new ArrayList<>();
        private IdentityHashMap<ICraftingProvider, Candidate> probes;
        private Iterator<ICraftingProvider> cursor;
        private Candidate nativeCandidate;
        private KeyCounter[] preparedInputs;
        private KeyCounter preparedOutputs;
        private KeyCounter preparedContainers;
        private CraftingInputObservations inputObservations;
        private Map<AEKey, BigInteger> processingRequirements;
        private GenericStack[] processingOutputs;
        private Map<AEKey, BigInteger> processingOutputTotals;
        private boolean countedBlocked;

        Route(Iterable<ICraftingProvider> source) {
            this.source = source;
        }

        public Iterable<ICraftingProvider> source() {
            return source;
        }

        public void useCurrentRoute(Iterable<ICraftingProvider> current) {
            if (cursor == null && source != current) {
                if (source != null) probes = null;
                source = current;
            }
        }

        public CraftingInputObservations inputObservations(IPatternDetails pattern, Level level) {
            if (inputObservations == null) inputObservations = new CraftingInputObservations(pattern, level);
            live = true;
            return inputObservations;
        }

        public Map<AEKey, BigInteger> processingRequirements(IPatternDetails.IInput[] inputs) {
            // The exact native pattern exposes its arrays. Validate their ordered contents
            // before sharing the immutable internal quantities with another provider.
            if (processingRequirements == null
                    || !CountedNativeContracts.matchesProcessingRequirements(processingRequirements, inputs)) {
                processingRequirements = CountedNativeContracts.processingRequirements(inputs);
            }
            return processingRequirements;
        }

        public Map<AEKey, BigInteger> processingOutputTotals(GenericStack[] outputs) {
            if (processingOutputs == null || !sameDeclaredOutputs(processingOutputs, outputs)) {
                processingOutputTotals = CountedNativeContracts.countedOutputs(outputs);
                processingOutputs = outputs.clone();
            }
            return processingOutputTotals;
        }

        private static boolean sameDeclaredOutputs(GenericStack[] previous, GenericStack[] current) {
            if (previous.length != current.length) return false;
            for (int i = 0; i < previous.length; i++) {
                if (previous[i] != current[i]) return false;
            }
            return true;
        }

        public Candidate probe(ICraftingProvider provider) {
            live = true;
            if (probes == null) probes = new IdentityHashMap<>();
            return probes.computeIfAbsent(provider, Candidate::new);
        }

        public Iterable<Candidate> candidates() {
            return () -> new Iterator<>() {
                private int index;

                @Override
                public boolean hasNext() {
                    if (index < visited.size()) return true;
                    if (cursor == null) cursor = source.iterator();
                    return cursor.hasNext();
                }

                @Override
                public Candidate next() {
                    if (index == visited.size()) {
                        if (cursor == null) cursor = source.iterator();
                        live = true;
                        var provider = cursor.next();
                        var previousProbe = probes == null ? null : probes.remove(provider);
                        visited.add(previousProbe == null ? new Candidate(provider) : previousProbe);
                    }
                    return visited.get(index++);
                }
            };
        }

        public Iterable<ICraftingProvider> nativeProviders() {
            return () -> new Iterator<>() {
                private final Iterator<Candidate> position = candidates().iterator();

                @Override
                public boolean hasNext() {
                    return position.hasNext();
                }

                @Override
                public ICraftingProvider next() {
                    nativeCandidate = position.next();
                    return nativeCandidate.provider();
                }
            };
        }

        public boolean nativeBusy(ICraftingProvider provider) {
            var candidate = nativeCandidate;
            if (candidate == null || candidate.provider() != provider) return provider.isBusy();
            return candidate.countedBlocked
                    || (candidate.machineAdmission != null && candidate.machineAdmission.failed())
                    || candidate.isBusy();
        }

        public boolean nativePush(ICraftingProvider provider, IPatternDetails pattern, KeyCounter[] inputs) {
            var candidate = nativeCandidate;
            if (candidate == null || candidate.provider() != provider || candidate.machineAdmission == null) {
                return SingleCraftingProviderExecution.push(provider, pattern, inputs);
            }
            return candidate.machineAdmission.observe(() -> SingleCraftingProviderExecution.push(provider, pattern, inputs));
        }

        public void blockCountedRoute() {
            countedBlocked = true;
        }

        public boolean isCountedBlocked() {
            return countedBlocked;
        }

        public void rememberInputs(KeyCounter[] inputs, KeyCounter outputs, KeyCounter containers) {
            preparedInputs = inputs;
            preparedOutputs = outputs;
            preparedContainers = containers;
        }

        private void invalidateAdmissions() {
            probes = null;
            for (var candidate : visited) {
                candidate.busy = null;
                candidate.countedBlocked = false;
                candidate.machineAdmission = null;
            }
            invalidateInputSelection();
            countedBlocked = false;
        }

        public void invalidateInputSelection() {
            preparedInputs = null;
            preparedOutputs = null;
            preparedContainers = null;
            inputObservations = null;
        }

        public KeyCounter[] extractNativeInputs(IPatternDetails pattern, ICraftingInventory inventory, Level level,
                KeyCounter outputs, KeyCounter containers) {
            if (preparedInputs != null) {
                var extracted = extractPreparedInputs(inventory, outputs, containers);
                inputObservations = null;
                if (extracted != null) return extracted;
                // The input stock changed. Start the native selection from current stock and rules.
            }
            var observations = inputObservations;
            inputObservations = null;
            return observations == null
                    ? CraftingCpuHelper.extractPatternInputs(pattern, inventory, level, outputs, containers)
                    : observations.extract(inventory, outputs, containers, true);
        }

        private KeyCounter[] extractPreparedInputs(ICraftingInventory source, KeyCounter outputs, KeyCounter containers) {
            var inputs = preparedInputs;
            var expectedOutputs = preparedOutputs;
            var expectedContainers = preparedContainers;
            preparedInputs = null;
            preparedOutputs = null;
            preparedContainers = null;
            var extracted = new KeyCounter[inputs.length];
            for (int i = 0; i < inputs.length; i++) {
                extracted[i] = new KeyCounter();
                for (var entry : inputs[i]) {
                    long wanted = entry.getLongValue();
                    if (wanted == 0) {
                        extracted[i].add(entry.getKey(), 0);
                        continue;
                    }
                    long actual = source.extract(entry.getKey(), wanted, Actionable.MODULATE);
                    if (actual < 0 || actual > wanted) {
                        throw new IllegalStateException("invalid native extraction");
                    }
                    extracted[i].add(entry.getKey(), actual);
                    if (actual != wanted) {
                        CraftingCpuHelper.reinjectPatternInputs(source, extracted);
                        return null;
                    }
                }
            }
            outputs.addAll(expectedOutputs);
            if (expectedContainers != null) containers.addAll(expectedContainers);
            return extracted;
        }
    }

    public static final class Candidate {
        private final ICraftingProvider provider;
        private Boolean busy;
        private boolean countedBlocked;
        private CraftingMachineAdmission machineAdmission;

        private Candidate(ICraftingProvider provider) {
            this.provider = provider;
        }

        public ICraftingProvider provider() {
            return provider;
        }

        public boolean isBusy() {
            if (busy == null) {
                try {
                    busy = provider.isBusy();
                } catch (RuntimeException | LinkageError failure) {
                    busy = true;
                    throw failure;
                }
            }
            return busy;
        }

        public <T> T observeMachine(Supplier<T> callback) {
            if (machineAdmission == null) {
                machineAdmission = new CraftingMachineAdmission(provider, this::isBusy);
            }
            return machineAdmission.observe(callback);
        }

        public void blockCounted() {
            countedBlocked = true;
        }
    }
}
