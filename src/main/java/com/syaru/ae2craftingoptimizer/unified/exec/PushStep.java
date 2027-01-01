package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvDirectionalBatch;
import com.syaru.ae2craftingoptimizer.compat.advancedae.AdvDirectionalPort;
import com.syaru.ae2craftingoptimizer.compat.extendedae.MatrixBatchPort;
import com.syaru.ae2craftingoptimizer.compat.extendedae.TearCards;
import com.syaru.ae2craftingoptimizer.runtime.bulk.BulkPort;
import com.syaru.ae2craftingoptimizer.runtime.bulk.CraftingSlots;
import com.syaru.ae2craftingoptimizer.runtime.bulk.FullMark;
import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderBulk;
import com.syaru.ae2craftingoptimizer.runtime.bulk.Repeats;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;

/**
 * Step 1 of a slow-lane push: hands the copies one choice of inputs ({@link SlowInputs}) covers to one
 * provider through its {@link ProviderPort}, and records what went in the step's {@link PushReceipt}, also
 * when the provider throws. Step 2, the booking ({@link SlowInputs#finish}, energy, awaited outputs), reads
 * only the receipt.
 * <ul>
 *   <li>{@link ProviderPort#BULK}: the whole batch in one call ({@link ProviderBulk}), as {@code copies}
 *       calls of AE2's {@code pushPattern} would leave the provider.</li>
 *   <li>{@link ProviderPort#ADV_DIRECTIONAL}: the whole copies an AdvancedAE provider surely takes of a
 *       processing pattern (directional, or into the default faces) in one call ({@link AdvDirectionalBatch}); the
 *       copies after them go on per copy, as
 *       {@link ProviderPort#AE2}, from the provider's state after the batch.</li>
 *   <li>{@link ProviderPort#REPEAT}: the whole batch in one push of a provider without a limit ({@link Repeats}).</li>
 *   <li>{@link ProviderPort#MATRIX_BATCH}: the whole batch in one call of the ExtendedAE matrix
 *       ({@link MatrixBatchPort}), which reports every copy to the receipt as AE2's push per copy does; a
 *       choice the batch does not take (container items, substituted or other keys) goes on per copy.</li>
 *   <li>{@link ProviderPort#AE2} and {@link ProviderPort#MATRIX}: AE2's own {@code pushPattern} once per
 *       copy until it refuses, each copy with fresh per-slot inputs (a provider may keep them); only a
 *       pre-cache ExtendedAE matrix, which never keeps them, gets the step's reused rows.</li>
 * </ul>
 * A choice of variants of a processing pattern's inputs, which a tear card in one of its providers lets the slots take,
 * goes into no provider without one: AE2's push breaks off there, looking for the listed keys.
 * The choice's container items are asked of AE2 before a provider sees a copy, so that a recipe that throws
 * there pushes nothing. The executor took the inputs of every copy out of the job's inventory before; the
 * booking puts back what this push did not hand over.
 */
final class PushStep {
    /** The copies of a batch that go through a hooked provider's own push: the first and the last. */
    private static final long EDGES = 2L;
    private final SlowInputs slow;
    private final ProviderBulk bulk;
    private final PushReceipt receipt = new PushReceipt();
    private final BatchFeed feed;
    private MatrixRows matrix;
    /** Made at the first AdvancedAE push, so that no AdvancedAE class loads without it. */
    private AdvDirectionalBatch directional;

    PushStep(SlowInputs slow) {
        this.slow = slow;
        this.bulk = new ProviderBulk(slow.resolution().merged(), copies -> receipt.taken() > 0L || slow.reserve(copies));
        this.feed = new BatchFeed(receipt, slow.resolution());
    }

    /** What the last {@link #push} handed over. */
    PushReceipt receipt() {
        return receipt;
    }

    /** Whether the provider refused the next copy at the end of the last {@link #push}: asked again, it does so again. */
    boolean refused() {
        return receipt.refused();
    }

    /** Hands up to {@code copies} copies to {@code provider}; returns the copies it took. */
    long push(ICraftingProvider provider, IPatternDetails details, long copies, long tick) {
        receipt.begin(tick);
        return refusesVariants(provider, details) ? 0L
                : push(ProviderPort.slow(provider, details, tick), provider, details, copies, tick);
    }

    /** Whether {@code provider} is sure to take none of the step's choice now: nothing needs to leave the job for it. */
    boolean full(ICraftingProvider provider, IPatternDetails details, long tick, FullMark mark) {
        return provider instanceof BulkPort port && !TearCards.holds(provider)
                && port.aco$bulkFull(slow.resolution().merged(), details, tick, mark);
    }

