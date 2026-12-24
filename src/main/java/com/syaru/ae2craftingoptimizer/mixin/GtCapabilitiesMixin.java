package com.syaru.ae2craftingoptimizer.mixin;

import com.gregtechceu.gtceu.api.capability.recipe.RecipeCapability;
import com.syaru.ae2craftingoptimizer.compat.machines.GtCapabilities;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.api.machine.trait.RecipeHandlerList", remap = false)
public abstract class GtCapabilitiesMixin {
    @Final
    @Shadow
    private Map<RecipeCapability<?>, ?> handlerMap;
    @Unique
    private GtCapabilities aco$previous;

    @Inject(method = "doesCapabilityBypassDistinct", at = @At("HEAD"), cancellable = true, require = 0)
    private void aco$capabilities(CallbackInfoReturnable<Boolean> result) {
        GtCapabilities choice = GtCapabilities.refresh(getClass(), handlerMap, aco$previous);
        aco$previous = choice;
        if (choice.supported()) {
            result.setReturnValue(choice.bypass());
        }
    }
}
