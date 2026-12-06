package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKeyType;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeDirectionalTargetStorage;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import java.util.IdentityHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Mixin(targets = "appeng.helpers.patternprovider.PatternProviderTargetCache", remap = false)
public abstract class PatternProviderLazyTargetMixin {
    @Shadow @Final private IActionSource src;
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
            var target = wrapMeStorage(new AdvancedAeDirectionalTargetStorage(externalStorages));
            if (target instanceof MekanismPatternReceipt.Target owned) owned.aco$privateExternalComposite(src);
            cir.setReturnValue(target);
        }
    }
}
