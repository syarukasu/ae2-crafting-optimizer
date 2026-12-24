package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AECraftingPattern;
import com.syaru.ae2craftingoptimizer.compat.extendedae.MatrixBatchPort;
import com.syaru.ae2craftingoptimizer.runtime.bulk.CraftingSlots;
import com.syaru.ae2craftingoptimizer.v3.core.Diag;

/**
 * A {@link PushStep}'s side of a matrix batch ({@link ProviderPort#MATRIX_BATCH}): the step's one choice
 * of inputs ({@link Resolution}) and its receipt, which counts every copy as AE2's push per copy does.
 * Bound once per push; it allocates nothing but the input counters a matrix asks for.
 */
final class BatchFeed implements MatrixBatchPort.Feed {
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
