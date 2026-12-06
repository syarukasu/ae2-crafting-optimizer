package com.syaru.ae2craftingoptimizer.mekanism;

import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Set;
import mekanism.api.Action;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.ChemicalUtils;
import mekanism.api.chemical.ISidedChemicalHandler;
import net.minecraft.core.Direction;

/** Uses live native tank calls and keeps each operation's order and remainder. */
public final class OrderedChemicalTransfer {
    private static final String PROXY = "mekanism.common.capabilities.proxy.ProxyChemicalHandler";
    private static final String DYNAMIC = "mekanism.common.capabilities.chemical.dynamic.DynamicChemicalHandler";
    private static final ClassValue<Boolean> HANDLERS = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> handler) {
            var name = handler.getName();
            var digest = switch (name) {
                case DYNAMIC + "$DynamicGasHandler" -> "7d3da5184505902533cb05184ceab46fc0d306543acecd894b268af25c501647";
                case DYNAMIC + "$DynamicInfusionHandler" -> "6a4d402be02be9a6291633a012fb5b982f6339b3840e200163143fe51712e706";
                case DYNAMIC + "$DynamicPigmentHandler" -> "c0fb71e67b831b685e3cf043b3709681b785f27c332f4dec58bc8385bc0bbfd9";
                case DYNAMIC + "$DynamicSlurryHandler" -> "8d2d381446b97d49ad08ddde7b55d7a6300cb38cefef61d159957a1f8b887bbe";
                default -> null;
            };
            return digest != null && NativeOwners.VERIFIED && matches(name, digest)
                    && ScopedTransformOwners.matchesPhysical(name, Set.of(), Set.of());
        }
    };

    private OrderedChemicalTransfer() {}

    public static boolean proxyClassMatches(String name) {
        return PROXY.equals(name) && matches(PROXY, "a1bc15814a8cafe854c0652a325e113e88888d4dfe83645839d483f5401d9c14");
    }

    public static <C extends Chemical<C>, S extends ChemicalStack<C>> S insert(
            ISidedChemicalHandler<C, S> handler, S offered, Direction side, Action action) {
        if (!ownsNative(handler)) return handler.insertChemical(offered, side, action);
        return insertNative(handler, offered, side, action);
    }

    static <C extends Chemical<C>, S extends ChemicalStack<C>> S insertNative(
            ISidedChemicalHandler<C, S> handler, S offered, Direction side, Action action) {
        S empty = handler.getEmptyStack();
        int tanks = handler.getTanks(side);
        return insertNative(handler, offered, side, action, empty, tanks);
    }

    static boolean ownsNative(ISidedChemicalHandler<?, ?> handler) {
        return HANDLERS.get(handler.getClass());
    }

    static <C extends Chemical<C>, S extends ChemicalStack<C>> S insertNative(
            ISidedChemicalHandler<C, S> handler, S offered, Direction side, Action action, S empty, int tanks) {
        if (tanks <= 0) return offered;
        if (tanks == 1) return handler.insertChemical(0, offered, side, action);
        if (tanks > Long.SIZE) {
            return ChemicalUtils.insert(offered, action, empty, () -> tanks,
                    index -> handler.getChemicalInTank(index, side),
                    (index, stack, mode) -> handler.insertChemical(index, stack, side, mode));
        }

        long matching = 0;
        long vacant = 0;
        for (int index = 0; index < tanks; index++) {
            S present = handler.getChemicalInTank(index, side);
            if (present.isEmpty()) vacant |= 1L << index;
            else if (present.isTypeEqual(offered)) matching |= 1L << index;
        }
        S remaining = offered;
        while (matching != 0 || vacant != 0) {
            int index;
            if (matching != 0) {
                index = Long.numberOfTrailingZeros(matching);
                matching &= matching - 1;
            } else {
                index = Long.numberOfTrailingZeros(vacant);
                vacant &= vacant - 1;
            }
            // The previous insert can change the tank or side. Ask the live handler by index.
            remaining = handler.insertChemical(index, remaining, side, action);
            if (remaining.isEmpty()) return empty;
        }
        return remaining;
    }

    private static boolean matches(String name, String hash) {
        return OptionalAddonMixinContracts.matchesClass("mekanism", name.replace('.', '/') + ".class", hash);
    }

    private static final class NativeOwners {
        private static final String SIDED = "mekanism.api.chemical.ISidedChemicalHandler";
        private static final String UTILS = "mekanism.api.chemical.ChemicalUtils";
        private static final String PROXY_MIXIN = "ae2_crafting_optimizer.mixins.json:OrderedChemicalTransferMixin";
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            if (!proxyClassMatches(PROXY)
                    || !matches(SIDED, "995ded1d3d5e0954a5dd5afa737806c4f7eb201f5a82064c4abd335803ff1230")
                    || !matches(DYNAMIC, "3d091b63b0a1d5f6a4468a90279a9c04314abacc799cadefb96e5c4275aa4b54")
                    || !matches(UTILS, "f9789e7d7951f7cf6039fa0e5d49b8da316b27a92e9ab273a70b73e670eaba3f")) return false;
            try {
                Class.forName(UTILS, false, OrderedChemicalTransfer.class.getClassLoader());
            } catch (ClassNotFoundException | RuntimeException | LinkageError unavailable) {
                return false;
            }
            return ScopedTransformOwners.matchesSingleWovenMixin(PROXY, PROXY_MIXIN)
                    && ScopedTransformOwners.matchesPhysical(SIDED, Set.of(), Set.of())
                    && (ScopedTransformOwners.matchesPhysical(DYNAMIC, Set.of(), Set.of())
                        || ScopedTransformOwners.matchesSingleWovenMixin(DYNAMIC,
                                "ae2_crafting_optimizer.mixins.json:MekanismChemicalAdmissionPermissionMixin"))
                    && ScopedTransformOwners.matchesPhysical(UTILS, Set.of(), Set.of());
        }
    }
}
