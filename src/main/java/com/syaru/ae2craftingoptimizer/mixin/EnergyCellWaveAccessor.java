package com.syaru.ae2craftingoptimizer.mixin;

import appeng.blockentity.networking.EnergyCellBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = EnergyCellBlockEntity.class, remap = false)
public interface EnergyCellWaveAccessor {
    @Accessor("neighborChangePending")
    boolean aco$isPowerNoticeQueued();
}
