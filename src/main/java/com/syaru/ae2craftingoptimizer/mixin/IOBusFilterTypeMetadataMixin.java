package com.syaru.ae2craftingoptimizer.mixin;

import appeng.parts.automation.IOBusPart;
import appeng.parts.automation.ImportBusPart;
import appeng.util.prioritylist.FuzzyPriorityList;
import appeng.util.prioritylist.IPartitionList;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.access.BusFilterTypeMetadata;
import net.minecraftforge.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = IOBusPart.class, remap = false)
public abstract class IOBusFilterTypeMetadataMixin {
    @Redirect(method = "getFilter", at = @At(value = "INVOKE",
            target = "Lappeng/util/prioritylist/IPartitionList$Builder;build()Lappeng/util/prioritylist/IPartitionList;"),
            require = 0)
    private IPartitionList aco$markBuiltFilter(IPartitionList.Builder builder) {
        IPartitionList filter = builder.build();
        if (filter instanceof BusFilterTypeMetadata metadata
                && (filter.getClass() == PrecisePriorityList.class || filter.getClass() == FuzzyPriorityList.class)
                && aco$ownsNativeFilter(((Object) this).getClass())) {
            metadata.aco$markNativeBusFilter();
        }
        return filter;
    }

    @Unique
    private static boolean aco$ownsNativeFilter(Class<?> bus) {
        if (bus == ImportBusPart.class) return true;
        if (bus.getSuperclass() != ImportBusPart.class
                || !bus.getName().equals("com.glodblock.github.extendedae.common.parts.PartExImportBus")) {
            return false;
        }
        // This release inherits the native filter and upgrade invalidation. Its bus rate is independent.
        var mods = ModList.get();
        return mods != null && mods.getModContainerById("expatternprovider")
                .map(container -> "1.20-1.4.20-forge".equals(container.getModInfo().getVersion().toString()))
                .orElse(false);
    }
}
