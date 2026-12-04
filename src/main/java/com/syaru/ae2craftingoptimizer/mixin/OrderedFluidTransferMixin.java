package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.mekanism.OrderedFluidTransfer;
import mekanism.api.Action;
import mekanism.api.fluid.ISidedFluidHandler;
import net.minecraft.core.Direction;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.proxy.ProxyFluidHandler", remap = false)
public abstract class OrderedFluidTransferMixin {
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
