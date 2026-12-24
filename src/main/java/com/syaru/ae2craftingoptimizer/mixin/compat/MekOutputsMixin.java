package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.mekanism.MekOutputs;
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
        if (ConfigInfo.class.equals(getClass())) {
            aco$outputs = MekOutputs.refresh(aco$outputs, slotInfo);
            result.setReturnValue(aco$outputs.copy());
        }
    }

    @Inject(method = "getSidesForData", at = @At("HEAD"), cancellable = true, require = 0)
    void aco$sides(DataType type, CallbackInfoReturnable<Set<Direction>> result) {
        Direction facing = facingSupplier.get();
        if (MekOutputs.answers(getClass(), ConfigInfo.class, type, facing)) {
            result.setReturnValue(MekOutputs.sides(sideConfig, facing, type));
        }
    }
}
