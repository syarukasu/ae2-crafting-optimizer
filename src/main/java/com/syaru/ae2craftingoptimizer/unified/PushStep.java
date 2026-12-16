package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import com.syaru.ae2craftingoptimizer.api.CopyBatchPort;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.runtime.ProviderBulk;

/**
 * Step 1 of a slow-lane push: hands the copies one choice of inputs ({@link SlowInputs}) covers to one
 * provider through its {@link ProviderPort}, and records what went in the step's {@link PushReceipt}, also
 * when the provider throws. Step 2, the booking ({@link SlowInputs#finish}, energy, awaited outputs), reads
 * only the receipt.
 * <ul>
 *   <li>{@link ProviderPort#BULK}: the whole batch in one call ({@link ProviderBulk}), as {@code copies}
 *       calls of AE2's {@code pushPattern} would leave the provider.</li>
 *   <li>{@link ProviderPort#BATCH}: the copies the provider takes at once ({@link CopyBatchPort}), then its own
 *       {@code pushPattern} once per copy for the rest, as for {@link ProviderPort#AE2}.</li>
 *   <li>{@link ProviderPort#AE2} and {@link ProviderPort#MATRIX}: AE2's own {@code pushPattern} once per
 *       copy until it refuses, each copy with fresh per-slot inputs (a provider may keep them); only a
 *       pre-cache ExtendedAE matrix, which never keeps them, gets the step's reused rows.</li>
 * </ul>
 * The choice's container items are asked of AE2 before a provider sees a copy, so that a recipe that throws
 * there pushes nothing. The executor took the inputs of every copy out of the job's inventory before; the
 * booking puts back what this push did not hand over.
 */
final class PushStep {
    private final SlowInputs slow;
    private final ProviderBulk bulk;
    private final PushReceipt receipt = new PushReceipt();
    private MatrixRows matrix;

    PushStep(SlowInputs slow) {
        this.slow = slow;
        this.bulk = new ProviderBulk(slow.resolution().merged(), slow::reserve);
    }

    /** What the last {@link #push} handed over. */
    PushReceipt receipt() {
        return receipt;
    }

    /** Hands up to {@code copies} copies to {@code provider}; returns the copies it took. */
    long push(ICraftingProvider provider, IPatternDetails details, long copies, long tick) {
        receipt.reset();
        ProviderPort port = ProviderPort.slow(provider, details, tick);
        if (port == ProviderPort.BULK && provider instanceof BulkPort bulkPort) {
            return bulk(bulkPort, copies, tick);
        }
        if (!slow.reserve(copies)) {
            return 0L;
        }
        if (port == ProviderPort.BATCH && provider instanceof CopyBatchPort batchPort) {
            batch(batchPort, details, copies);
        }
        return copies(provider, details, copies, port);
    }

    /** One call for the copies the provider takes at once; a throw leaves the receipt where the batch stood. */
    private void batch(CopyBatchPort port, IPatternDetails details, long copies) {
        Resolution resolution = slow.resolution();
        resolution.resolveContainers();
        Diag.count(Diag.Counter.BULK_PUSHES);
        receipt.batched(port.aco$batchPush(details, resolution.merged(), copies, receipt));
    }

    /** A read-only bulk probe may reject the offer; every real handover follows its reservation. */
    private long bulk(BulkPort port, long copies, long tick) {
        slow.resolution().resolveContainers();
        Diag.count(Diag.Counter.BULK_PUSHES);
        try {
            return bulk.push(port, copies, tick);
        } finally {
            receipt.bulk(bulk.pushed(), bulk.strandedCopies(), bulk.strandedKeys());
        }
    }

    private long copies(ICraftingProvider provider, IPatternDetails details, long copies, ProviderPort port) {
        Resolution resolution = slow.resolution();
        resolution.resolveContainers();
        int slots = details.getInputs().length;
        MatrixRows rows = port == ProviderPort.MATRIX ? borrowRows(slots) : null;
        boolean took = true;
        while (took && receipt.taken() < copies) {
            took = one(provider, details, rows == null ? resolution.counters(slots) : resolution.refill(rows));
        }
        if (rows != null) {
            matrix = rows;
        }
        return receipt.taken();
    }

    private boolean one(ICraftingProvider provider, IPatternDetails details, KeyCounter[] inputs) {
        Diag.count(Diag.Counter.PATTERN_PUSHES);
        receipt.handing();
        boolean took = provider.pushPattern(details, inputs);
        receipt.handed(took);
        return took;
    }

    /** The step's matrix rows for {@code slots} slots, out of the step while in use; null if unsupported. */
    private MatrixRows borrowRows(int slots) {
        MatrixRows owned = matrix != null && matrix.size() == slots ? matrix : new MatrixRows(slots);
        matrix = null;
        return owned.supported() ? owned : null;
    }
}
