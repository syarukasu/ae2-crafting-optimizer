package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.inventories.InternalInventory;
import appeng.util.inv.AppEngInternalInventory;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "appeng.api.inventories.InternalInventoryIterator", remap = false)
public abstract class NativeInventoryIteratorMixin {
    @Unique private static volatile byte aco$ownership;
    @Unique private int aco$fixedSize = -1;

    @Redirect(method = "seekNext", at = @At(value = "INVOKE",
            target = "Lappeng/api/inventories/InternalInventory;size()I"), require = 0, allow = 1)
    private int aco$fixedSlotCount(InternalInventory inventory) {
        if (!OrderedExecutionFeatures.crafting()) {
            return inventory.size();
        }
        if (aco$fixedSize >= 0) {
            return aco$fixedSize;
        }
        if (!(inventory instanceof AppEngInternalInventory nativeInventory)
                || nativeInventory.getClass() != AppEngInternalInventory.class
                || !aco$ownsNativeIterator()) {
            return inventory.size();
        }
        // The native inventory is final on the iterator and the native backing list has fixed length.
        aco$fixedSize = nativeInventory.size();
        return aco$fixedSize;
    }

    @Unique
    private static boolean aco$ownsNativeIterator() {
        byte verdict = aco$ownership;
        if (verdict == 0) {
            try {
                verdict = ScopedTransformOwners.matchesPhysical(AppEngInternalInventory.class.getName(), Set.of(), Set.of())
                        && ScopedTransformOwners.matchesSingleWovenMixin("appeng.api.inventories.InternalInventoryIterator",
                                "ae2_crafting_optimizer.mixins.json:NativeInventoryIteratorMixin")
                        ? (byte) 1 : (byte) -1;
            } catch (RuntimeException | LinkageError unavailable) {
                verdict = -1;
            }
            aco$ownership = verdict;
        }
        return verdict > 0;
    }
}
