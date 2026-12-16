package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.api.CopyBatchPort;
import com.syaru.ae2craftingoptimizer.compat.GtBufferBatch;
import com.syaru.ae2craftingoptimizer.compat.GtBufferHost;
import com.syaru.ae2craftingoptimizer.compat.GtBufferPorts;
import com.syaru.ae2craftingoptimizer.runtime.CopyInputs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

/**
 * GTCEu's ME pattern buffer takes a batch of copies in one call ({@link CopyBatchPort}); everything is decided
 * in {@link GtBufferPorts} and {@link GtBufferBatch}. Its own {@code pushPattern} is not touched.
 */
@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine", remap = false)
public abstract class GtBufferBatchMixin implements CopyBatchPort, GtBufferHost {
    @Unique
    private GtBufferBatch aco$batch;

    @Override
    public boolean aco$batchReady(IPatternDetails details) {
        return GtBufferPorts.ready(this, details);
    }

    @Override
    public long aco$batchPush(IPatternDetails details, CopyInputs inputs, long copies, Progress progress) {
        if (aco$batch == null) {
            aco$batch = new GtBufferBatch(this);
        }
        return aco$batch.push(details, inputs, copies, progress);
    }
}
