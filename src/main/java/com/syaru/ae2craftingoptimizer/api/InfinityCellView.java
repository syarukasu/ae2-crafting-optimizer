package com.syaru.ae2craftingoptimizer.api;

import appeng.api.stacks.AEKey;
import java.math.BigInteger;
import java.util.Map;

/** An ExtendedAE Plus infinity cell, read through its cached {@code InfinityDataStorage}. */
public interface InfinityCellView {
    /** Exactly {@code extract(key, 1, SIMULATE) > 0} of the cell, without the UUID lookup. */
    boolean aco$holds(AEKey key);

    /** The stored BigInteger amount, {@link BigInteger#ZERO} when absent. */
    BigInteger aco$exactAmount(AEKey key);

    /** Diagnostics: the rows through the cell's own uncached lookup ({@code getCellStoredMap}). */
    Map<AEKey, BigInteger> aco$uncachedRows();
}
