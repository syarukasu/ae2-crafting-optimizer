package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.pattern.AECraftingPattern;
import appeng.me.helpers.IGridConnectedBlockEntity;
import com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixBase;
import com.syaru.ae2craftingoptimizer.compat.MatrixBatch;
import com.syaru.ae2craftingoptimizer.compat.MatrixBatchPort;
import com.syaru.ae2craftingoptimizer.compat.MatrixFeed;
import com.syaru.ae2craftingoptimizer.compat.MatrixInputs;
import com.syaru.ae2craftingoptimizer.compat.MatrixViews;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

/**
 * Pre-cache matrix (before ExtendedAE 1.4.17): batch pushes ({@link MatrixBatch#push}). Its own
 * {@code pushPattern} is unchanged; this only exposes the gate that method runs before each copy.
 */
@Pseudo
@Mixin(targets = MatrixInputs.PROVIDER, remap = false)
public abstract class MatrixBatchMixin implements MatrixBatchPort, MatrixViews.Host {
    @Shadow
    @Final
    private List<IPatternDetails> patterns;

    @Override
    public boolean aco$batchReady() {
        return MatrixBatch.preCacheReady();
    }

    @Override
    public long aco$pushCopies(AECraftingPattern pattern, long copies, MatrixFeed feed) {
        return MatrixBatch.push(this, pattern, copies, feed);
    }

    @Override
    public boolean aco$accepts(IPatternDetails details) {
        Object self = this;
        return ((TileAssemblerMatrixBase) self).isFormed()
                && ((IGridConnectedBlockEntity) self).getMainNode().isActive() && patterns.contains(details);
    }

    @Override
    public MatrixViews.Cluster aco$cluster() {
        Object cluster = ((TileAssemblerMatrixBase) (Object) this).getCluster();
        return cluster instanceof MatrixViews.Cluster view ? view : null;
    }
}
