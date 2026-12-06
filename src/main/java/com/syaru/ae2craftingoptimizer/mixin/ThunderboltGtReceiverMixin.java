package com.syaru.ae2craftingoptimizer.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets = "com.moakiee.thunderbolt.core.crafting.batch.BatchExecutor", remap = false)
public abstract class ThunderboltGtReceiverMixin {
}
