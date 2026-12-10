package com.syaru.ae2craftingoptimizer.unified;

/**
 * A crafting CPU block (an AE2 crafting unit, an Advanced AE quantum computer block), implemented by the
 * block entity mixins and called from {@code AENetworkBlockEntity.onChunkUnloaded}.
 */
public interface CpuBlock {
    /** The block's chunk unloads; it was saved just before. */
    void aco$chunkUnloaded();
}
