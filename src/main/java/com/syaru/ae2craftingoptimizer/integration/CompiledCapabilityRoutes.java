package com.syaru.ae2craftingoptimizer.integration;

import java.lang.invoke.MethodHandles;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ICapabilityProvider;

/** The domain of a ModernFix generated dispatcher, captured with its actual hidden class and capability values. */
public final class CompiledCapabilityRoutes {
    private static final String GENERATOR = "org.embeddedt.modernfix.forge.capability.CapabilityProviderDispatcherGenerator";
    private static final String ROW = GENERATOR + "$ProviderDispatch$";
    private static final ClassValue<Declaration> BY_CLASS = new ClassValue<>() {
        @Override protected Declaration computeValue(Class<?> type) { return new Declaration(); }
    };

    private CompiledCapabilityRoutes() {}

    public static void observe(MethodHandles.Lookup lookup, List<?> dispatches, List<?> resolved) {
        if (lookup == null || dispatches == null || resolved == null) return;
        Class<?> generated = lookup.lookupClass();
        Class<?> generator = generated.getNestHost();
        if (!generated.isHidden() || !lookup.hasFullPrivilegeAccess() || !GENERATOR.equals(generator.getName())
                || generator.getClassLoader() != CompiledCapabilityRoutes.class.getClassLoader()
                || !ICapabilityProvider.class.isAssignableFrom(generated)) return;
        Declaration declaration = BY_CLASS.get(generated);
        for (Object step : dispatches) {
            if (step == null) { declaration.vetoed = true; return; }
            Class<?> row = step.getClass();
            String name = row.getName();
            if (row.getNestHost() != generator || !(ROW + "Guarded").equals(name) && !(ROW + "Hash").equals(name)) {
                declaration.vetoed = true;
                return;
            }
        }
        Capability<?>[] capabilities = new Capability<?>[resolved.size()];
        for (int i = 0; i < capabilities.length; i++) {
            Object value = resolved.get(i);
            if (value == null || value.getClass() != Capability.class) { declaration.vetoed = true; return; }
            capabilities[i] = (Capability<?>) value;
        }
        declaration.publish(capabilities);
    }

    public static Declaration forDispatcher(ICapabilityProvider dispatcher) {
        if (!dispatcher.getClass().isHidden()) return null;
        Declaration result = BY_CLASS.get(dispatcher.getClass());
        return result.domain == null || result.vetoed ? null : result;
    }

    private record Domain(Capability<?>[] order, Set<Capability<?>> types) {
        private Domain(Capability<?>[] order) {
            this(order, capabilitySet(order));
        }

        private static Set<Capability<?>> capabilitySet(Capability<?>[] order) {
            var types = Collections.newSetFromMap(new IdentityHashMap<Capability<?>, Boolean>(order.length));
            Collections.addAll(types, order);
            return types;
        }
    }

    public static final class Declaration {
        private volatile Domain domain;
        private volatile boolean vetoed;

        private synchronized void publish(Capability<?>[] next) {
            if (vetoed) return;
            if (domain == null) {
                domain = new Domain(next);
                return;
            }
            var capabilities = domain.order();
            if (capabilities.length != next.length) { vetoed = true; return; }
            for (int i = 0; i < next.length; i++) {
                if (capabilities[i] != next[i]) { vetoed = true; return; }
            }
        }

        public boolean excludes(Capability<?> requested) {
            var declared = domain;
            return declared != null && !vetoed && requested != null && requested.getClass() == Capability.class
                    && !declared.types().contains(requested) && GeneratorOwner.VERIFIED && !vetoed;
        }
    }

    private static final class GeneratorOwner {
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            try {
                // Hash rows can call hashCode/equals on a key. Verify their actual inherited semantics.
                if (Capability.class.getMethod("hashCode").getDeclaringClass() != Object.class
                        || Capability.class.getMethod("equals", Object.class).getDeclaringClass() != Object.class) return false;
                var owners = Set.of("ae2_crafting_optimizer.mixins.json:OrderedModernDispatchMixin");
                return OptionalAddonMixinContracts.matchesClass("modernfix", GENERATOR.replace('.', '/') + ".class",
                        "d38841457bf134f0799463f06470ee573753426c3a9fa8e020e613424f39e273")
                        && ScopedTransformOwners.matchesPhysical(GENERATOR, owners, owners)
                        && ScopedTransformOwners.matchesPhysical(Capability.class.getName(), Set.of(), Set.of());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
