package com.syaru.ae2craftingoptimizer.mekanism;

import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import mekanism.common.capabilities.resolver.ICapabilityResolver;
import mekanism.common.lib.transmitter.TransmissionType;
import net.minecraft.core.Direction;
import net.minecraftforge.common.capabilities.Capability;
import org.spongepowered.asm.mixin.Mixins;

/** Only receiver-owned registrations. Capability/configuration decisions are made on every call. */
public final class MekanismRegistrationRoutes {
    private static volatile boolean lookupVetoed;
    public interface Access {
        MekanismRegistrationRoutes aco$currentRegistrations();
        MekanismRegistrationRoutes aco$publishRegistrations();
        boolean aco$disabledByCurrentConfig(Capability<?> capability, Direction face, TransmissionType type);
        default boolean aco$hasNoChemicalConfig(TransmissionType type) { return false; }
        default boolean aco$hasNoProviderConfig(Capability<?> capability) { return false; }
    }

    public record Route(boolean guarded, boolean disabled, ICapabilityResolver resolver, TransmissionType type) {}
    private static final Route ABSENT = new Route(false, false, null, null);
    private final Thread owner = Thread.currentThread();
    private final IdentityHashMap<Capability<?>, Route> entries = new IdentityHashMap<>();

    public MekanismRegistrationRoutes(Map<Capability<?>, ICapabilityResolver> resolvers,
            Set<Capability<?>> disabled, Set<Capability<?>> conditional) {
        entries.putAll(DeclaredTransmissionTypes.fixedRoutes());
        resolvers.forEach((cap, resolver) -> entries.put(cap, new Route(false, false, resolver, route(cap).type())));
        disabled.forEach(cap -> markGuarded(cap, true));
        conditional.forEach(cap -> markGuarded(cap, false));
    }

    private void markGuarded(Capability<?> cap, boolean disabled) {
        var previous = route(cap);
        entries.put(cap, new Route(true, disabled || previous.disabled(), previous.resolver(), previous.type()));
    }

    public boolean onOwnerThread() {
        return owner == Thread.currentThread();
    }

    public Route route(Capability<?> cap) {
        return entries.getOrDefault(cap, ABSENT);
    }

    public static boolean ownsLookup() {
        if (Owners.VERIFIED) return true;
        lookupVetoed = true;
        return false;
    }

    public static boolean lookupVetoed() {
        return lookupVetoed;
    }

    private static final class Owners {
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            try {
                return OptionalAddonMixinContracts.matchesClass("forge",
                        "net/minecraftforge/common/capabilities/Capability.class",
                        "0dc5c3df4c942ae9fb00668a2336cbf93de31d8e3ae182b1cfea44da1f534c37")
                        && ScopedTransformOwners.matchesPhysical(Capability.class.getName(), Set.of(), Set.of())
                        && owns("mekanism.common.capabilities.CapabilityCache", "MekanismRegistrationCacheMixin")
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
