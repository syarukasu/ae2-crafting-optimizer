package com.syaru.ae2craftingoptimizer.mixin;

import org.spongepowered.asm.mixin.Mixin;

/** Supplies the Forge target to the plugin's guarded bytecode transformation. */
@Mixin(targets = "net.minecraft.nbt.CompoundTag", remap = false)
public abstract class CompoundTagCopyMixin {}
