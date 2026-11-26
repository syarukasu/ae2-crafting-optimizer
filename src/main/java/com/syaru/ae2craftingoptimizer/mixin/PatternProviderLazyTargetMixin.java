package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKeyType;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeDirectionalTargetStorage;
import java.util.IdentityHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Mixin(targets = "appeng.helpers.patternprovider.PatternProviderTargetCache", remap = false)
public abstract class PatternProviderLazyTargetMixin {
    @Shadow
    private PatternProviderTarget wrapMeStorage(MEStorage storage) {
        throw new AssertionError();
    }

    @Inject(method = "find()Lappeng/helpers/patternprovider/PatternProviderTarget;",
            at = @At(value = "NEW", target = "(Ljava/util/Map;)Lappeng/me/storage/CompositeStorage;"),
            cancellable = true, locals = LocalCapture.CAPTURE_FAILSOFT, require = 0, allow = 1)
    private void aco$deferExternalInventoryBuffers(CallbackInfoReturnable<PatternProviderTarget> cir,
            MEStorage directStorage, IdentityHashMap<AEKeyType, MEStorage> externalStorages) {
        // Capability checks and wrapper callbacks already ran. Keep AE2's original target and source.
        if (ACOConfig.enableCountedProcessingTransfers()) {
            cir.setReturnValue(wrapMeStorage(new AdvancedAeDirectionalTargetStorage(externalStorages)));
        }
    }
}
