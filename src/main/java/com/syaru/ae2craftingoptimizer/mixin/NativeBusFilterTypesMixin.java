package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.util.prioritylist.FuzzyPriorityList;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.access.BusFilterTypeMetadata;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = {PrecisePriorityList.class, FuzzyPriorityList.class}, remap = false)
public abstract class NativeBusFilterTypesMixin implements BusFilterTypeMetadata {
    @Shadow @Final private KeyCounter list;
    @Unique private boolean aco$nativeBusFilter;
    @Unique private boolean aco$typesResolved;
    @Unique private List<AEKey> aco$typeRepresentatives;

    @Override
    public void aco$markNativeBusFilter() {
        aco$nativeBusFilter = true;
    }

    @Override
    public @Nullable List<AEKey> aco$filterTypeRepresentatives() {
        if (!aco$nativeBusFilter) return null;
        if (!aco$typesResolved) {
            aco$typeRepresentatives = aco$resolveTypes();
            aco$typesResolved = true;
        }
        return aco$typeRepresentatives;
    }

    @Unique
    private @Nullable List<AEKey> aco$resolveTypes() {
        // The native builder owns this counter and the bus replaces the filter on a config change.
        AEKey item = null;
        AEKey fluid = null;
        for (var entry : list) {
            var key = entry.getKey();
            if (key != null && key.getClass() == AEItemKey.class) {
                if (item == null) item = key;
            } else if (key != null && key.getClass() == AEFluidKey.class) {
                if (fluid == null) fluid = key;
            } else {
                return null;
            }
        }
        if ((item != null && AEKeyType.items() == null) || (fluid != null && AEKeyType.fluids() == null)) {
            return null;
        }
        if (item == null) return fluid == null ? List.of() : List.of(fluid);
        return fluid == null ? List.of(item) : List.of(item, fluid);
    }
}
