package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.optimization.NativeProviderInputSet;
import java.util.HashSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class PatternProviderInputTypeSetMixin {
    // AE2 15.4.10 has exactly one HashSet allocation in this constructor: patternInputs.
    @Redirect(method = "<init>", at = @At(value = "NEW", target = "()Ljava/util/HashSet;"),
            require = 0, allow = 1)
    private HashSet<AEKey> aco$trackAdvertisedInputKinds() {
        return new NativeProviderInputSet();
    }
}
