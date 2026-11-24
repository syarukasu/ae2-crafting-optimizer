package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import appeng.me.service.CraftingService;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.function.Supplier;

/** Continues the provider cycle and its admission observations within one CPU wave. */
public final class CraftingProviderAttempt {
    private IdentityHashMap<IPatternDetails, Route> routes;
    private boolean live;

    public Route route(CraftingService service, IPatternDetails pattern) {
        if (routes == null) routes = new IdentityHashMap<>();
        return routes.computeIfAbsent(pattern, key -> new Route(service.getProviders(key)));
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

    public final class Route {
        private Iterable<ICraftingProvider> source;
        private final List<Candidate> visited = new ArrayList<>();
        private IdentityHashMap<ICraftingProvider, Candidate> probes;
        private Iterator<ICraftingProvider> cursor;
        private Candidate nativeCandidate;
        private KeyCounter[] preparedInputs;
        private KeyCounter preparedOutputs;
        private boolean countedBlocked;

        Route(Iterable<ICraftingProvider> source) {
            this.source = source;
        }

        public Iterable<ICraftingProvider> source() {
            return source;
        }

        public void useCurrentRoute(Iterable<ICraftingProvider> current) {
            if (cursor == null && source != current) {
                source = current;
                probes = null;
            }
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

        public void rememberInputs(KeyCounter[] inputs, KeyCounter outputs) {
            preparedInputs = inputs;
            preparedOutputs = outputs;
        }

        private void invalidateAdmissions() {
            probes = null;
            for (var candidate : visited) {
                candidate.busy = null;
                candidate.countedBlocked = false;
                candidate.machineAdmission = null;
            }
            preparedInputs = null;
            preparedOutputs = null;
            countedBlocked = false;
        }

        public boolean hasPreparedInputs() {
            return preparedInputs != null;
        }

        public KeyCounter[] extractPreparedInputs(ICraftingInventory source, KeyCounter outputs) {
            var inputs = preparedInputs;
            preparedInputs = null;
            var extracted = new KeyCounter[inputs.length];
            for (int i = 0; i < inputs.length; i++) {
                extracted[i] = new KeyCounter();
                for (var entry : inputs[i]) {
                    long wanted = entry.getLongValue();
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
            outputs.addAll(preparedOutputs);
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
