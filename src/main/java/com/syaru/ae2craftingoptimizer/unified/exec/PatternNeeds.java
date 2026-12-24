package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;

/**
 * One task's execution as {@link JobNeeds} reads it from its pattern, once: per key, what one execution takes of it
 * as a slot's primary input in slots that take it alone and in slots that offer other keys besides, and what one
 * execution gives back of it into the job (its outputs and its primary templates' container items; not the job's
 * target, which goes to the requester).
 */
final class PatternNeeds {
    private final TaskState task;
    private final IPatternDetails details;
    private final IntArrayList ids = new IntArrayList();
    private final LongArrayList alone = new LongArrayList();
    private final LongArrayList first = new LongArrayList();
    private final LongArrayList back = new LongArrayList();

    PatternNeeds(TaskState task, IPatternDetails details, int target) {
        this.task = task;
        this.details = details;
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length > 0) {
                slot(input, possible, target);
            }
        }
        for (GenericStack output : details.getOutputs()) {
            given(output.what(), output.amount(), target);
        }
    }

    TaskState task() {
        return task;
    }

    IPatternDetails details() {
        return details;
    }

    /** What one execution takes of key {@code id} as its slots' primary input ({@code onlyAlone}: alone). */
    long gross(int id, boolean onlyAlone) {
        int row = ids.indexOf(id);
        if (row < 0) {
            return 0L;
        }
        return onlyAlone ? alone.getLong(row) : KeyNeeds.sum(alone.getLong(row), first.getLong(row));
    }

    /** What one execution gives back of key {@code id}. */
    long back(int id) {
        int row = ids.indexOf(id);
        return row < 0 ? 0L : back.getLong(row);
    }

    /** Adds this task to the rows of every key it takes as a primary input. */
    void addTo(Int2ObjectOpenHashMap<KeyNeeds> byKey) {
        for (int row = 0; row < ids.size(); row++) {
            if (alone.getLong(row) > 0L || first.getLong(row) > 0L) {
                KeyNeeds.of(byKey, ids.getInt(row)).add(this);
            }
        }
    }

    private void slot(IPatternDetails.IInput input, GenericStack[] possible, int target) {
        AEKey primary = possible[0].what();
        int row = row(KeyIndex.GLOBAL.idOf(primary));
        long each = AmountMath.saturatingMultiply(input.getMultiplier(), possible[0].amount());
        LongArrayList takes = ReservedTakes.alone(possible, primary) ? alone : first;
        takes.set(row, KeyNeeds.sum(takes.getLong(row), each));
        AEKey container = input.getRemainingKey(primary);
        if (container != null) {
            given(container, input.getMultiplier(), target);
        }
    }

    private void given(AEKey key, long amount, int target) {
        int id = KeyIndex.GLOBAL.idOf(key);
        if (id != target) {
            int row = row(id);
            back.set(row, KeyNeeds.sum(back.getLong(row), amount));
        }
    }

    private int row(int id) {
        int row = ids.indexOf(id);
        if (row >= 0) {
            return row;
        }
        ids.add(id);
        alone.add(0L);
        first.add(0L);
        back.add(0L);
        return ids.size() - 1;
    }
}
