package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.security.IActionSource;
import appeng.api.storage.MEStorage;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.Slice;

@Pseudo
@Mixin(targets = "appeng.helpers.patternprovider.PatternProviderTargetCache", remap = false)
public abstract class ReceiptTargetFactoryMixin {
    @Shadow @Final private IActionSource src;
    @Shadow private PatternProviderTarget wrapMeStorage(MEStorage storage) { throw new AssertionError(); }

    @Redirect(method = "find", at = @At(value = "INVOKE", target =
            "Lappeng/helpers/patternprovider/PatternProviderTargetCache;wrapMeStorage(Lappeng/api/storage/MEStorage;)Lappeng/helpers/patternprovider/PatternProviderTarget;"),
            slice = @Slice(from = @At(value = "NEW", target = "appeng/me/storage/CompositeStorage")),
            require = 0, allow = 1)
    private PatternProviderTarget aco$markProviderOwnedStorage(@Coerce Object cache,
            MEStorage storage) {
        var target = wrapMeStorage(storage);
        if (target instanceof MekanismPatternReceipt.Target owned) owned.aco$privateExternalComposite(src);
        return target;
    }
}
