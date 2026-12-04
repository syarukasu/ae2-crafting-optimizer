package com.syaru.ae2craftingoptimizer.mekanism;

import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Set;
import mekanism.api.Action;
import mekanism.api.fluid.ExtendedFluidHandlerUtils;
import mekanism.api.fluid.ISidedFluidHandler;
import net.minecraft.core.Direction;
import net.minecraftforge.fluids.FluidStack;

/** Keeps sided permission, matching tank order and each native tank's acceptance. */
public final class OrderedFluidTransfer {
    private static final String PROXY = "mekanism.common.capabilities.proxy.ProxyFluidHandler";
    private static final String SIDED = "mekanism.api.fluid.ISidedFluidHandler";
    private static final String UTILS = "mekanism.api.fluid.ExtendedFluidHandlerUtils";

    private static final ClassValue<Boolean> USES_NATIVE_ORDER = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> handler) {
            if (!NativeOwners.VERIFIED) return false;
            try {
                return handler.getMethod("insertFluid", FluidStack.class, Direction.class, Action.class)
                        .getDeclaringClass() == ISidedFluidHandler.class;
            } catch (NoSuchMethodException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    };

    private OrderedFluidTransfer() {}

    public static boolean proxyClassMatches(String target) {
        return PROXY.equals(target) && matches(PROXY, "90f946330dc6b3bb1d2d1d35eb2262ce6232d3422f4551ed68269fa38898d4fd");
    }

    public static FluidStack insert(ISidedFluidHandler handler, FluidStack offered, Direction side, Action action) {
        return USES_NATIVE_ORDER.get(handler.getClass()) ? insertNative(handler, offered, side, action)
                : handler.insertFluid(offered, side, action);
    }

    static FluidStack insertNative(ISidedFluidHandler handler, FluidStack offered, Direction side, Action action) {
        int count = handler.getTanks(side);
        if (count <= 0) return offered;
        if (count == 1) return handler.insertFluid(0, offered, side, action);
        if (count > Long.SIZE) {
            return ExtendedFluidHandlerUtils.insert(offered, action, () -> count,
                    slot -> handler.getFluidInTank(slot, side),
                    (slot, stack, mode) -> handler.insertFluid(slot, stack, side, mode));
        }

        long matching = 0;
        long empty = 0;
        for (int slot = 0; slot < count; slot++) {
            var present = handler.getFluidInTank(slot, side);
            if (present.isEmpty()) empty |= 1L << slot;
            else if (present.isFluidEqual(offered)) matching |= 1L << slot;
        }
        var remaining = offered;
        while (matching != 0 || empty != 0) {
            int slot;
            if (matching != 0) {
                slot = Long.numberOfTrailingZeros(matching);
                matching &= matching - 1;
            } else {
                slot = Long.numberOfTrailingZeros(empty);
                empty &= empty - 1;
            }
            // Previous writes can change the tank or face. Resolve the live index on each call.
            remaining = handler.insertFluid(slot, remaining, side, action);
            if (remaining.isEmpty()) return FluidStack.EMPTY;
        }
        return remaining;
    }

    private static boolean matches(String name, String hash) {
        return OptionalAddonMixinContracts.matchesClass("mekanism", name.replace('.', '/') + ".class", hash);
    }

    private static final class NativeOwners {
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            if (!proxyClassMatches(PROXY)
                    || !matches(SIDED, "3109b0e83524824083a97d0fcc48d8bd92910df981d18bec910d2af39c128ea1")
                    || !matches(UTILS, "050a136785c26405c03ba4af759e6c9fbdbfc4c0f94f92f5090aef42bd63a93c")) return false;
            try {
                Class.forName(UTILS, false, OrderedFluidTransfer.class.getClassLoader());
            } catch (ClassNotFoundException | RuntimeException | LinkageError unavailable) {
                return false;
            }
            return ScopedTransformOwners.matchesSingleWovenMixin(PROXY,
                            "ae2_crafting_optimizer.mixins.json:OrderedFluidTransferMixin")
                    && ScopedTransformOwners.matchesPhysical(SIDED, Set.of(), Set.of())
                    && ScopedTransformOwners.matchesPhysical(UTILS, Set.of(), Set.of());
        }
    }
}
