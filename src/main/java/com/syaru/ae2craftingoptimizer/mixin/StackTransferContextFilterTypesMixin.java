package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.util.prioritylist.IPartitionList;
import com.syaru.ae2craftingoptimizer.access.BusFilterTypeMetadata;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "appeng.parts.automation.StackTransferContextImpl", remap = false)
public abstract class StackTransferContextFilterTypesMixin {
    @Redirect(method = "<init>", at = @At(value = "INVOKE",
            target = "Lappeng/util/prioritylist/IPartitionList;getItems()Ljava/lang/Iterable;"), require = 0)
    private Iterable<AEKey> aco$useNativeTypeRepresentatives(IPartitionList filter) {
        if (filter instanceof BusFilterTypeMetadata metadata && ACOConfig.enableNativeExecutionQueries()) {
            var representatives = metadata.aco$filterTypeRepresentatives();
            if (representatives != null) return representatives;
        }
        return filter.getItems();
    }
}
