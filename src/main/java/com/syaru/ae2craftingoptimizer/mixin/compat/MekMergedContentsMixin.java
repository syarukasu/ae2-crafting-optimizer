package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.runtime.target.Changes;
import mekanism.api.chemical.IChemicalTank;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** One chemical's side of Mekanism's merged tank: the tank it stands for notes the changes ({@link MekContentsMixin}). */
@Pseudo
@Mixin(targets = "mekanism.api.chemical.merged.ChemicalTankWrapper", remap = false)
public abstract class MekMergedContentsMixin implements Changes.Teller {
    @Shadow
    @Final
    private IChemicalTank<?, ?> internal;

    @Override
    public Changes aco$changes() {
        return internal instanceof Changes.Teller teller ? teller.aco$changes() : null;
    }

    @Override
    public void aco$tells(Changes changes) {
        if (internal instanceof Changes.Teller teller) {
            teller.aco$tells(changes);
        }
    }
}
