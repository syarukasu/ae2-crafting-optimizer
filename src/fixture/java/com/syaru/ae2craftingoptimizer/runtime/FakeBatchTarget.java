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

/**
 * A contract 3 adapter for fixtures: it claims every provider, takes at most {@code accept} executions
 * and answers each commit with {@code state}, counting commits and acknowledgements.
 */
public final class FakeBatchTarget implements AcoBatchTargetSpi {
    private final String id;
    private final int priority;
    private BigInteger accept;
    private AcoBatchReceipt.State state = AcoBatchReceipt.State.RUNNING;
    private int commits;
    private int acks;

    public FakeBatchTarget(String id, int priority, long accept) {
        this.id = id;
        this.priority = priority;
        this.accept = BigInteger.valueOf(accept);
    }

    void answer(long accepted, AcoBatchReceipt.State receipt) {
        this.accept = BigInteger.valueOf(accepted);
        this.state = receipt;
    }

    int commits() {
        return commits;
    }

    int acks() {
        return acks;
    }

    @Override
    public String id() {
        return id;
    }

    @Override
    public int priority() {
        return priority;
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
        return accept;
    }

    @Override
    public Optional<AcoBatchPreparation> prepare(AcoBatchRequest request) {
        BigInteger taken = accept.min(request.offeredExecutions());
        return taken.signum() <= 0 ? Optional.empty() : Optional.of(new AcoBatchPreparation(
                request.transactionId(), taken, "digest-" + taken, Map.of(), Map.of(), null));
    }

    @Override
    public AcoBatchReceipt commit(AcoBatchRequest request, AcoBatchPreparation preparation) {
        commits++;
        return new AcoBatchReceipt(preparation.transactionId(), preparation.payloadDigest(), state, Map.of(), null);
    }

    @Override
    public boolean acknowledgeReceipt(Object target, UUID transactionId, String payloadDigest) {
        acks++;
        return true;
    }
}
