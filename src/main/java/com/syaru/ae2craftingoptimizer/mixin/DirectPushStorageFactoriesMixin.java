package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.stacks.AEKeyType;
import appeng.parts.automation.StackWorldBehaviors;
import appeng.util.CowMap;
import com.syaru.ae2craftingoptimizer.runtime.routing.ProviderSideTable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = StackWorldBehaviors.class, remap = false)
public abstract class DirectPushStorageFactoriesMixin {
    @Shadow @Final private static CowMap<AEKeyType, ExternalStorageStrategy.Factory> externalStorageStrategies;

    @Inject(method = "registerExternalStorageStrategy", at = @At("RETURN"), require = 1)
    private static void aco$publishFactoryRegistry(AEKeyType type, ExternalStorageStrategy.Factory factory, CallbackInfo ci) {
        ProviderSideTable.publishFactories(externalStorageStrategies);
    }
}
