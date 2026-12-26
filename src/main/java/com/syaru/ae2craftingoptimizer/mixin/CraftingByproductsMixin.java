package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.storage.AEKeyFilter;
import appeng.me.service.helpers.NetworkCraftingProviders;
import com.syaru.ae2craftingoptimizer.runtime.patterns.ByproductIndex;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * AE2 lists a pattern under its first output alone; here a network also lists it under everything else it makes
 * ({@link ByproductIndex}), after the patterns that make that first. {@code craftingByproducts=false} turns it off.
 */
@Mixin(value = NetworkCraftingProviders.class, remap = false)
public abstract class CraftingByproductsMixin {
    @Shadow
    @Final
    private Map<IPatternDetails, ? extends Iterable<ICraftingProvider>> craftingMethods;

    /** Null after the patterns changed, until it is asked; volatile, as planner threads ask too. */
    @Unique
    private volatile ByproductIndex aco$byproducts;

    @Unique
    private ByproductIndex aco$index() {
        ByproductIndex index = aco$byproducts;
        if (index == null) {
            index = new ByproductIndex(craftingMethods);
            aco$byproducts = index;
        }
        return index;
    }

    @Inject(method = {"addProvider", "removeProvider"}, at = @At("RETURN"), require = 2)
    private void aco$patternsChanged(IGridNode node, CallbackInfo ci) {
        aco$byproducts = null;
    }

    @Inject(method = "getCraftingFor", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$madeOnTheSide(AEKey what, CallbackInfoReturnable<Collection<IPatternDetails>> cir) {
        cir.setReturnValue(aco$index().withPatterns(what, cir.getReturnValue()));
    }

    @Inject(method = "getCraftables", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$craftables(AEKeyFilter filter, CallbackInfoReturnable<Set<AEKey>> cir) {
        cir.setReturnValue(aco$index().withKeys(cir.getReturnValue(), filter));
    }

    @Inject(method = "getCraftableKeys", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$craftableKeys(CallbackInfoReturnable<Set<AEKey>> cir) {
        cir.setReturnValue(aco$index().withKeys(cir.getReturnValue(), null));
    }

    @Inject(method = "getFuzzyCraftable", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$fuzzyCraftable(AEKey what, AEKeyFilter filter, CallbackInfoReturnable<AEKey> cir) {
        if (cir.getReturnValue() == null) {
            cir.setReturnValue(aco$index().fuzzy(what, filter));
        }
    }
}