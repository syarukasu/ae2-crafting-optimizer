package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.crafting.ICraftingProvider;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.compat.MatrixBatch;
import com.syaru.ae2craftingoptimizer.compat.MatrixBatchPort;
import com.syaru.ae2craftingoptimizer.compat.MatrixFeed;
import com.syaru.ae2craftingoptimizer.compat.MatrixInputs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Cached matrix (ExtendedAE 1.4.17 and later): batch pushes through its own {@code pushPattern} per copy,
 * with input counters reused while its recipe cache leaves them unread ({@link MatrixBatch#reuse}).
 */
@Pseudo
@Mixin(targets = MatrixInputs.PROVIDER, remap = false)
public abstract class MatrixNativeBatchMixin implements MatrixBatchPort {
    @Override
    public boolean aco$batchReady() {
        return MatrixBatch.nativeReady();
    }

    @Override
    public long aco$pushCopies(AECraftingPattern pattern, long copies, MatrixFeed feed) {
        return MatrixBatch.reuse((ICraftingProvider) (Object) this, pattern, copies, feed);
    }
}
