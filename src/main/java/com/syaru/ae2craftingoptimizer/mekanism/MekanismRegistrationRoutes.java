package com.syaru.ae2craftingoptimizer.mekanism;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import mekanism.common.capabilities.resolver.ICapabilityResolver;
import net.minecraftforge.common.capabilities.Capability;
import org.spongepowered.asm.mixin.Mixins;

/** Only receiver-owned registrations. Capability/configuration decisions are made on every call. */
public final class MekanismRegistrationRoutes {
    public interface Access {
        MekanismRegistrationRoutes aco$currentRegistrations();
        MekanismRegistrationRoutes aco$publishRegistrations();
    }

    public record Route(boolean guarded, ICapabilityResolver resolver) {}
    private static final Route ABSENT = new Route(false, null);
    private final Thread owner = Thread.currentThread();
    private final boolean hasRegisteredGuards;
    private final IdentityHashMap<Capability<?>, Route> entries = new IdentityHashMap<>();

    public MekanismRegistrationRoutes(Map<Capability<?>, ICapabilityResolver> resolvers,
            Set<Capability<?>> disabled, Set<Capability<?>> conditional) {
        hasRegisteredGuards = !disabled.isEmpty() || !conditional.isEmpty();
        resolvers.forEach((cap, resolver) -> entries.put(cap, new Route(false, resolver)));
        disabled.forEach(this::markGuarded);
        conditional.forEach(this::markGuarded);
    }

    private void markGuarded(Capability<?> cap) {
        entries.put(cap, new Route(true, route(cap).resolver()));
    }

    public boolean onOwnerThread() {
        return owner == Thread.currentThread();
    }

    public boolean isGuarded(Capability<?> cap) {
        return hasRegisteredGuards && route(cap).guarded();
    }

    public Route route(Capability<?> cap) {
        return entries.getOrDefault(cap, ABSENT);
    }

    public static boolean ownsLookup() {
        return Owners.VERIFIED;
    }

    private static final class Owners {
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            try {
                return owns("mekanism.common.capabilities.CapabilityCache", "MekanismRegistrationCacheMixin")
                        && owns("mekanism.common.tile.base.CapabilityTileEntity", "MekanismRegisteredTileRouteMixin");
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }

        private static boolean owns(String target, String expected) {
            var mixins = Mixins.getMixinsForClass(target);
            String prefix = "com.syaru.ae2craftingoptimizer.mixin.";
            String required = prefix + expected;
            boolean seen = false;
            for (var mixin : mixins) {
                if (!"ae2_crafting_optimizer.mixins.json".equals(mixin.getConfig().getName())) return false;
                if (required.equals(mixin.getClassName())) seen = true;
                else if (!"MekanismRegistrationCacheMixin".equals(expected)
                        || !(prefix + "OrderedMekTransmissionMixin").equals(mixin.getClassName())) return false;
            }
            return seen;
        }
    }
}
