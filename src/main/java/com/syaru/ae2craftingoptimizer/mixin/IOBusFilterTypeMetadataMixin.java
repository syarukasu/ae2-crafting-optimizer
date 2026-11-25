package com.syaru.ae2craftingoptimizer.mixin;

import appeng.parts.automation.IOBusPart;
import appeng.parts.automation.ImportBusPart;
import appeng.util.prioritylist.FuzzyPriorityList;
import appeng.util.prioritylist.IPartitionList;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.access.BusFilterTypeMetadata;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = IOBusPart.class, remap = false)
public abstract class IOBusFilterTypeMetadataMixin {
    @Redirect(method = "getFilter", at = @At(value = "INVOKE",
            target = "Lappeng/util/prioritylist/IPartitionList$Builder;build()Lappeng/util/prioritylist/IPartitionList;"),
            require = 0)
    private IPartitionList aco$markBuiltFilter(IPartitionList.Builder builder) {
        IPartitionList filter = builder.build();
        if (((Object) this).getClass() == ImportBusPart.class
                && filter instanceof BusFilterTypeMetadata metadata
                && (filter.getClass() == PrecisePriorityList.class || filter.getClass() == FuzzyPriorityList.class)) {
            metadata.aco$markNativeBusFilter();
        }
        return filter;
    }
}
