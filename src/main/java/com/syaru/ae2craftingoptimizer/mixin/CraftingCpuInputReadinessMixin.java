package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.inv.ICraftingInventory;
import com.syaru.ae2craftingoptimizer.access.ExactCraftingInventoryAccess;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputObservations;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputReadiness;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = CraftingCpuHelper.class, remap = false)
public abstract class CraftingCpuInputReadinessMixin {
    @Inject(method = "extractPatternInputs", at = @At("HEAD"), cancellable = true, require = 1)
    private static void aco$rejectAbsentFirstInput(IPatternDetails pattern, ICraftingInventory source, Level level,
            KeyCounter expected, KeyCounter containers, CallbackInfoReturnable<KeyCounter[]> cir) {
        if (!(source instanceof CraftingInputReadiness.Inventory access)
                || (source instanceof ExactCraftingInventoryAccess exact && exact.aco$hasExactCounts())) return;
        var readiness = access.aco$readiness();
        if (readiness != null && CraftingInputObservations.current(pattern, source, expected) == null
                && readiness.firstInputAbsent(pattern)) {
            // The native first slot would have no candidates and reinsert nothing.
            cir.setReturnValue(null);
        }
    }
}
