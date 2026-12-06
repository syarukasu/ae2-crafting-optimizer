package com.syaru.ae2craftingoptimizer.api.batch;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Map;

/** Opt-in: the native provider accepts scaled inputs without changing pattern semantics. */
public interface CountedPatternBatchTarget {
    /** False only when this route cannot batch the pattern, regardless of current headroom. */
    default boolean aco$supportsCountedPattern(IPatternDetails pattern) { return true; }

    /** The caller owns input extraction for unsupported patterns. */
    default boolean aco$extractsUnsupportedInputsNatively() { return false; }

    /** True if aggregating this receiver's ordinary deliveries preserves its observable callbacks. */
    default boolean aco$canCombineOrdinaryDelivery(IPatternDetails pattern) { return false; }

    /** Read live headroom without mutation. Return -1 when the contract cannot be certified. */
    long aco$countedExecutionLimit(IPatternDetails pattern, Map<AEKey, BigInteger> inputs, long offered);
}
