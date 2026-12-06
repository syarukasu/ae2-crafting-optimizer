package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.optimization.GtReceiverProgram;
import com.syaru.ae2craftingoptimizer.optimization.GtReceiverRows;
import java.math.BigInteger;
import java.util.Map;
import net.minecraft.world.item.ItemStack;

/** Read-only raw long-map admission; does not expand GT's recipe stack views. */
public interface CountedPatternBufferSlot {
    long aco$countedHeadroom(Map<AEKey, BigInteger> inputs, long offered);

    default long aco$batchItemCapacity(ItemStack material, long units) { return 0; }

    /** One existing native row. Returns accepted recipe copies, never the offered amount. */
    default long aco$acceptBatchItem(ItemStack material, long units, long offered) { return 0; }

    default boolean aco$canUseReceiverProgram() { return false; }
    default long aco$receiverProgramCapacity(GtReceiverProgram offer) { return 0; }
    default long aco$acceptReceiverProgram(GtReceiverProgram.Prepared offer, long offered) { return 0; }

    default GtReceiverRows.ResidentWrite aco$stageOrdinaryWaves(GtReceiverProgram offer) { return null; }
    default void aco$finishOrdinaryWaves() {}
}
