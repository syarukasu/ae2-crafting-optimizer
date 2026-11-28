package com.syaru.ae2craftingoptimizer.integration.storage;

import com.syaru.ae2craftingoptimizer.integration.MekanismIngressProfile;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixins;

/** Other transformations at the original listing's get/add/set call sites need its original body. */
public final class InfinityListingOwners {
    private InfinityListingOwners() {}

    public static boolean supported() { return InfinitySourceRows.ENABLED && Applied.SUPPORTED; }

    public static boolean supportedForDelta(Class<?> cell) {
        if (!cell.getName().equals("com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory")) return false;
        // The earlier Mixin target list omits valid applied entries on the pinned launcher.
        // The optional profile can attest the loaded listing rather than guessing from that list.
        return MekanismIngressProfile.enabled("infinity")
                ? MekanismIngressProfile.verified(cell)
                : Applied.SUPPORTED;
    }

    private static final class Applied {
        private static final boolean SUPPORTED = inspect();
        private static boolean inspect() {
            try {
                var owners = Set.of("ExtendedAePlusBigIntegerCellListingMixin",
                        "ExtendedAePlusBigIntegerCellConsistencyMixin", "ExtendedAePlusBigIntegerCellInventoryAccessor");
                var applied = Mixins.getMixinsForClass("com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory");
                return !applied.isEmpty() && applied.stream().allMatch(mixin -> {
                    var name = mixin.getClassName();
                    return mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json")
                            && owners.contains(name.substring(name.lastIndexOf('.') + 1));
                });
            } catch (RuntimeException | LinkageError unavailable) { return false; }
        }
    }
}