    /** {@link #full} as the last push of the pattern left it, where its inputs are always the same. */
    static boolean stillFull(ICraftingProvider provider, IPatternDetails details, long tick, FullMark mark) {
        return provider instanceof BulkPort port && !TearCards.holds(provider) && port.aco$stillFull(details, tick, mark);
    }

    private boolean refusesVariants(ICraftingProvider provider, IPatternDetails details) {
        return PatternIds.loose(details) && !TearCards.holds(provider) && slow.resolution().varies(details);
    }

    private long push(ProviderPort port, ICraftingProvider provider, IPatternDetails details, long copies, long tick) {
        if (edged(port, provider, details)) {
            return edged(provider, details, copies, tick);
        }
        if (port == ProviderPort.BULK && provider instanceof BulkPort bulkPort) {
            return bulk(bulkPort, details, copies, tick);
        }
        if (port == ProviderPort.ADV_DIRECTIONAL) {
            return directionalPush(provider, details, copies, tick);
        }
        if (!slow.reserve(copies)) {
            return 0L;
        }
        return port == ProviderPort.REPEAT ? repeated(provider, details, copies) : copies(provider, details, copies, port);
    }

    private static boolean edged(ProviderPort port, ICraftingProvider provider, IPatternDetails details) {
        return port == ProviderPort.BULK && provider instanceof BulkPort bulkPort && bulkPort.aco$bulkEdged(details)
                || port == ProviderPort.ADV_DIRECTIONAL && provider instanceof AdvDirectionalPort adv
                && AdvDirectionalBatch.edged(adv);
    }

    /**
     * A batch into a provider whose push another mod hooks ({@code PushHooks.EDGED}): its first copy and its last through
     * the provider's own push, the hooks with it, those between in one call; what that call left goes on per copy.
     */
    private long edged(ICraftingProvider provider, IPatternDetails details, long copies, long tick) {
        if (!slow.reserve(copies)) {
            return 0L;
        }
        slow.resolution().resolveContainers();
        if (!one(provider, details, slow.resolution().counters(details.getInputs().length))) {
            return 0L;
        }
        if (copies > EDGES) {
            between(provider, details, copies - EDGES, tick);
        }
        return perCopy(provider, details, copies, ProviderPort.AE2);
    }

    private void between(ICraftingProvider provider, IPatternDetails details, long copies, long tick) {
        if (provider instanceof BulkPort port) {
            port.aco$bulkRepeated(details, bulk(port, details, copies, tick) - 1L);
        } else if (provider instanceof AdvDirectionalPort adv) {
            directional(adv, details, copies, tick);
            tell(adv, details);
        }
    }

    /**
     * An AdvancedAE directional push: the batch first, then AE2's push per copy from where it ended, unless the batch
     * left the provider closed (a shortfall queued, so its {@code pushPattern} refuses at its gate) or pushed every copy:
     * a push per copy then hands over nothing, and is not called.
     */
    private long directionalPush(ICraftingProvider provider, IPatternDetails details, long copies, long tick) {
        if (!slow.reserve(copies)) {
            return 0L;
        }
        if (provider instanceof AdvDirectionalPort adv) {
            directional(adv, details, copies, tick);
            if (receipt.taken() >= copies || !adv.aco$open(details)) {
                return receipt.taken();
            }
        }
        return copies(provider, details, copies, ProviderPort.AE2);
    }

    private void tell(AdvDirectionalPort port, IPatternDetails details) {
        if (directional != null) {
            directional.tell(port, details);
        }
    }

    /** The whole copies that surely fit, booked in the receipt; {@link #copies} pushes on from there. */
    private void directional(AdvDirectionalPort port, IPatternDetails details, long copies, long tick) {
        Resolution resolution = slow.resolution();
        resolution.resolveContainers();
        if (resolution.split()) {
            return;
        }
        if (directional == null) {
            directional = new AdvDirectionalBatch(resolution.merged());
        }
        Diag.count(Diag.Counter.ADV_DIRECTIONAL_BATCHES);
        try {
            directional.push(port, details, copies, tick);
        } finally {
            receipt.bulk(directional.delivered(), directional.stranded(), directional.reached());
        }
    }

    /** A read-only bulk probe may reject the offer; every real handover follows its reservation. */
    private long bulk(BulkPort port, IPatternDetails details, long copies, long tick) {
        slow.resolution().resolveContainers();
        Diag.count(Diag.Counter.BULK_PUSHES);
        try {
            long pushed = bulk.push(port, details, copies, tick);
            receipt.refused(pushed < copies);
            return pushed;
        } finally {
            receipt.bulk(bulk.pushed(), bulk.strandedCopies(), bulk.strandedKeys());
        }
    }

