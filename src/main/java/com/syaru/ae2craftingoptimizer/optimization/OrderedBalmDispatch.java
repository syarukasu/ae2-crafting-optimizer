package com.syaru.ae2craftingoptimizer.optimization;

import com.syaru.ae2craftingoptimizer.integration.RouteWitness;
import com.syaru.ae2craftingoptimizer.integration.CompiledCapabilityRoutes;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import java.util.Arrays;
import java.util.function.Function;
import net.minecraft.core.Direction;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;

public final class OrderedBalmDispatch {
    private static final ThreadLocal<QueryScope> SCOPED = ThreadLocal.withInitial(QueryScope::new);
    private static final ThreadLocal<Boolean> BUILDING = new ThreadLocal<>();

    private OrderedBalmDispatch() {}

    public static QueryScope currentScope() {
        return SCOPED.get();
    }

    /** An already generated dispatcher may prove absence without invoking or building a provider. */
    public static boolean excludesFromExistingDispatcher(ICapabilityProvider dispatcher, Capability<?> cap) {
        if (dispatcher instanceof ScopedDispatcher scoped) return scoped.declaration().excludes(cap);
        var declaration = CompiledCapabilityRoutes.forDispatcher(dispatcher);
        return declaration != null && declaration.excludes(cap);
    }

    public static boolean excludesFromDirectRouteDispatcher(ICapabilityProvider dispatcher, Capability<?> cap) {
        if (dispatcher instanceof DualDispatcher dual && currentScope().lookup == Lookup.NONE) {
            return dual.nativeDeclaration != null && dual.nativeDeclaration.excludes(cap);
        }
        return excludesFromExistingDispatcher(dispatcher, cap);
    }

    public enum Lookup {
        NONE, TARGET, MACHINE
    }

    /** Each synchronous nested query restores the value it observed on this thread. */
    public static final class QueryScope {
        private Lookup lookup = Lookup.NONE;

        private QueryScope() {}

        public boolean isActive() {
            return lookup == Lookup.TARGET;
        }

        public boolean isMachineLookup() {
            return lookup == Lookup.MACHINE;
        }

        public Lookup enter(Lookup next) {
            var previous = lookup;
            lookup = next;
            return previous;
        }

        public void restore(Lookup previous) {
            lookup = previous;
        }
    }

    public static ICapabilityProvider wrap(
        ICapabilityProvider[] providers,
        ICapabilityProvider nativeDispatcher,
        Function<ICapabilityProvider[], ICapabilityProvider> factory
    ) {
        if (factory == null || nativeDispatcher == null || providers == null || providers.length == 0) {
            return nativeDispatcher;
        }
        if (Boolean.TRUE.equals(BUILDING.get())) {
            return nativeDispatcher;
        }
        int len = providers.length;
        int firstIdx = -1;
        Capability<?> firstCap = null;
        boolean aeBlockAttachment = false;
        for (int i = 0; i < len; i++) {
            ICapabilityProvider p = providers[i];
            if (p != null) {
                // Eligibility for this crafting-only wrapper; the class name does not establish any capability proof.
                if ("appeng.init.InitCapabilities$1".equals(p.getClass().getName())) aeBlockAttachment = true;
                Capability<?> cap = RouteWitness.eligible(p);
                if (cap != null) {
                    firstIdx = i;
                    firstCap = cap;
                    break;
                }
            }
        }
        if (firstIdx < 0) {
            if (!aeBlockAttachment) return nativeDispatcher;
            var declaration = CompiledCapabilityRoutes.forDispatcher(nativeDispatcher);
            return declaration == null ? nativeDispatcher : new ScopedDispatcher(nativeDispatcher, declaration);
        }
        Capability<?>[] bound = new Capability<?>[len - firstIdx];
        ICapabilityProvider[] kept = new ICapabilityProvider[len - 1];
        int boundCount = 0;
        bound[boundCount++] = firstCap;
        int keptCount = firstIdx;
        if (firstIdx > 0) {
            System.arraycopy(providers, 0, kept, 0, firstIdx);
        }
        for (int i = firstIdx + 1; i < len; i++) {
            ICapabilityProvider p = providers[i];
            Capability<?> cap = p == null ? null : RouteWitness.eligible(p);
            if (cap != null) {
                if (!containsIdentity(bound, boundCount, cap)) {
                    bound[boundCount++] = cap;
                }
            } else {
                kept[keptCount++] = p;
            }
        }
        return new DualDispatcher(
            nativeDispatcher,
            factory,
            boundCount == bound.length ? bound : Arrays.copyOf(bound, boundCount),
            keptCount == kept.length ? kept : Arrays.copyOf(kept, keptCount)
        );
    }

