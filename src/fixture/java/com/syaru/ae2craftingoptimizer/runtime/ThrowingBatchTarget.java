package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchAccountingMode;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchPreparation;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchReceipt;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchRequest;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchTargetSpi;
import java.math.BigInteger;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** A contract 3 target whose commit throws; its receipt answers {@link #answer}, or nothing when null. */
final class ThrowingBatchTarget implements AcoBatchTargetSpi {
    private AcoBatchReceipt.State receipt;
    private int acks;
    private boolean commits;
    private boolean ackThrows;
    private boolean queryThrows;

    /**
     * How the next pushes go: {@code commits} commits without throwing; {@code ackThrows} throws acknowledging;
     * {@code queryThrows} throws asking for the receipt of a commit that threw.
     */
    void behave(boolean commits, boolean ackThrows, boolean queryThrows) {
        this.commits = commits;
        this.ackThrows = ackThrows;
        this.queryThrows = queryThrows;
    }

    /** What the receipt of a commit that threw shows, or null for no receipt. */
    void answer(AcoBatchReceipt.State state) {
        receipt = state;
    }

    /** The receipts acknowledged so far. */
    int acks() {
        return acks;
    }

    @Override
    public String id() {
        return "throwing";
    }

    @Override
    public int priority() {
        return 100;
    }

    @Override
    public AcoBatchAccountingMode accountingMode() {
        return AcoBatchAccountingMode.PER_LOGICAL_EXECUTION;
    }

    @Override
    public boolean supports(Object provider, Object pattern, Object target) {
        return provider != null && pattern != null;
    }

    @Override
    public BigInteger limitExecutions(AcoBatchRequest request) {
        return request.offeredExecutions();
    }

    @Override
    public Optional<AcoBatchPreparation> prepare(AcoBatchRequest request) {
        return Optional.of(new AcoBatchPreparation(request.transactionId(), request.offeredExecutions(),
                "digest", Map.of(), Map.of(), null));
    }

    @Override
    public AcoBatchReceipt commit(AcoBatchRequest request, AcoBatchPreparation preparation) {
        if (commits) {
            return new AcoBatchReceipt(preparation.transactionId(), preparation.payloadDigest(),
                    AcoBatchReceipt.State.READY, Map.of(), null);
        }
        throw new IllegalStateException("commit failed");
    }

    @Override
    public Optional<AcoBatchReceipt> queryReceipt(Object target, UUID transactionId, String payloadDigest) {
        if (queryThrows) {
            throw new IllegalStateException("receipt unreadable");
        }
        return receipt == null ? Optional.empty()
                : Optional.of(new AcoBatchReceipt(transactionId, payloadDigest, receipt, Map.of(), null));
    }

    @Override
    public boolean acknowledgeReceipt(Object target, UUID transactionId, String payloadDigest) {
        acks++;
        if (ackThrows) {
            throw new IllegalStateException("acknowledgement failed");
        }
        return true;
    }
}
