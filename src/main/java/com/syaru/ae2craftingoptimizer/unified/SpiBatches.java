package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchPreparation;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchReceipt;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchRequest;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoBatchTargetSpi;
import java.math.BigInteger;
import java.util.UUID;
import net.minecraft.world.level.Level;

/**
 * Contract 3 on the v3 fast lane: whole batches handed to an add-on's provider-owned target. The
 * executor asks {@link #limit} first, then {@link #push} exactly that many; a push is all or nothing:
 * the adapter must prepare every offered execution and commit them, else nothing is booked. On a
 * committed batch the executor books it as any fast push (inputs leave the CPU inventory, energy is
 * charged, outputs are awaited as they come back through the network), and the receipt is acknowledged
 * at once, since that booking cannot fail; a receipt's ready outputs are informational, never inserted
 * a second time.
 */
final class SpiBatches {
    private SpiBatches() {
    }

    /** How many of {@code maxBatch} executions the adapter's target takes now, 0 if none. */
    static long limit(BindingEntry entry, IPatternDetails details, Level level, long maxBatch) {
        AcoBatchRequest request = request(entry, details, level, maxBatch);
        BigInteger limit = request == null ? null : entry.spiAdapter().limitExecutions(request);
        return limit == null || limit.signum() <= 0 ? 0 : limit.min(BigInteger.valueOf(maxBatch)).longValue();
    }

    /** Whether the adapter prepared and committed all {@code batchCount} executions. */
    static boolean push(BindingEntry entry, IPatternDetails details, Level level, long batchCount) {
        AcoBatchRequest request = request(entry, details, level, batchCount);
        AcoBatchTargetSpi adapter = entry.spiAdapter();
        AcoBatchPreparation prepared = request == null ? null : adapter.prepare(request).orElse(null);
        if (prepared == null || prepared.acceptedExecutions().compareTo(request.offeredExecutions()) != 0) {
            return false;
        }
        AcoBatchReceipt receipt = adapter.commit(request, prepared);
        if (!committed(receipt)) {
            return false;
        }
        adapter.acknowledgeReceipt(entry.spiTarget(), prepared.transactionId(), prepared.payloadDigest());
        return true;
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
