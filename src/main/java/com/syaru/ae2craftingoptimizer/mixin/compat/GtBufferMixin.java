package com.syaru.ae2craftingoptimizer.mixin.compat;

import com.syaru.ae2craftingoptimizer.compat.gtceu.GtBuffers;
import com.syaru.ae2craftingoptimizer.runtime.bulk.RepeatPort;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * GTCEu's ME pattern buffer, and those of add-ons that extend it, take many copies in one push ({@link GtBuffers}, {@code
 * GtBufferSlotMixin}). {@code compat.gtceu.bufferBatch=false} turns it off.
 */
@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine", remap = false)
public abstract class GtBufferMixin implements RepeatPort {
    @Override
    public boolean aco$repeats() {
        return GtBuffers.repeats(getClass());
    }
}
