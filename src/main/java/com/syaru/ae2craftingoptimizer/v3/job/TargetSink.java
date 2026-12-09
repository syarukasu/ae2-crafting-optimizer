package com.syaru.ae2craftingoptimizer.v3.job;

import java.math.BigInteger;

/**
 * Where an awaited final output of a {@link UnifiedJob} goes, as AE2's {@code CraftingCpuLogic.insert}
 * hands it to the job's crafting link: a requester (export bus, interface, another mod's machine) takes
 * what it can and the rest continues into network storage. A job without a requester delivers nothing.
 */
@FunctionalInterface
public interface TargetSink {
    /** No requester: the whole final output continues into storage. */
    TargetSink NONE = (keyId, amount, simulate) -> BigInteger.ZERO;

    /**
     * Hands {@code amount} of the final output to the requester.
     *
     * @param keyId dense key id of the final output
     * @param amount positive amount the job awaited and now counts as arrived
     * @param simulate {@code true} for {@code Actionable.SIMULATE}: nothing changes
     * @return the amount the requester took (never more than {@code amount})
     */
    BigInteger deliver(int keyId, BigInteger amount, boolean simulate);
}
