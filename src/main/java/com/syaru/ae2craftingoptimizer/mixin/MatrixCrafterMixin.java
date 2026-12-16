package com.syaru.ae2craftingoptimizer.mixin;

import appeng.blockentity.AEBaseBlockEntity;
import com.glodblock.github.extendedae.common.me.CraftingThread;
import com.syaru.ae2craftingoptimizer.compat.MatrixViews;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** Pre-cache matrix: a crafter core's threads in its {@code pushJob} order, for a batch push. No behaviour change. */
@Pseudo
@Mixin(targets = "com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixCrafter",
        remap = false)
public abstract class MatrixCrafterMixin implements MatrixViews.Crafter {
    @Shadow
    @Final
    private CraftingThread[] threads;

    @Override
    public MatrixViews.Worker aco$freeThread() {
        for (CraftingThread thread : threads) {
            MatrixViews.Worker worker = MatrixViews.free(thread);
            if (worker != null) {
                return worker;
            }
        }
        return null;
    }

    @Override
    public void aco$changed() {
        ((AEBaseBlockEntity) (Object) this).saveChanges();
    }
}
