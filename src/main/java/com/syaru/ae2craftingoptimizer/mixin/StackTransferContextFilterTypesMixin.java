package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.energy.IEnergySource;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.util.prioritylist.DefaultPriorityList;
import appeng.util.prioritylist.IPartitionList;
import com.syaru.ae2craftingoptimizer.access.BusFilterTypeMetadata;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import java.util.HashSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "appeng.parts.automation.StackTransferContextImpl", remap = false)
public abstract class StackTransferContextFilterTypesMixin {
    @Unique private static final HashSet<AEKeyType> ACO$DEFAULT_KEY_TYPES = new HashSet<>();

    @Redirect(method = "<init>", at = @At(value = "NEW", target = "()Ljava/util/HashSet;"), require = 0)
    private HashSet<AEKeyType> aco$shareEmptyDefaultTypes(IStorageService storage, IEnergySource energy,
            IActionSource source, int operations, IPartitionList filter) {
        // This exact singleton's original getItems() is always empty. No constructor add can run.
        if (filter == DefaultPriorityList.INSTANCE && ACOConfig.enableNativeExecutionQueries()) {
            return ACO$DEFAULT_KEY_TYPES;
        }
        return new HashSet<>();
    }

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
