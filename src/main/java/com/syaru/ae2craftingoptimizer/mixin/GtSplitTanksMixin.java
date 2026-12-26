package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.compat.gtceu.GtSplitTarget;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * A craft with more of a fluid than one tank of a GTCEu machine holds goes into several of them, whole or not yet ({@link
 * GtSplitTarget}); every other push is AE2's own. {@code compat.gtceu.splitTanks=false} turns it off.
 */
@Mixin(value = PatternProviderLogic.class, remap = false)
public abstract class GtSplitTanksMixin {
    @Shadow
    @Final
    private PatternProviderLogicHost host;

    /** The pattern being pushed; null outside a push. */
    @Unique
    private IPatternDetails aco$pushing;

    @Inject(method = "findAdapter", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$severalTanks(Direction side, CallbackInfoReturnable<PatternProviderTarget> cir) {
        cir.setReturnValue(GtSplitTarget.of(cir.getReturnValue(), host.getBlockEntity(), side));
    }

    @Inject(method = "pushPattern", at = @At("HEAD"), require = 1)
    private void aco$pushes(IPatternDetails details, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        aco$pushing = details;
    }

    @Inject(method = "pushPattern", at = @At("RETURN"), require = 1)
    private void aco$pushed(IPatternDetails details, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        aco$pushing = null;
    }

    @Inject(method = "adapterAcceptsAll", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$wholeOrNotYet(PatternProviderTarget target, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        if (target instanceof GtSplitTarget split && split.splits(aco$pushing)) {
            cir.setReturnValue(split.begins(inputs));
        }
    }
}
