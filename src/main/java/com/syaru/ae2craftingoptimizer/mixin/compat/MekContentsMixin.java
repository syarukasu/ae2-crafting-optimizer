package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.runtime.target.Changes;
import mekanism.api.chemical.BasicChemicalTank;
import mekanism.common.capabilities.fluid.BasicFluidTank;
import mekanism.common.inventory.slot.BasicInventorySlot;
import mekanism.common.tile.base.TileEntityMekanism;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A slot or tank that turned a push away notes its changes from then on ({@link Changes}), and so does its machine, which
 * hears of them too. Nothing is noted in a machine no provider pushes into.
 */
@Mixin(value = {BasicInventorySlot.class, BasicFluidTank.class, BasicChemicalTank.class, TileEntityMekanism.class}, remap = false)
public abstract class MekContentsMixin implements Changes.Teller {
    @Unique
    private Changes aco$changes;

    @Inject(method = "onContentsChanged", at = @At("HEAD"), require = 1)
    void aco$contentsChanging(CallbackInfo ci) {
        if (aco$changes != null) {
            aco$changes.note();
        }
    }

    @Override
    public Changes aco$changes() {
        return aco$changes;
    }

    @Override
    public void aco$tells(Changes changes) {
        aco$changes = changes;
    }
}
