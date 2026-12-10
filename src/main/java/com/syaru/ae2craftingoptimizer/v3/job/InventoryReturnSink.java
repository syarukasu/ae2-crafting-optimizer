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
     */
    void returnToNetwork(int keyId, BigInteger amount);
}
