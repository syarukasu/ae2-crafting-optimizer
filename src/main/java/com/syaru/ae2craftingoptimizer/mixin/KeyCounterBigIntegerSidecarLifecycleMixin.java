package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.ExactBigIntegerInventoryHookAccess;
import com.syaru.ae2craftingoptimizer.access.KeyCounterPrimaryGroupsAccess;
import com.syaru.ae2craftingoptimizer.engine.BigKeyCounterSidecars;
import it.unimi.dsi.fastutil.objects.Reference2ObjectMap;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** AE2がKeyCounterを再利用する時、前回集計のBigInteger Sidecarも同時に破棄する。 */
@Mixin(value = KeyCounter.class, remap = false)
public abstract class KeyCounterBigIntegerSidecarLifecycleMixin
        implements ExactBigIntegerInventoryHookAccess, KeyCounterPrimaryGroupsAccess {
    @Shadow @Final private Reference2ObjectMap<Object, ?> lists;

    @Override
    public boolean aco$hasPrimaryGroup(Object primaryKey) {
        return lists.containsKey(primaryKey);
    }

    @Inject(method = {"clear", "reset"}, at = @At("HEAD"), require = 2)
    private void aco$clearExactInventorySidecar(CallbackInfo ci) {
        BigKeyCounterSidecars.clear((KeyCounter) (Object) this);
    }
}
