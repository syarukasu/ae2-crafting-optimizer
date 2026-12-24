package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.mekanism.MekSides;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import mekanism.api.RelativeSide;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.holder.BasicHolder", remap = false)
public abstract class MekSlotsMixin<T> {
    @Final
    @Shadow
    private Map<RelativeSide, List<T>> directionalSlots;

    @Final
    @Shadow
    protected Supplier<Direction> facingSupplier;

    @Inject(method = "getSlots", at = @At("HEAD"), cancellable = true, require = 0)
    void aco$relativeSlots(Direction side, CallbackInfoReturnable<List<T>> result) {
        if (side != null && !directionalSlots.isEmpty()) {
            result.setReturnValue(MekSides.slots(directionalSlots, facingSupplier.get(), side));
        }
    }
}