    private static boolean containsIdentity(Capability<?>[] arr, int len, Capability<?> target) {
        for (int i = 0; i < len; i++) {
            if (arr[i] == target) {
                return true;
            }
        }
        return false;
    }

    private record ScopedDispatcher(ICapabilityProvider nativeDispatcher, CompiledCapabilityRoutes.Declaration declaration)
            implements ICapabilityProvider {
        @Override public <T> LazyOptional<T> getCapability(Capability<T> cap, Direction side) {
            var lookup = currentScope().lookup;
            if ((lookup == Lookup.TARGET || lookup == Lookup.MACHINE && cap == appeng.capabilities.Capabilities.CRAFTING_MACHINE)
                    && OrderedExecutionFeatures.crafting() && declaration.excludes(cap)) {
                return LazyOptional.empty();
            }
            return nativeDispatcher.getCapability(cap, side);
        }
    }

    private static final class DualDispatcher implements ICapabilityProvider {
        private final ICapabilityProvider nativeDispatcher;
        private final Function<ICapabilityProvider[], ICapabilityProvider> factory;
        private final Capability<?>[] boundCaps;
        private final ICapabilityProvider[] filteredSnapshot;
        private final CompiledCapabilityRoutes.Declaration nativeDeclaration;
        private volatile ICapabilityProvider filteredDispatcher;
        private CompiledCapabilityRoutes.Declaration filteredDeclaration;

        DualDispatcher(
            ICapabilityProvider nativeDispatcher,
            Function<ICapabilityProvider[], ICapabilityProvider> factory,
            Capability<?>[] boundCaps,
            ICapabilityProvider[] filteredSnapshot
        ) {
            this.nativeDispatcher = nativeDispatcher;
            this.factory = factory;
            this.boundCaps = boundCaps;
            this.filteredSnapshot = filteredSnapshot;
            this.nativeDeclaration = CompiledCapabilityRoutes.forDispatcher(nativeDispatcher);
        }

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> cap, Direction side) {
            QueryScope scope = currentScope();
            var lookup = scope.lookup;
            if (lookup == Lookup.NONE) {
                return nativeDispatcher.getCapability(cap, side);
            }
            scope.lookup = Lookup.NONE;
            try {
                if (lookup == Lookup.MACHINE) {
                    // The initial machine probe cannot create a filtered dispatcher or acquire a new handler.
                    if (cap == appeng.capabilities.Capabilities.CRAFTING_MACHINE
                            && OrderedExecutionFeatures.crafting()
                            && (nativeDeclaration != null && nativeDeclaration.excludes(cap)
                                || !isBound(cap) && filteredDispatcher != null && filteredDeclaration != null
                                    && filteredDeclaration.excludes(cap))) return LazyOptional.empty();
                    return nativeDispatcher.getCapability(cap, side);
                }
                if (cap != null && OrderedExecutionFeatures.crafting() && !isBound(cap)) {
                    ICapabilityProvider target = getOrBuildFiltered();
                    var declaration = filteredDeclaration;
                    if (declaration != null && declaration.excludes(cap)) return LazyOptional.empty();
                    return target.getCapability(cap, side);
                }
                return nativeDispatcher.getCapability(cap, side);
            } finally {
                scope.lookup = lookup;
            }
        }

        private boolean isBound(Capability<?> cap) {
            for (Capability<?> b : boundCaps) {
                if (b == cap) {
                    return true;
                }
            }
            return false;
        }

        private ICapabilityProvider getOrBuildFiltered() {
            ICapabilityProvider d = filteredDispatcher;
            if (d != null) {
                return d;
            }
            synchronized (this) {
                d = filteredDispatcher;
                if (d != null) {
                    return d;
                }
                BUILDING.set(Boolean.TRUE);
                try {
                    d = factory.apply(filteredSnapshot);
                } catch (RuntimeException | LinkageError ignored) {
                    d = null;
                } finally {
                    BUILDING.remove();
                }
                if (d == null) {
                    d = nativeDispatcher;
                }
                filteredDeclaration = CompiledCapabilityRoutes.forDispatcher(d);
                filteredDispatcher = d;
                return d;
            }
        }
    }
}
