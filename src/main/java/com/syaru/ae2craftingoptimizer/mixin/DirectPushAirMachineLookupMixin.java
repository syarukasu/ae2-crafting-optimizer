package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.implementations.blockentities.ICraftingMachine;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(value = ICraftingMachine.class, remap = false)
public interface DirectPushAirMachineLookupMixin {}
