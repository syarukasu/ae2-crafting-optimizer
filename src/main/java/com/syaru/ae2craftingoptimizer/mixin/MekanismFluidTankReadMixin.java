package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismFluidAdmission;
import java.util.function.BiPredicate;
import mekanism.api.AutomationType;
import mekanism.api.fluid.IExtendedFluidTank;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.fluid.BasicFluidTank", remap = false)
public abstract class MekanismFluidTankReadMixin implements IExtendedFluidTank, MekanismFluidAdmission.Tank {
    @Shadow @Final protected BiPredicate<FluidStack, AutomationType> canInsert;
    @Shadow protected FluidStack stored;
    @Shadow protected abstract int getRate(AutomationType automation);

    @Override public int aco$fluidInputRoom(FluidStack offered, AutomationType automation) {
        if (offered.isEmpty() || !isFluidValid(offered) || !canInsert.test(offered, automation)) return 0;
        int available = Math.min(getRate(automation), getNeeded());
        return available <= 0 || !isEmpty() && !stored.isFluidEqual(offered) ? 0 : available;
    }
}
