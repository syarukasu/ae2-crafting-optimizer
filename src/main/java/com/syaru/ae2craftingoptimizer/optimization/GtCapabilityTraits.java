package com.syaru.ae2craftingoptimizer.optimization;

import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.items.IItemHandlerModifiable;

/** Selects the live GTm traits for one capability lookup. Nothing survives that lookup. */
public final class GtCapabilityTraits {
    private GtCapabilityTraits() {}

    public static List<IItemHandlerModifiable> items(List<MachineTrait> traits, Direction face) {
        return collect(traits, face, IItemHandlerModifiable.class);
    }

    public static List<IFluidHandler> fluids(List<MachineTrait> traits, Direction face) {
        return collect(traits, face, IFluidHandler.class);
    }

    private static <T> List<T> collect(List<MachineTrait> traits, Direction face, Class<T> type) {
        if (traits == null || traits.getClass() != ArrayList.class) {
            return traits.stream().filter(type::isInstance).filter(trait -> trait.hasCapability(face))
                    .map(type::cast).toList();
        }
        var result = new ArrayList<T>(4);
        // Match the list stream's bulk traversal. Its fail-fast check runs at the
        // same boundary even if a side callback changes the live traits list.
        ((List<?>) traits).spliterator().forEachRemaining(trait -> {
            if (type.isInstance(trait) && ((MachineTrait) trait).hasCapability(face)) result.add(type.cast(trait));
        });
        // Keep the native stream's immutable result type for the wrappers and their hooks.
        return result.stream().toList();
    }
}
