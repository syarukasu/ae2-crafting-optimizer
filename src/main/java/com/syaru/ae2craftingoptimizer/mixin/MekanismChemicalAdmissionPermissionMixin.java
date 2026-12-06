package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismChemicalAdmission;
import java.util.List;
import java.util.function.Function;
import mekanism.api.IContentsListener;
import mekanism.common.capabilities.DynamicHandler;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.chemical.dynamic.DynamicChemicalHandler", remap = false)
public abstract class MekanismChemicalAdmissionPermissionMixin<T> extends DynamicHandler<T>
        implements MekanismChemicalAdmission.Permission {
    protected MekanismChemicalAdmissionPermissionMixin(Function<Direction, List<T>> containers,
            InteractPredicate canExtract, InteractPredicate canInsert, IContentsListener listener) {
        super(containers, canExtract, canInsert, listener);
    }

    @Override
    public boolean aco$allowsChemicalInput(int tank, Direction side) {
        return canInsert.test(tank, side);
    }
}
