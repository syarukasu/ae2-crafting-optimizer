package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.util.prioritylist.FuzzyPriorityList;
import appeng.util.prioritylist.IPartitionList;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.access.BusFilterTypeMetadata;
import java.util.HashSet;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = {PrecisePriorityList.class, FuzzyPriorityList.class}, remap = false)
public abstract class NativeBusFilterTypesMixin implements BusFilterTypeMetadata {
    @Unique private boolean aco$nativeBusFilter;
    @Unique private boolean aco$typesResolved;
    @Unique private List<AEKey> aco$typeRepresentatives;

    @Override
    public void aco$markNativeBusFilter() {
        aco$nativeBusFilter = true;
    }

    @Override
    public Iterable<AEKey> aco$filterItems() {
        var filter = (IPartitionList) (Object) this;
        if (!aco$nativeBusFilter) return filter.getItems();
        if (aco$typesResolved) {
            return aco$typeRepresentatives != null ? aco$typeRepresentatives : filter.getItems();
        }

        var items = filter.getItems();
        // Only inspect the replayable collection returned by the pinned native implementation.
        var representatives = items != null && items.getClass() == HashSet.class
                ? aco$resolveTypes(items) : null;
        aco$typeRepresentatives = representatives;
        aco$typesResolved = true;
        return representatives != null ? representatives : items;
    }

    @Unique
    private static @Nullable List<AEKey> aco$resolveTypes(Iterable<AEKey> items) {
        // The native builder owns this counter and the bus replaces the filter on a config change.
        AEKey item = null;
        AEKey fluid = null;
        for (var key : items) {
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
