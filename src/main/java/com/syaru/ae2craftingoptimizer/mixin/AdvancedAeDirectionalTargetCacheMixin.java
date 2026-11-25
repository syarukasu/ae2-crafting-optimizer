package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKeyType;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.AdvancedAeDirectionalTargetStorage;
import java.util.IdentityHashMap;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache", remap = false)
public abstract class AdvancedAeDirectionalTargetCacheMixin {
    @Shadow
    private PatternProviderTarget wrapMeStorage(MEStorage storage) {
        throw new AssertionError();
    }

    @Inject(method = "find(Lnet/minecraft/core/Direction;)Lappeng/helpers/patternprovider/PatternProviderTarget;",
            at = @At(value = "NEW", target = "(Ljava/util/Map;)Lappeng/me/storage/CompositeStorage;"),
            cancellable = true, locals = LocalCapture.CAPTURE_FAILSOFT, require = 0)
    private void aco$routeDirectionalInsert(Direction requestedSide, CallbackInfoReturnable<PatternProviderTarget> cir,
            Direction resolvedSide, MEStorage directStorage, IdentityHashMap<AEKeyType, MEStorage> externalStorages) {
        // This point is after every capability/strategy call and the native non-empty check.
        if (requestedSide != null && ACOConfig.enableCountedProcessingTransfers()) {
            cir.setReturnValue(wrapMeStorage(new AdvancedAeDirectionalTargetStorage(externalStorages)));
        }
    }
}
