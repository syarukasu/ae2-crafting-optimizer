package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.api.BulkPort;
import com.syaru.ae2craftingoptimizer.compat.MatrixInputs;
import com.syaru.ae2craftingoptimizer.runtime.Diag;
import com.syaru.ae2craftingoptimizer.runtime.ProviderBulk;

/**
 * Hands a slow-lane batch to one provider. A provider that is a {@link BulkPort} ready for the pattern
 * takes the whole batch in one call ({@link ProviderBulk}); any other provider, and a port whose
 * configuration a bulk push cannot stand for (blocking mode, a crafting lock, a crafting machine beside
 * it, another mod's provider), gets AE2's own {@code pushPattern} once per copy, each with fresh
 * per-slot inputs (a provider may keep them), until it refuses. The copies taken stay known when a
 * provider throws ({@link #taken}), so that they are booked all the same, and so does the part it was
 * handed for no copy taken ({@link #stranded}). The choice's container items are asked of AE2 before a
 * provider sees a copy, so that a recipe that throws there pushes nothing. The executor took the inputs
 * of every copy out of the job's inventory before; it puts back what this push did not hand over.
 */
final class SlowPush {
    private final ProviderBulk bulk;
    private final SlowInputs slow;
    private long taken;
    private boolean viaBulk;
    private boolean pending;
    private final MatrixRows[] scratch = new MatrixRows[AECraftingPattern.CRAFTING_GRID_SLOTS + 1];

    SlowPush(SlowInputs slow) {
        this.slow = slow;
        this.bulk = new ProviderBulk(slow.resolution().merged(), slow::reserve);
    }

    /** No push yet: {@link #taken} is 0. */
    void clear() {
        taken = 0L;
        viaBulk = false;
        pending = false;
    }

    /** The copies the last {@link #push} handed to its provider, also when the provider threw. */
    long taken() {
        return viaBulk ? bulk.pushed() : taken;
    }

    /**
     * The copies the provider was handed when the last {@link #push} threw, none of them taken: the copy
     * in {@code pushPattern}, or the copies of a bulk insert in flight. 0 when the push returned.
     */
    long stranded() {
        if (viaBulk) {
            return bulk.strandedCopies();
        }
        return pending ? 1L : 0L;
    }

    /**
     * How many stranded copies of the given key stay out of the CPU inventory. This includes every
     * key of a copy handed to {@code pushPattern}, as AE2 puts none back when it throws; a bulk insert's
     * keys begun.
     */
    long strandedAt(int index) {
        return viaBulk && index >= bulk.strandedKeys() ? 0L : stranded();
    }

    /** A read-only bulk probe may reject the offer. All real handovers require a successful reservation. */
    long push(ICraftingProvider provider, IPatternDetails details, long copies, long tick) {
        if (provider instanceof BulkPort port && port.aco$bulkReady(details, tick)) {
            slow.resolution().resolveContainers();
            Diag.count(Diag.Counter.BULK_PUSHES);
            viaBulk = true;
            return bulk.push(port, copies, tick);
        }
        return slow.reserve(copies) ? pushCopies(provider, details, copies) : 0L;
    }

    private long pushCopies(ICraftingProvider provider, IPatternDetails details, long copies) {
        Resolution resolution = slow.resolution();
        resolution.resolveContainers();
        int slots = details.getInputs().length;
        MatrixRows rows = borrow(provider, details, slots);
        boolean took = true;
        while (taken < copies && took) {
            Diag.count(Diag.Counter.PATTERN_PUSHES);
            KeyCounter[] inputs = rows == null ? resolution.counters(slots) : resolution.refill(rows);
            pending = true;
            took = provider.pushPattern(details, inputs);
            pending = false;
            taken += took ? 1L : 0L;
        }
        if (rows != null) {
            scratch[slots] = rows;
        }
        return taken;
    }

    private MatrixRows borrow(ICraftingProvider provider, IPatternDetails details, int slots) {
        if (details.getClass() != AECraftingPattern.class || !MatrixInputs.reusable(provider) || slots >= scratch.length) {
            return null;
        }
        MatrixRows owned = scratch[slots];
        scratch[slots] = null;
        if (owned == null) {
            owned = new MatrixRows(slots);
        }
        return owned.supported() ? owned : null;
    }
}
