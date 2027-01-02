package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.job.SlotBudget;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;

/**
 * The slot rule of each copy a job's slow lane chooses: the plan's own choice for a task whose plan gave its slots one
 * ({@link PlannedTakes}; not where a tear card lets what comes back differ from what was planned), else the job's other tasks' needs ({@link ReservedTakes}). The tasks are read once, on the
 * first copy.
 */
final class TakeRules implements InputResolver.Rule {
    private final UnifiedJob job;
    private final ReservedTakes reserved;
    private Reference2ObjectOpenHashMap<IPatternDetails, PlannedTakes> planned;
    private InputResolver.Rule current;
    /** The plan's rule of the current copy, or null where its task's plan gave its slots no choice. */
    private PlannedTakes task;

    /** The rules of {@code job}'s copies; {@code reserved} where a task's plan gave its slots no choice. */
    TakeRules(UnifiedJob job, ReservedTakes reserved) {
        this.job = job;
        this.reserved = reserved;
        this.current = reserved;
    }

    @Override
    public void begin(IPatternDetails pattern) {
        PlannedTakes rule = planned().get(pattern);
        task = rule != null && !PatternIds.loose(pattern) ? rule : null;
        current = task != null ? task : reserved;
        current.begin(pattern);
    }

    private Reference2ObjectOpenHashMap<IPatternDetails, PlannedTakes> planned() {
        if (planned == null) {
            planned = new Reference2ObjectOpenHashMap<>();
            for (TaskState task : job.tasks()) {
                read(task);
            }
        }
        return planned;
    }

    /** The plan's rule of {@code task}'s copies, where its plan gave its slots a choice. */
    private void read(TaskState task) {
        SlotBudget budget = task.budget();
        IPatternDetails details = budget == null ? null : PatternIds.details(task.patternId());
        if (details != null) {
            planned.put(details, new PlannedTakes(budget));
        }
    }

    @Override
    public boolean wornFirst() {
        return current.wornFirst();
    }

    /**
     * What the current slot leaves of key {@code id}: where it would take it beyond what its task's plan gave it, what the
     * plan gave the task's other slots of that very key; and where it is another key of its kind than the plan gave it,
     * what the plans gave the job's other tasks of it too.
     */
    @Override
    public long kept(int id) {
        if (task == null || !task.foreign(id)) {
            return current.kept(id);
        }
        long kept = task.kept(id);
        for (PlannedTakes other : planned().values()) {
            long planned = other == task ? 0L : other.planned(id);
            kept = planned > Long.MAX_VALUE - kept ? Long.MAX_VALUE : kept + planned;
        }
        return kept;
    }

    @Override
    public void slot(int index) {
        current.slot(index);
    }

    @Override
    public long room(AEKey key, int id, long taken) {
        return current.room(key, id, taken);
    }

    @Override
    public void took(AEKey key, int id, long amount) {
        current.took(key, id, amount);
    }

    @Override
    public long copies(CopyInputs merged, long copies) {
        return current.copies(merged, copies);
    }

    @Override
    public void pushed(long copies) {
        current.pushed(copies);
    }
}
