package com.syaru.ae2craftingoptimizer.unified.exec;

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
 * booked and the exception logged; with no such receipt nothing is booked and the exception goes on. Should
 * the receipt itself throw, whether the batch committed is not known: {@link UnknownCommit} goes on, and the
 * caller hands nothing back (a committed batch given back would exist twice). An acknowledgement that throws
 * after a committed receipt leaves the batch committed: it is booked and the exception logged.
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
        acknowledge(entry, prepared);
        return true;
    }

    /** The batch committed: an acknowledgement that throws changes nothing of that, it is logged. */
    private static void acknowledge(BindingEntry entry, AcoBatchPreparation prepared) {
        try {
            entry.spiAdapter().acknowledgeReceipt(entry.spiTarget(), prepared.transactionId(), prepared.payloadDigest());
        } catch (RuntimeException failure) {
            LOG.error("ACO: batch target {} threw acknowledging a committed receipt; the batch stays booked",
                    entry.spiAdapter().id(), failure);
        }
    }

    private static AcoBatchReceipt commit(BindingEntry entry, AcoBatchRequest request, AcoBatchPreparation prepared) {
        try {
            return entry.spiAdapter().commit(request, prepared);
        } catch (RuntimeException failure) {
            AcoBatchReceipt receipt = receipt(entry, prepared, failure);
            if (!committed(receipt)) {
                throw failure;
            }
            LOG.error("ACO: batch target {} threw after committing; its receipt shows it committed, booked",
                    entry.spiAdapter().id(), failure);
            return receipt;
        }
    }

    /** The receipt of a commit that threw; {@link UnknownCommit} when asking for it throws too. */
    private static AcoBatchReceipt receipt(BindingEntry entry, AcoBatchPreparation prepared, RuntimeException failure) {
        try {
            return entry.spiAdapter().queryReceipt(entry.spiTarget(), prepared.transactionId(), prepared.payloadDigest())
                    .orElse(null);
        } catch (RuntimeException unreadable) {
            failure.addSuppressed(unreadable);
            throw new UnknownCommit(entry.spiAdapter().id(), failure);
        }
    }

    private static boolean committed(AcoBatchReceipt receipt) {
        return receipt != null && receipt.state() != AcoBatchReceipt.State.CANCELLED
                && receipt.state() != AcoBatchReceipt.State.QUARANTINED;
    }

    /** A commit threw and its receipt could not be read: the batch may or may not have committed. */
    static final class UnknownCommit extends RuntimeException {
        private static final long serialVersionUID = 1L;

        UnknownCommit(String adapter, RuntimeException failure) {
            super("batch target " + adapter + " threw committing and its receipt could not be read", failure);
        }
    }

    private static AcoBatchRequest request(BindingEntry entry, IPatternDetails details, Level level, long count) {
        if (details == null || count <= 0) {
            return null;
        }
        return new AcoBatchRequest(UUID.randomUUID(), level, entry.provider(), details, entry.spiTarget(),
                BigInteger.valueOf(count));
    }
}
