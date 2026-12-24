package com.syaru.ae2craftingoptimizer.mixin;

import appeng.blockentity.AEBaseBlockEntity;
import com.glodblock.github.extendedae.common.me.CraftingThread;
import com.syaru.ae2craftingoptimizer.compat.extendedae.MatrixViews;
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

    @Shadow
    public abstract int usedThread();

    @Override
    public int aco$used() {
        return usedThread();
    }

    @Override
    public int aco$freeFrom(int from) {
        for (int index = from; index < threads.length; index++) {
            if (MatrixViews.free(threads[index]) != null) {
                return index;
            }
        }
        return -1;
    }

    @Override
    public MatrixViews.Worker aco$thread(int index) {
        return (MatrixViews.Worker) (Object) threads[index];
    }

    @Override
    public void aco$changed() {
        ((AEBaseBlockEntity) (Object) this).saveChanges();
    }
}
