package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismFluidAdmission;
import com.syaru.ae2craftingoptimizer.mekanism.OrderedFluidTransfer;
import java.util.Set;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.fluid.ISidedFluidHandler;
import mekanism.common.capabilities.fluid.BasicFluidTank;
import mekanism.common.capabilities.fluid.DynamicFluidHandler;
import mekanism.common.capabilities.holder.IHolder;
import mekanism.common.capabilities.proxy.ProxyHandler;
import net.minecraft.core.Direction;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.proxy.ProxyFluidHandler", remap = false)
public abstract class OrderedFluidTransferMixin extends ProxyHandler implements MekanismFluidAdmission.Proxy {
    @Shadow @Final private ISidedFluidHandler fluidHandler;
    @Unique private static volatile boolean aco$fluidRoomVerified;

    protected OrderedFluidTransferMixin(Direction side, IHolder holder) { super(side, holder); }

    @Override public int aco$liveFluidRoom(FluidStack offered) {
        if (fluidHandler.getClass() != DynamicFluidHandler.class
                || !(fluidHandler instanceof MekanismFluidAdmission.Permission permission)) return -1;
        var handler = (DynamicFluidHandler) fluidHandler;
        if (readOnly || readOnlyInsert.getAsBoolean()) return 0;
        if (handler.getTanks(side) != 1) return -1;
        var tank = handler.getFluidTank(0, side);
        if (tank == null || tank.getClass() != BasicFluidTank.class
                || !(tank instanceof MekanismFluidAdmission.Tank reader)) return -1;
        if (!aco$fluidRoomVerified) {
            String config = "ae2_crafting_optimizer.mixins.json:";
            if (!ScopedTransformOwners.matchesSingleWovenMixin(BasicFluidTank.class.getName(), config + "MekanismFluidTankReadMixin")
                    || !ScopedTransformOwners.matchesSingleWovenMixin(DynamicFluidHandler.class.getName(), config + "MekanismFluidInputPermissionMixin")
                    || !ScopedTransformOwners.matchesPhysical(ProxyHandler.class.getName(), Set.of(), Set.of())) return -1;
            aco$fluidRoomVerified = true;
        }
        if (!permission.aco$allowsFluidInput(0, side)) return 0;
        return handler.getFluidTank(0, side) == tank
                ? reader.aco$fluidInputRoom(offered, AutomationType.EXTERNAL) : -1;
    }

    @Redirect(method = "insertFluid(Lnet/minecraftforge/fluids/FluidStack;Lmekanism/api/Action;)"
            + "Lnet/minecraftforge/fluids/FluidStack;", at = @At(value = "INVOKE", target =
            "Lmekanism/api/fluid/ISidedFluidHandler;insertFluid(Lnet/minecraftforge/fluids/FluidStack;"
            + "Lnet/minecraft/core/Direction;Lmekanism/api/Action;)Lnet/minecraftforge/fluids/FluidStack;"),
            require = 1, allow = 1)
    private FluidStack aco$selectNativeFluidTanks(ISidedFluidHandler handler, FluidStack offered,
            Direction side, Action action) {
        return OrderedExecutionFeatures.crafting() ? OrderedFluidTransfer.insert(handler, offered, side, action)
                : handler.insertFluid(offered, side, action);
    }
}
