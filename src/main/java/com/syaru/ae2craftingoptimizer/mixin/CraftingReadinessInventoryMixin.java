package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputReadiness;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(value = ListCraftingInventory.class, remap = false)
public abstract class CraftingReadinessInventoryMixin implements CraftingInputReadiness.Inventory {
    @Unique private volatile CraftingInputReadiness aco$inputReadiness;

    @Override
    public CraftingInputReadiness aco$readiness() {
        return aco$inputReadiness;
    }

    @Override
    public void aco$setReadiness(CraftingInputReadiness readiness) {
        aco$inputReadiness = readiness;
    }
}
