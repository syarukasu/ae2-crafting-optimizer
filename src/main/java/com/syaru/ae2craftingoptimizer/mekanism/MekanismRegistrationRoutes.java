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

/** Only receiver-owned registrations. Capability/configuration decisions are made on every call. */
public final class MekanismRegistrationRoutes {
    private static volatile boolean lookupVetoed;
    public interface Access {
        MekanismRegistrationRoutes aco$currentRegistrations();
        MekanismRegistrationRoutes aco$publishRegistrations();
        boolean aco$disabledByCurrentConfig(Capability<?> capability, Direction face, TransmissionType type);
        default boolean aco$hasNoChemicalConfig(TransmissionType type) { return false; }
        default boolean aco$hasNoProviderConfig(Capability<?> capability) { return false; }
        default long aco$directRegistrationRevision() { return -1; }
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
        private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
        private static final String CACHE = "mekanism.common.capabilities.CapabilityCache";
        private static final String TILE = "mekanism.common.tile.base.CapabilityTileEntity";
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            try {
                return OptionalAddonMixinContracts.matchesClass("forge",
                        "net/minecraftforge/common/capabilities/Capability.class",
                        "0dc5c3df4c942ae9fb00668a2336cbf93de31d8e3ae182b1cfea44da1f534c37")
                        && ScopedTransformOwners.matchesPhysical(Capability.class.getName(), Set.of(), Set.of())
                        && OptionalAddonMixinContracts.matchesClass("mekanism", CACHE.replace('.', '/') + ".class",
                                "a0ec206e5b64b5b89bee7400e2322f1708d0d217ec1600dcde02779413f08776")
                        && OptionalAddonMixinContracts.matchesClass("mekanism", TILE.replace('.', '/') + ".class",
                                "03dacce64e76aca1b761c963674da8f163185a62046fd0b770d274f0fcd45fd7")
                        && ScopedTransformOwners.matchesSingleWovenMixin(TILE, ACO + "MekanismRegisteredTileRouteMixin")
                        && (ScopedTransformOwners.matchesSingleWovenMixin(CACHE, ACO + "MekanismRegistrationCacheMixin")
                            || ScopedTransformOwners.matchesPhysical(CACHE, Set.of(ACO + "MekanismRegistrationCacheMixin"),
                                    Set.of(ACO + "MekanismRegistrationCacheMixin", ACO + "OrderedMekTransmissionMixin")));
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }

    }
}
