package com.syaru.ae2craftingoptimizer.access;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Map;
import net.minecraft.world.item.ItemStack;

/** Read-only raw long-map admission; does not expand GT's recipe stack views. */
public interface CountedPatternBufferSlot {
    long aco$countedHeadroom(Map<AEKey, BigInteger> inputs, long offered);

    default long aco$batchItemCapacity(ItemStack material, long units) { return 0; }

    /** One existing native row. Returns accepted recipe copies, never the offered amount. */
    default long aco$acceptBatchItem(ItemStack material, long units, long offered) { return 0; }
}
