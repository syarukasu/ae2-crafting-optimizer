package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = CraftingCpuHelper.class, remap = false)
public abstract class CraftingCpuHelperEntryIterationMixin {
    @Redirect(method = {"calculatePatternPower", "reinjectPatternInputs"},
            at = @At(value = "INVOKE", target = "Lappeng/api/stacks/KeyCounter;iterator()Ljava/util/Iterator;"),
            require = 2, allow = 2)
    private static Iterator<Object2LongMap.Entry<AEKey>> aco$iterateCraftingSlot(KeyCounter counter) {
        return KeyCounterEntryIterator.forCrafting(counter);
    }
}
