package com.syaru.ae2craftingoptimizer.v3.api.v5;

import java.math.BigInteger;
import java.util.Optional;
import java.util.UUID;

/** Contract 3 of 4: Transactional Batch Target SPI (AE2 Machines, AAC, InsaneAE bulk). */
public interface AcoBatchTargetSpi {

    String id();

    int priority();

    AcoBatchAccountingMode accountingMode();

    default Optional<Object> resolveProviderOwnedTarget(final Object provider) {
        return Optional.empty();
    }

    boolean supports(Object provider, Object pattern, Object target);

    BigInteger limitExecutions(AcoBatchRequest request);

    Optional<AcoBatchPreparation> prepare(AcoBatchRequest request);

    AcoBatchReceipt commit(AcoBatchRequest request, AcoBatchPreparation preparation);

    default Optional<AcoBatchReceipt> queryReceipt(
            final Object target,
            final UUID transactionId,
            final String payloadDigest) {
        return Optional.empty();
    }

    default boolean acknowledgeReceipt(
            final Object target,
            final UUID transactionId,
            final String payloadDigest) {
        return true;
    }

    default boolean cancelTransaction(
            final Object target,
            final UUID transactionId,
            final String payloadDigest) {
        return false;
    }
}
