package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismFluidAdmission;
import java.util.List;
import java.util.function.Function;
import mekanism.api.IContentsListener;
import mekanism.api.fluid.IExtendedFluidTank;
import mekanism.common.capabilities.DynamicHandler;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.fluid.DynamicFluidHandler", remap = false)
public abstract class MekanismFluidInputPermissionMixin extends DynamicHandler<IExtendedFluidTank>
        implements MekanismFluidAdmission.Permission {
    protected MekanismFluidInputPermissionMixin(Function<Direction, List<IExtendedFluidTank>> containers,
            InteractPredicate extract, InteractPredicate insert, IContentsListener listener) {
        super(containers, extract, insert, listener);
    }

    @Override public boolean aco$allowsFluidInput(int slot, Direction side) {
        return canInsert.test(slot, side);
    }
}
