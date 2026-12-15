package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.storage.StorageHelper;
import com.syaru.ae2craftingoptimizer.runtime.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import net.minecraft.world.level.Level;

/**
 * A job's network items, drawn as its tasks need them: the plan's whole network use is owed at submit
 * and nothing is taken then; a task short of inputs draws a few ticks of work for each of its input
 * slots, from the keys the job still owes that the slot accepts (substitutes and fuzzy variants
 * included). The CPU so never holds much more than it is about to push.
 */
final class JobDraws {
    private final BigCountTable owed;
    private final BigCountTable held;
    private final Int2ObjectOpenHashMap<int[][]> slotKeys = new Int2ObjectOpenHashMap<>();
    private final Int2LongOpenHashMap claimed = new Int2LongOpenHashMap();
    private final InputShare[] shares;

    JobDraws(BigCountTable owed, UnifiedJob job) {
        this.owed = owed;
        this.held = job.cpuInventory();
        this.shares = InputShare.index(job.tasks());
    }

    long firstBatch(int index, long available) {
        long batch = available;
        for (InputShare slot = shares[index]; slot != null; slot = slot.next()) {
            batch = Math.min(batch, slot.allow(held, batch));
        }
        return batch;
    }

    /** Draws inputs for {@code executions} executions of pattern {@code patternId}; whether any came. */
    boolean draw(int patternId, long executions, SinkContext context) {
        IPatternDetails details = PatternIds.details(patternId);
        if (details == null || owed.nonZeroCount() == 0 || context.grid() == null) {
            return false;
        }
        int[][] keys = slotKeys.computeIfAbsent(patternId, id -> keysOf(details, context.level()));
        IPatternDetails.IInput[] inputs = details.getInputs();
        claimed.clear();
        boolean drew = false;
        for (int slot = 0; slot < inputs.length; slot++) {
            drew |= drawSlot(keys[slot], need(inputs[slot], executions), context);
        }
        return drew;
    }

    private static long need(IPatternDetails.IInput input, long executions) {
        GenericStack[] possible = input.getPossibleInputs();
        long perExecution = AmountMath.saturatingMultiply(input.getMultiplier(), possible[0].amount());
        return AmountMath.saturatingMultiply(perExecution, executions);
    }

    /** Covers {@code need} from what is held and not yet claimed by another slot, then draws the rest. */
    private boolean drawSlot(int[] keys, long need, SinkContext context) {
        long missing = need;
        boolean drew = false;
        for (int i = 0; i < keys.length && missing > 0; i++) {
            int id = keys[i];
            long use = Math.min(Math.max(0, held.getLongClamped(id) - claimed.get(id)), missing);
            if (use < missing) {
                long got = drawKey(id, missing - use, context);
                drew |= got > 0;
                use += got;
            }
            claimed.addTo(id, use);
            missing -= use;
        }
        return drew;
    }

    private long drawKey(int id, long amount, SinkContext context) {
        AEKey key = KeyIndex.GLOBAL.key(id);
        long want = AmountMath.minBigAndLong(owed.getBig(id), amount);
        if (key == null || want <= 0) {
            return 0;
        }
        IGrid grid = context.grid();
        long got = StorageHelper.poweredExtraction(grid.getEnergyService(), grid.getStorageService().getInventory(),
                key, want, context.src());
        owed.subtractUpToLong(id, got);
        held.addLong(id, got);
        return got;
    }

    /** For each input slot, the owed keys it accepts: the listed inputs first, then fuzzy variants. */
    private int[][] keysOf(IPatternDetails details, Level level) {
        IPatternDetails.IInput[] inputs = details.getInputs();
        int[][] keys = new int[inputs.length][];
        IntArrayList scratch = new IntArrayList();
        for (int slot = 0; slot < inputs.length; slot++) {
            scratch.clear();
            for (GenericStack possible : inputs[slot].getPossibleInputs()) {
                addOwed(scratch, KeyIndex.GLOBAL.peek(possible.what()));
            }
            IPatternDetails.IInput input = inputs[slot];
            owed.forEachNonZero(id -> addValid(scratch, id, input, level));
            keys[slot] = scratch.toIntArray();
        }
        return keys;
    }

    private void addOwed(IntArrayList keys, int id) {
        if (id >= 0 && !owed.isZero(id) && !keys.contains(id)) {
            keys.add(id);
        }
    }

    private static void addValid(IntArrayList keys, int id, IPatternDetails.IInput input, Level level) {
        AEKey key = KeyIndex.GLOBAL.key(id);
        if (key != null && !keys.contains(id) && input.isValid(key, level)) {
            keys.add(id);
        }
    }
}
