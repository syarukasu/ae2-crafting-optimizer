package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.CopyBatchPort;
import com.syaru.ae2craftingoptimizer.runtime.CopyInputs;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;

/**
 * A batch of copies into GTCEu's ME pattern buffer, as that many calls of its {@code pushPattern} leave it.
 * Each call hands the pattern's inputs to its internal slot, which adds each amount to its item or fluid map
 * ({@code addTo} of a fresh stack of one) and then calls its {@code onContentsChanged}. The batch adds
 * {@code copies} times each key's amount once, keys in the order the first call inserts them, and calls
 * {@code onContentsChanged} once: it drops the slot's views and reschedules its recipe logic, which any
 * number of calls leaves the same. The copies are first clamped so that no stored amount passes
 * {@code Long.MAX_VALUE}; a batch clamped to none changes nothing, so no entry is ever left at 0. One stack
 * per key and two map lookups per key per batch, none per copy.
 */
public final class GtBufferBatch {
    private final Object buffer;
    private final ObjectArrayList<Object> stacks = new ObjectArrayList<>();

    /** The batches of {@code buffer}, the buffer with its slots ({@link GtBufferAccess}). */
    public GtBufferBatch(Object buffer) {
        this.buffer = buffer;
    }

    /** See {@link CopyBatchPort#aco$batchPush}: the copies taken, fewer near {@code Long.MAX_VALUE}. */
    public long push(IPatternDetails details, CopyInputs inputs, long copies, CopyBatchPort.Progress progress) {
        Object slot = buffer instanceof GtBufferAccess access ? access.aco$gtSlots().get(details) : null;
        if (!(slot instanceof GtSlotAccess target) || !kept(inputs)) {
            return 0L;
        }
        try {
            long safe = safeCopies(target, inputs, Math.min(copies, inputs.maxCopies()));
            if (safe > 0L) {
                hand(target, inputs, safe, progress);
            }
            return safe;
        } finally {
            stacks.clear();
        }
    }

    /** As the buffer's {@code checkInput} and its slot's {@code add}: item and fluid keys only. */
    static boolean kept(CopyInputs inputs) {
        for (int i = 0; i < inputs.size(); i++) {
            AEKey key = inputs.key(i);
            if (!(key instanceof AEItemKey) && !(key instanceof AEFluidKey)) {
                return false;
            }
        }
        return true;
    }

    /** The most copies, at most {@code limit}, that leave every stored amount at most {@code Long.MAX_VALUE}. */
    private long safeCopies(GtSlotAccess slot, CopyInputs inputs, long limit) {
        long safe = limit;
        for (int i = 0; i < inputs.size() && safe > 0L; i++) {
            Object stack = stack(inputs.key(i));
            stacks.add(stack);
            safe = headroom(stored(slot, stack), inputs.amount(i), safe);
        }
        return safe;
    }

    /** At most {@code limit} copies of {@code amount}, so that {@code stored} plus them fits a long. */
    static long headroom(long stored, long amount, long limit) {
        return stored <= 0L ? limit : Math.min(limit, (Long.MAX_VALUE - stored) / amount);
    }

    private void hand(GtSlotAccess slot, CopyInputs inputs, long copies, CopyBatchPort.Progress progress) {
        for (int i = 0; i < inputs.size(); i++) {
            progress.handing(copies, i + 1);
            add(slot, stacks.get(i), inputs.amount(i) * copies);
        }
        slot.aco$gtChanged();
    }

    /** The stack the slot's {@code add} keys the amount by: the item's, or the fluid's of 1 mB. */
    private static Object stack(AEKey key) {
        if (key instanceof AEFluidKey fluid) {
            return fluid.toStack(1);
        }
        return key instanceof AEItemKey item ? item.toStack() : ItemStack.EMPTY;
    }

    private static long stored(GtSlotAccess slot, Object stack) {
        return stack instanceof FluidStack fluid ? slot.aco$gtFluids().getLong(fluid) : slot.aco$gtItems().getLong(stack);
    }

    private static void add(GtSlotAccess slot, Object stack, long amount) {
        if (stack instanceof FluidStack fluid) {
            slot.aco$gtFluids().addTo(fluid, amount);
        } else if (stack instanceof ItemStack item) {
            slot.aco$gtItems().addTo(item, amount);
        }
    }
}