    /**
     * All copies in one push, but where the provider turns out not to have added them that way ({@link Repeats#opened}): the
     * others then go one by one, as into any provider.
     */
    private long repeated(ICraftingProvider provider, IPatternDetails details, long copies) {
        slow.resolution().resolveContainers();
        Diag.count(Diag.Counter.PATTERN_PUSHES);
        boolean returned = false;
        long taken = 0L;
        try {
            taken = Repeats.push(provider, details, slow.resolution().counters(details.getInputs().length), copies);
            returned = true;
        } finally {
            receipt.bulk(taken, returned ? 0L : Repeats.stranded(), Integer.MAX_VALUE);
        }
        return Repeats.opened() || taken == 0L ? taken : perCopy(provider, details, copies, ProviderPort.AE2);
    }

    private long copies(ICraftingProvider provider, IPatternDetails details, long copies, ProviderPort port) {
        slow.resolution().resolveContainers();
        long taken = port == ProviderPort.MATRIX_BATCH ? matrixBatch(provider, details, copies) : MatrixBatchPort.UNSUPPORTED;
        if (taken != MatrixBatchPort.UNSUPPORTED) {
            return taken;
        }
        return perCopy(provider, details, copies, port == ProviderPort.MATRIX_BATCH ? ProviderPort.unbatched(provider) : port);
    }

    /**
     * The matrix's batch, counted only when it took at least one copy; {@link MatrixBatchPort#UNSUPPORTED}
     * when it does not apply and the copies go on one by one.
     */
    private long matrixBatch(ICraftingProvider provider, IPatternDetails details, long copies) {
        if (!(provider instanceof MatrixBatchPort batch && details instanceof AECraftingPattern pattern)) {
            return MatrixBatchPort.UNSUPPORTED;
        }
        long taken = batch.aco$pushCopies(pattern, copies, feed.bind(pattern));
        if (taken > 0L) {
            Diag.count(Diag.Counter.MATRIX_BATCHES);
        }
        return taken;
    }

    private long perCopy(ICraftingProvider provider, IPatternDetails details, long copies, ProviderPort port) {
        Resolution resolution = slow.resolution();
        int slots = details.getInputs().length;
        MatrixRows rows = port == ProviderPort.MATRIX ? borrowRows(slots) : null;
        boolean took = true;
        while (took && receipt.taken() < copies) {
            took = one(provider, details, rows == null ? resolution.counters(slots) : resolution.refill(rows));
        }
        receipt.refused(!took);
        if (rows != null) {
            matrix = rows;
        }
        return receipt.taken();
    }

    private boolean one(ICraftingProvider provider, IPatternDetails details, KeyCounter[] inputs) {
        Diag.count(Diag.Counter.PATTERN_PUSHES);
        receipt.handing();
        boolean took = provider instanceof BulkPort port ? port.aco$push(details, inputs, receipt.tick())
                : provider.pushPattern(details, inputs);
        receipt.handed(took);
        return took;
    }

    /** The step's matrix rows for {@code slots} slots, out of the step while in use; null if unsupported. */
    private MatrixRows borrowRows(int slots) {
        MatrixRows owned = matrix != null && matrix.size() == slots ? matrix : new MatrixRows(slots);
        matrix = null;
        return owned.supported() ? owned : null;
    }

    /**
     * A {@link PushStep}'s side of a matrix batch ({@link ProviderPort#MATRIX_BATCH}): the step's one choice
     * of inputs ({@link Resolution}) and its receipt, which counts every copy as AE2's push per copy does.
     * Bound once per push; it allocates nothing but the input counters a matrix asks for.
     */
    static final class BatchFeed implements MatrixBatchPort.Feed {
        private final PushReceipt receipt;
        private final Resolution resolution;
        private CraftingSlots grid;
        private int slots;

        BatchFeed(PushReceipt receipt, Resolution resolution) {
            this.receipt = receipt;
            this.resolution = resolution;
        }

        /** The feed of one push of {@code pattern} from the step's current choice. */
        BatchFeed bind(AECraftingPattern pattern) {
            CraftingSlots layout = CraftingSlots.layout(pattern);
            grid = layout.plain() && resolution.exact(layout) ? layout : null;
            slots = pattern.getInputs().length;
            return this;
        }

        @Override
        public CraftingSlots exactGrid() {
            return grid;
        }

        @Override
        public boolean leavesContainers() {
            return !resolution.containers().isEmpty();
        }

        @Override
        public KeyCounter[] rows() {
            return resolution.counters(slots);
        }

        @Override
        public void handing() {
            Diag.count(Diag.Counter.PATTERN_PUSHES);
            receipt.handing();
        }

        @Override
        public void handed(boolean took) {
            receipt.handed(took);
        }
    }
}
