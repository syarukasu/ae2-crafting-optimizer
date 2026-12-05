package com.syaru.ae2craftingoptimizer.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity", remap = false)
public abstract class DirectPushGtLookupMixin {}
