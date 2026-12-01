package com.syaru.ae2craftingoptimizer.optimization;

import com.syaru.ae2craftingoptimizer.integration.RouteWitness;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import java.util.Arrays;
import java.util.function.Function;
import net.minecraft.core.Direction;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import net.minecraftforge.common.util.LazyOptional;

public final class OrderedBalmDispatch {
    private static final ThreadLocal<Boolean> SCOPED = new ThreadLocal<>();
    private static final ThreadLocal<Boolean> BUILDING = new ThreadLocal<>();

    private OrderedBalmDispatch() {}

    public static boolean enter(boolean authorized) {
        boolean prev = Boolean.TRUE.equals(SCOPED.get());
        if (prev != authorized) {
            if (authorized) {
                SCOPED.set(Boolean.TRUE);
            } else {
                SCOPED.remove();
            }
        }
        return prev;
    }

    public static void leave(boolean previous) {
        boolean cur = Boolean.TRUE.equals(SCOPED.get());
        if (cur != previous) {
            if (previous) {
                SCOPED.set(Boolean.TRUE);
            } else {
                SCOPED.remove();
            }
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
        for (int i = 0; i < len; i++) {
            ICapabilityProvider p = providers[i];
            if (p != null) {
                Capability<?> cap = RouteWitness.eligible(p);
                if (cap != null) {
                    firstIdx = i;
                    firstCap = cap;
                    break;
                }
            }
        }
        if (firstIdx < 0) {
            return nativeDispatcher;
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

    private static final class DualDispatcher implements ICapabilityProvider {
        private final ICapabilityProvider nativeDispatcher;
        private final Function<ICapabilityProvider[], ICapabilityProvider> factory;
        private final Capability<?>[] boundCaps;
        private final ICapabilityProvider[] filteredSnapshot;
        private volatile ICapabilityProvider filteredDispatcher;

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
        }

        @Override
        public <T> LazyOptional<T> getCapability(Capability<T> cap, Direction side) {
            if (!Boolean.TRUE.equals(SCOPED.get())) {
                return nativeDispatcher.getCapability(cap, side);
            }
            boolean prev = enter(false);
            try {
                ICapabilityProvider target = (cap != null && OrderedExecutionFeatures.crafting() && !isBound(cap))
                    ? getOrBuildFiltered()
                    : nativeDispatcher;
                return target.getCapability(cap, side);
            } finally {
                leave(prev);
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
                filteredDispatcher = d;
                return d;
            }
        }
    }
}
