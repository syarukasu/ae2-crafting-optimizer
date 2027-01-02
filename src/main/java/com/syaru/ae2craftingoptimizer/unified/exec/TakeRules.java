package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.SlotBudget;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.ints.Int2BooleanOpenHashMap;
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
    /** Per key, whether any task's plan borrows it as another key of a slot's kind (the plans do not change that). */
    private final Int2BooleanOpenHashMap borrowed = new Int2BooleanOpenHashMap();
    /** The pattern of the current copy. */
    private IPatternDetails pattern;
    /** The plan's rule of the current copy, or null where its task's plan gave its slots no choice. */
    private PlannedTakes task;

    /** The rules of {@code job}'s copies; {@code reserved} where a task's plan gave its slots no choice. */
    TakeRules(UnifiedJob job, ReservedTakes reserved) {
        this.job = job;
        this.reserved = reserved;
    }

    @Override
    public void begin(IPatternDetails pattern) {
        PlannedTakes rule = planned().get(pattern);
        task = rule != null && !PatternIds.loose(pattern) ? rule : null;
        this.pattern = pattern;
        current().begin(pattern);
    }

    /** The rule of the current copy: its task's plan, else the job's other tasks' needs. */
    private InputResolver.Rule current() {
        return task != null ? task : reserved;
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

    /**
     * What the current slot leaves of key {@code id}. A slot that takes it as another key of its kind than the plan gave
     * it, or as a tool: what the plan gave the task's other slots of that very key, and what the plans gave the job's other
     * tasks of it. A slot of its own key: what the job's other tasks were given of it as another key of their slots' kind
     * (a substitute, which a slot of its own key would otherwise take first), unless its own craft gives {@code id} back,
     * as the others then wait for what it makes. Of another task, what its crafts left but the last give back of
     * {@code id} is not kept for it (the last gives back too late).
     */
    @Override
    public long kept(int id) {
        if (task == null) {
            return current().kept(id);
        }
        boolean borrows = task.borrows(id);
        if (borrows) {
            long mine = task.kept(id);
            long others = others(id, false);
            return others > Long.MAX_VALUE - mine ? Long.MAX_VALUE : mine + others;
        }
        if (gives(pattern, KeyIndex.GLOBAL.keyOf(id), 1L) > 0L) {
            return current().kept(id);
        }
        return borrowedByAny(id) ? others(id, true) : current().kept(id);
    }

    /** What the job's other tasks still need of key {@code id} ({@link #needs}), at most the largest long. */
    private long others(int id, boolean borrowedOnly) {
        long kept = 0L;
        for (TaskState other : job.tasks()) {
            long needs = needs(other, id, borrowedOnly);
            kept = needs > Long.MAX_VALUE - kept ? Long.MAX_VALUE : kept + needs;
        }
        return kept;
    }

    /** Whether any task's plan gave one of its slots key {@code id} as another key of the slot's kind. */
    private boolean borrowedByAny(int id) {
        if (!borrowed.containsKey(id)) {
            borrowed.put(id, borrows(id));
        }
        return borrowed.get(id);
    }

    private boolean borrows(int id) {
        for (TaskState other : job.tasks()) {
            IPatternDetails details = PatternIds.details(other.patternId());
            PlannedTakes rule = details == null ? null : planned().get(details);
            if (rule != null && rule.borrowed(details, id) > 0L) {
                return true;
            }
        }
        return false;
    }

    /**
     * What {@code other}'s plan still takes of key {@code id} (only as another key of its slots' kind where
     * {@code borrowedOnly}) beyond what its crafts left but the last give back of it: a task that gives back what it takes,
     * as a loop does, needs only one craft's take of the stock kept for it; none for the current copy's own task.
     */
    private long needs(TaskState other, int id, boolean borrowedOnly) {
        IPatternDetails details = PatternIds.details(other.patternId());
        PlannedTakes rule = details == null ? null : planned().get(details);
        if (rule == null || rule == task) {
            return 0L;
        }
        long planned = borrowedOnly ? rule.borrowed(details, id) : rule.planned(id);
        long before = Math.max(0L, other.remainingClamped() - 1L);
        return Math.max(0L, planned - gives(details, KeyIndex.GLOBAL.keyOf(id), before));
    }

    /** What {@code crafts} crafts of {@code details} give of {@code key}, at most the largest long. */
    private static long gives(IPatternDetails details, AEKey key, long crafts) {
        long each = 0L;
        for (GenericStack output : details.getOutputs()) {
            each += output.what().equals(key) ? output.amount() : 0L;
        }
        return crafts > 0L && each > Long.MAX_VALUE / crafts ? Long.MAX_VALUE : each * crafts;
    }

    @Override
    public void slot(int index) {
        current().slot(index);
    }

    @Override
    public long room(AEKey key, int id, long taken) {
        return current().room(key, id, taken);
    }

    @Override
    public void took(AEKey key, int id, long amount) {
        if (task != null && kept(id) > 0L) {
            task.share();
        }
        current().took(key, id, amount);
    }

    @Override
    public long copies(CopyInputs merged, long copies) {
        return current().copies(merged, copies);
    }

    @Override
    public void pushed(long copies) {
        current().pushed(copies);
    }
}
