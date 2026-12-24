package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.compat.extendedae.EnergyAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "moakiee.support.EnergyCardRuntime", remap = false)
public abstract class EnergyCardLookupMixin {
    @Inject(method = "tryGetInstalledFromGetUpgrades", at = @At("HEAD"), cancellable = true, require = 0)
    private static void aco$missingUpgrades(Object owner, CallbackInfoReturnable<Integer> cir) {
        if (EnergyAccess.noUpgrades(owner)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "tryInvokeNoArg", at = @At("HEAD"), cancellable = true, require = 0)
    private static void aco$missingMethod(Object owner, String name, CallbackInfoReturnable<Object> cir) {
        if (EnergyAccess.noMethod(owner, name)) {
            cir.setReturnValue(null);
        }
    }

    @Inject(method = "tryGetField", at = @At("HEAD"), cancellable = true, require = 0)
    private static void aco$missingField(Object owner, String name, CallbackInfoReturnable<Object> cir) {
        if (EnergyAccess.noField(owner, name)) {
            cir.setReturnValue(null);
        }
    }
}
