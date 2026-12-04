package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismInfusionAdmission;
import mekanism.common.capabilities.DynamicHandler;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.chemical.dynamic.DynamicChemicalHandler", remap = false)
public abstract class MekanismChemicalAdmissionPermissionMixin implements MekanismInfusionAdmission.Permission {
    @Shadow @Final private DynamicHandler.InteractPredicate canInsert;

    @Override
    public boolean aco$allowsChemicalInput(int tank, Direction side) {
        return canInsert.test(tank, side);
    }
}
