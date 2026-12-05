package com.syaru.ae2craftingoptimizer.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = {"com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity",
        "com.gregtechceu.gtceu.api.machine.trait.NotifiableItemStackHandler"}, remap = false)
public abstract class DirectPushGtLookupMixin {}
