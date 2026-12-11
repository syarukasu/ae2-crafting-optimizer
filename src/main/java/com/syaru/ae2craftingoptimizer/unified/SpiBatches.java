package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import com.mojang.logging.LogUtils;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchPreparation;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchReceipt;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchRequest;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchTargetSpi;
import java.math.BigInteger;
import java.util.UUID;
import net.minecraft.world.level.Level;
import org.slf4j.Logger;

/**
 * Contract 3 on the v3 fast lane: whole batches handed to an add-on's provider-owned target. The
 * executor asks {@link #limit} first, then {@link #push} exactly that many; a push is all or nothing:
 * the adapter must prepare every offered execution and commit them, else nothing is booked. On a
 * committed batch the executor books it as any fast push (inputs leave the CPU inventory, energy is
 * charged, outputs are awaited as they come back through the network), and the receipt is acknowledged
 * at once, since that booking cannot fail; a receipt's ready outputs are informational, never inserted
 * a second time. A commit that throws is asked for its receipt: a batch the receipt shows committed is
 * booked and the exception logged; with no such receipt nothing is booked and the exception goes on.
 */
final class SpiBatches {
    private static final Logger LOG = LogUtils.getLogger();
    /** Returned by {@link #limitOrStale} when the adapter no longer supports the cached provider. */
    static final long STALE = -1L;

    private SpiBatches() {
    }

    /** How many of {@code maxBatch} executions the adapter's target takes now, 0 if none. */
    static long limit(BindingEntry entry, IPatternDetails details, Level level, long maxBatch) {
        AcoBatchRequest request = request(entry, details, level, maxBatch);
        BigInteger limit = request == null ? null : entry.spiAdapter().limitExecutions(request);
        return limit == null || limit.signum() <= 0 ? 0 : limit.min(BigInteger.valueOf(maxBatch)).longValue();
    }

    /** The executions taken now, 0 if full while still supported, or {@link #STALE} if unsupported. */
    static long limitOrStale(BindingEntry entry, IPatternDetails details, Level level, long maxBatch) {
        long limit = limit(entry, details, level, maxBatch);
        return limit == 0 && !stillSupported(entry, details) ? STALE : limit;
    }

    /** Whether the adapter still supports {@code details} on {@code entry}'s cached provider. */
    static boolean stillSupported(BindingEntry entry, IPatternDetails details) {
        return details != null && entry.spiAdapter().supports(entry.provider(), details, entry.spiTarget());
    }

    /** Whether the adapter prepared and committed all {@code batchCount} executions. */
    static boolean push(BindingEntry entry, IPatternDetails details, Level level, long batchCount) {
        AcoBatchRequest request = request(entry, details, level, batchCount);
        AcoBatchTargetSpi adapter = entry.spiAdapter();
        AcoBatchPreparation prepared = request == null ? null : adapter.prepare(request).orElse(null);
        if (prepared == null || prepared.acceptedExecutions().compareTo(request.offeredExecutions()) != 0) {
            return false;
        }
        AcoBatchReceipt receipt = commit(entry, request, prepared);
        if (!committed(receipt)) {
            return false;
        }
        adapter.acknowledgeReceipt(entry.spiTarget(), prepared.transactionId(), prepared.payloadDigest());
        return true;
    }

    private static AcoBatchReceipt commit(BindingEntry entry, AcoBatchRequest request, AcoBatchPreparation prepared) {
        try {
            return entry.spiAdapter().commit(request, prepared);
        } catch (RuntimeException failure) {
            AcoBatchReceipt receipt = entry.spiAdapter()
                    .queryReceipt(entry.spiTarget(), prepared.transactionId(), prepared.payloadDigest()).orElse(null);
            if (!committed(receipt)) {
                throw failure;
            }
            LOG.error("ACO: batch target {} threw after committing; its receipt shows it committed, booked",
                    entry.spiAdapter().id(), failure);
            return receipt;
        }
    }

    private static boolean committed(AcoBatchReceipt receipt) {
        return receipt != null && receipt.state() != AcoBatchReceipt.State.CANCELLED
                && receipt.state() != AcoBatchReceipt.State.QUARANTINED;
    }

    private static AcoBatchRequest request(BindingEntry entry, IPatternDetails details, Level level, long count) {
        if (details == null || count <= 0) {
            return null;
        }
        return new AcoBatchRequest(UUID.randomUUID(), level, entry.provider(), details, entry.spiTarget(),
                BigInteger.valueOf(count));
    }
}
