package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.helpers.InterfaceLogic;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = InterfaceLogic.class, remap = false)
public abstract class InterfacePlanStackReuseMixin {
    @Shadow @Final private GenericStack[] plannedWork;

    @Redirect(method = "updatePlan(I)V", at = @At(value = "NEW",
            target = "(Lappeng/api/stacks/AEKey;J)Lappeng/api/stacks/GenericStack;"), require = 0, allow = 3)
    private GenericStack aco$reuseUnchangedPlanStack(AEKey key, long amount, int slot) {
        // Reads, fuzzy matching and the signed difference have already run in AE2.
        if (key != null && ((Object) this).getClass() == InterfaceLogic.class) {
            GenericStack previous = plannedWork[slot];
            if (previous != null && previous.what() == key && previous.amount() == amount
                    && (key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class)
                    && ACOConfig.enableNativeExecutionQueries()) {
                return previous;
            }
        }
        return new GenericStack(key, amount);
    }
}
