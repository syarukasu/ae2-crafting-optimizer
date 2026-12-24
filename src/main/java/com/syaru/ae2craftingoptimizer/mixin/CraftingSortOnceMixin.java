package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * AE2 PR #9000 on 1.20.1: a key's crafting patterns are sorted once per change of its pattern set, not on every
 * {@code getCraftingFor}. AE2 sets {@code needsSorting} on every change and never clears it, so every lookup after
 * the first change sorts again. The flag is cleared as a sort begins, before the set is read: a change on another
 * thread meanwhile (crafting plans are calculated off the server thread) sets it again, so the next lookup sorts
 * again and never keeps a stale order. Applied only to a build of that shape ({@code SortOnceShape}).
 */
@Mixin(targets = "appeng.me.service.helpers.NetworkCraftingProviders$PatternsForKey", remap = false)
public abstract class CraftingSortOnceMixin {
    @Shadow
    private boolean needsSorting;

    @Inject(method = "sortPatterns", at = @At("HEAD"), require = 1)
    private void aco$sortOnce(CallbackInfo ci) {
        if (ForeignMixins.SortOnce.open()) {
            needsSorting = false;
        }
    }
}
