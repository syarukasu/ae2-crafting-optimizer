package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.MekOutputs;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import mekanism.api.RelativeSide;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mekanism.common.tile.component.config.ConfigInfo", remap = false)
public abstract class MekOutputsMixin {
    @Shadow
    @Final
    private Map<DataType, ?> slotInfo;
    @Shadow
    @Final
    private Map<RelativeSide, DataType> sideConfig;
    @Shadow
    @Final
    private Supplier<Direction> facingSupplier;
    @Unique
    private MekOutputs aco$outputs;

    @Inject(method = "getSupportedDataTypes", at = @At("HEAD"), cancellable = true, require = 0)
    void aco$types(CallbackInfoReturnable<Set<DataType>> result) {
        MekOutputs cached = aco$outputs;
        if (cached == null || !cached.current(slotInfo)) {
            cached = new MekOutputs(slotInfo);
            aco$outputs = cached;
        }
        result.setReturnValue(cached.copy());
    }

    @Inject(method = "getSidesForData", at = @At("HEAD"), cancellable = true, require = 0)
    void aco$sides(DataType type, CallbackInfoReturnable<Set<Direction>> result) {
        if (type != null && ConfigInfo.class.equals(getClass())) {
            result.setReturnValue(MekOutputs.sides(sideConfig, facingSupplier.get(), type));
        }
    }
}
