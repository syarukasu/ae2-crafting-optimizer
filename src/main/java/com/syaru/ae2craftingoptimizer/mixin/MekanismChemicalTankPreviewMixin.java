package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.MekanismSlotMethodWitness;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismChemicalAdmission;
import java.util.function.BiPredicate;
import mekanism.api.AutomationType;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalTank;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "mekanism.api.chemical.BasicChemicalTank", remap = false)
public abstract class MekanismChemicalTankPreviewMixin<C extends Chemical<C>, S extends ChemicalStack<C>>
        implements IChemicalTank<C, S>, MekanismChemicalAdmission.Tank<S> {
    @Shadow @Final protected BiPredicate<C, AutomationType> canInsert;
    @Shadow protected abstract long getRate(AutomationType type);

    @Override
    public long aco$remainingAfterLivePreview(S offered, AutomationType automation) {
        if (MekanismSlotMethodWitness.usesTankOptimizer() && (offered.isEmpty() || getNeeded() <= 0)) {
            return offered.getAmount();
        }
        return aco$remainingAfterPreview(offered, automation);
    }

    @Override
    public long aco$remainingAfterPreview(S offered, AutomationType automation) {
        if (offered.isEmpty() || !isValid(offered) || !canInsert.test(offered.getType(), automation)) {
            return offered.getAmount();
        }
        long room = Math.min(getRate(automation), getNeeded());
        if (room <= 0 || !isEmpty() && !isTypeEqual(offered)) return offered.getAmount();
        long inserted = Math.min(offered.getAmount(), room);
        // Keep native stack construction and registry checks even on a zero remainder.
        return createStack(offered, offered.getAmount() - inserted).getAmount();
    }
}
