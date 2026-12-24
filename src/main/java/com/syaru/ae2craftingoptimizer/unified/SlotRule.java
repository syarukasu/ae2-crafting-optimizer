package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;

/**
 * How much of a key a slow-lane copy's slot may take beyond AE2's own choice ({@link InputResolver}): what the task's
 * plan gave the slot ({@link PlannedTakes}), or, where the plan did not say, what leaves the job's other tasks their
 * needs ({@link ReservedTakes}).
 */
interface SlotRule {
    /** Starts a copy of {@code pattern}. */
    void begin(IPatternDetails pattern);

    /** The input slot the next takes fill. */
    void slot(int index);

    /** How much of {@code key} (id {@code id}) the current slot may still take, the copy having taken {@code taken}. */
    long room(AEKey key, int id, long taken);

    /** The current slot took {@code amount} of {@code key} (id {@code id}). */
    void took(AEKey key, int id, long amount);

    /** At most {@code copies} copies of the choice {@code merged}, as many as the rule allows. */
    long copies(CopyInputs merged, long copies);

    /** {@code copies} copies of the last choice were pushed. */
    void pushed(long copies);
}
