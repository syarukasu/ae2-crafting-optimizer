package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = {"appeng.helpers.patternprovider.PatternProviderLogic",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic"}, remap = false)
public abstract class PatternProviderInputIterationMixin {
    @Redirect(method = "adapterAcceptsAll",
            at = @At(value = "INVOKE", target = "Lappeng/api/stacks/KeyCounter;iterator()Ljava/util/Iterator;"),
            require = 0, allow = 1)
    private Iterator<Object2LongMap.Entry<AEKey>> aco$iterateLiveInputSlot(KeyCounter counter) {
        return KeyCounterEntryIterator.forCrafting(counter);
    }
}
