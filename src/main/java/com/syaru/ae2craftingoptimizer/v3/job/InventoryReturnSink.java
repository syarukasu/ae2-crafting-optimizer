package com.syaru.ae2craftingoptimizer.v3.job;

import java.math.BigInteger;

/**
 * Callback invoked when a {@link UnifiedJob} finishes or cancels and returns remaining items to the network.
 */
@FunctionalInterface
public interface InventoryReturnSink {

    /**
     * Returns {@code amount} of {@code keyId} back to network storage.
     *
     * @param keyId dense key ID
     * @param amount positive exact amount to return
     * @return the exact amount this sink now owns, between 0 and {@code amount}: what the network stored
     *     plus what the sink keeps for a later return (a job's leftovers); the rest stays with the caller
     */
    BigInteger returnToNetwork(int keyId, BigInteger amount);
}
