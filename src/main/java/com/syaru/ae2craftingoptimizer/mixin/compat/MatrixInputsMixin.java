package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.extendedae.MatrixViews;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/** Marker only. No changes to the matrix's power, output buffers or thread scheduling. */
@Pseudo
@Mixin(targets = MatrixViews.Inputs.PROVIDER, remap = false)
public abstract class MatrixInputsMixin implements MatrixViews.Inputs {
}
