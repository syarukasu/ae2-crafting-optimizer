package com.syaru.ae2craftingoptimizer.mixin;

import appeng.crafting.inv.ICraftingInventory;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.access.NativeCraftingExecutionOwner;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** AdvancedAE owns scheduling, stock, power, job accounting, and notifications. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvancedAeCraftingCpuExecutionMixin implements NativeCraftingExecutionOwner {
    @Shadow private ExecutingCraftingJob job;
    @Shadow @Final private ListCraftingInventory inventory;

    @Override
    public Object aco$getExecutingJob() {
        return job;
    }

    @Override
    public ICraftingInventory aco$getCraftingInventory() {
        return inventory;
    }
}
