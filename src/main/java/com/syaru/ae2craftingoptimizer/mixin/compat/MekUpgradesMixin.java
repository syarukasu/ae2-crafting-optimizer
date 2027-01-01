package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.runtime.target.Changes;
import mekanism.api.Upgrade;
import mekanism.common.tile.base.TileEntityMekanism;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** An upgrade put in or taken out may change how much a machine's slots and tanks hold: noted as a change of its contents. */
@Mixin(value = TileEntityMekanism.class, remap = false)
public abstract class MekUpgradesMixin {
    @Inject(method = "recalculateUpgrades", at = @At("HEAD"), require = 1)
    void aco$upgradesChanging(Upgrade upgrade, CallbackInfo ci) {
        Changes changes = this instanceof Changes.Teller teller ? teller.aco$changes() : null;
        if (changes != null) {
            changes.note();
        }
    }
}
