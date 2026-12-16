package com.syaru.ae2craftingoptimizer.mixin;

import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixCrafter;
import com.syaru.ae2craftingoptimizer.compat.MatrixViews;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/** Pre-cache matrix: the cluster's own crafter choice and refiling, for a batch push. No behaviour change. */
@Pseudo
@Mixin(targets = "com.glodblock.github.extendedae.common.me.matrix.ClusterAssemblerMatrix", remap = false)
public abstract class MatrixClusterMixin implements MatrixViews.Cluster {
    @Shadow
    private TileAssemblerMatrixCrafter getAvailableCrafter() {
        throw new AssertionError();
    }

    @Shadow
    public abstract void updateCrafter(TileAssemblerMatrixCrafter crafter);

    @Override
    public Object aco$crafter() {
        return getAvailableCrafter();
    }

    @Override
    public void aco$update(Object crafter) {
        updateCrafter((TileAssemblerMatrixCrafter) crafter);
    }
}
