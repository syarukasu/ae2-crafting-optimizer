package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.KeyCounter;
import appeng.me.storage.ExternalStorageFacade;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.gtceu.GTCEuFluidStorageAccess;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler;
import net.minecraftforge.fluids.capability.templates.FluidTank;
import net.minecraftforge.registries.ForgeRegistries;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Mixin(targets = "appeng.me.storage.ExternalStorageFacade$FluidHandlerFacade", remap = false)
public abstract class ExternalFluidStorageSimulationMixin extends ExternalStorageFacade {
    @Shadow @Final private IFluidHandler handler;

    @Inject(method = "getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraftforge/fluids/capability/IFluidHandler;"
                    + "drain(Lnet/minecraftforge/fluids/FluidStack;"
                    + "Lnet/minecraftforge/fluids/capability/IFluidHandler$FluidAction;)"
                    + "Lnet/minecraftforge/fluids/FluidStack;"),
            cancellable = true, locals = LocalCapture.CAPTURE_FAILSOFT, require = 0, allow = 1)
    private void aco$appendSingleVanillaFluid(KeyCounter out, CallbackInfo ci, int slot, FluidStack stack) {
        if (!ACOConfig.enableExactBigIntegerInventorySnapshots() || !extractableOnly || slot != 0
                || stack == null || stack.getClass() != FluidStack.class
                || !aco$isExtractableSingleTank(stack) || stack.isEmpty()
                || stack.getAmount() <= 0 || stack.getTag() != null) {
            return;
        }
        var fluid = stack.getFluid();
        if (fluid != Fluids.WATER && fluid != Fluids.LAVA) return;
        var registry = ForgeRegistries.FLUIDS;
        var holder = registry.getDelegate(fluid).orElse(null);
        if (registry.getKey(fluid) == null || holder == null || !holder.isBound() || holder.value() != fluid) return;
        // The audited single-tank simulations only create nonempty copies here.
        // The scan publishes the original stack's key and amount, with no simulated result to expose.
        out.add(AEFluidKey.of(stack), stack.getAmount());
        ci.cancel();
    }

    @Unique
    private boolean aco$isExtractableSingleTank(FluidStack stack) {
        if (handler.getClass() == FluidTank.class) {
            var tank = (FluidTank) handler;
            return tank.getTanks() == 1 && tank.getFluid() == stack;
        }
        return handler.getClass().getName().equals("com.gregtechceu.gtceu.api.machine.trait.NotifiableFluidTank")
                && GTCEuFluidStorageAccess.isExtractableSingleTank(handler, stack);
    }
}
