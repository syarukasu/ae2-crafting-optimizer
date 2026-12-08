package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.InsertVersioned;
import com.syaru.ae2craftingoptimizer.runtime.PassContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** M4: insert version of a CPU inventory; the only method that adds to its list. */
@Mixin(value = ListCraftingInventory.class, remap = false)
public abstract class ListCraftingInventoryVersionMixin implements InsertVersioned {
    @Unique
    private long aco$version;

    @Override
    public long aco$insertVersion() {
        return aco$version;
    }

    @Inject(method = "insert", at = @At("HEAD"), require = 1)
    private void aco$inserting(AEKey what, long amount, Actionable mode, CallbackInfo ci) {
        aco$version += PassContext.versionStep(this, amount, mode);
    }
}
