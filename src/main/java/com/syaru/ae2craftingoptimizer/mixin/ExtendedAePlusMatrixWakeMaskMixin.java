package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.access.MatrixPlusWakeMaskAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "com.extendedae_plus.content.matrix.CrafterCorePlusBlockEntity", remap = false)
public interface ExtendedAePlusMatrixWakeMaskMixin extends MatrixPlusWakeMaskAccess {
    @Override
    @Accessor("activeThreadMask")
    int aco$matrixPlusWakeMask();
}
