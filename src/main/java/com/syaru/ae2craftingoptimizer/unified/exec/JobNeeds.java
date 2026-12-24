package com.syaru.ae2craftingoptimizer.unified.exec;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.List;

/**
 * What a job's unfinished tasks still need of each key ({@link KeyNeeds}), in the input slots that take the key as
 * their primary input (the first of their possible inputs): a slot that offers no other key needs it alone, a slot
 * that offers others besides needs it first. Each task's pattern is read once ({@link PatternNeeds}), on the first
 * question; the amounts are the tasks' remaining executions and the job's inventory read at the time, so nothing is
 * kept up to date. {@link ReservedTakes} keeps a slow-lane choice off these needs. The pattern being chosen
 * ({@link #begin}) runs its copies one after another, each giving back before the next ({@link NeedBalance}).
 */
final class JobNeeds {
    private final UnifiedJob job;
    private final NeedBalance balance = new NeedBalance();
    private Int2ObjectOpenHashMap<KeyNeeds> byKey;
    private Int2ObjectOpenHashMap<ObjectArrayList<TaskState>> makers;
    private Reference2ObjectOpenHashMap<IPatternDetails, PatternNeeds> patterns;
    private IPatternDetails current;

    /** The needs of {@code job}'s tasks; none for null (AE2's own choice: fixtures of the resolver alone). */
    JobNeeds(UnifiedJob job) {
        this.job = job;
    }

    /** The copies chosen next are of {@code details}. */
    void begin(IPatternDetails details) {
        current = details;
    }

    /** Whether some unfinished task takes key {@code id} as a slot's primary input. */
    boolean reserves(int id) {
        return keys().containsKey(id);
    }

    /**
     * How much more of key {@code id} (one some task reserves) one copy of the pattern being chosen may take, having
     * taken or still to take {@code thisCopy} of it: what the job holds beyond the other tasks' needs and the
     * pattern's later copies' (of the slots that take it alone when {@code onlyAlone}, else of every slot that takes
     * it first).
     */
    long room(int id, boolean onlyAlone, long thisCopy) {
        return balance(id, onlyAlone).room(thisCopy);
    }

    /** The copies, at most {@code max}, that each taking {@code perCopy} of key {@code id} leave the needs whole. */
    long copies(int id, boolean onlyAlone, long perCopy, long max) {
        return balance(id, onlyAlone).copies(perCopy, max);
    }

    private NeedBalance balance(int id, boolean onlyAlone) {
        BigCountTable table = job.cpuInventory();
        KeyNeeds key = keys().get(id);
        PatternNeeds own = patterns.get(current);
        balance.own(own, id);
        if (balance.held(table, id, key.others(onlyAlone, current))) {
            balance.exact(table.getBig(id), key.othersExact(onlyAlone, current), own);
        }
        return balance;
    }

    /**
     * Whether the job has or can still have key {@code id} (-1: none): held, awaited from a provider, or made by a
     * task with executions left. A slot whose other inputs the job can have waits for them rather than take a
     * substitute from another task's need ({@link ReservedTakes}).
     */
    boolean obtainable(int id) {
        if (id < 0 || job == null) {
            return false;
        }
        return job.cpuInventory().getLongClamped(id) > 0L || job.waitingFor().getLongClamped(id) > 0L || madeLater(id);
    }

    private boolean madeLater(int id) {
        keys();
        ObjectArrayList<TaskState> tasks = makers.get(id);
        if (tasks != null) {
            for (TaskState task : tasks) {
                if (!task.isDone()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** What one copy of the pattern being chosen gives back of key {@code id}. */
    long given(int id) {
        keys();
        PatternNeeds own = patterns.get(current);
        return own == null ? 0L : own.back(id);
    }

    private Int2ObjectOpenHashMap<KeyNeeds> keys() {
        if (byKey == null) {
            byKey = new Int2ObjectOpenHashMap<>();
            makers = new Int2ObjectOpenHashMap<>();
            patterns = new Reference2ObjectOpenHashMap<>();
            for (TaskState task : job == null ? List.<TaskState>of() : job.tasks()) {
                read(task);
            }
        }
        return byKey;
    }

    private void read(TaskState task) {
        IPatternDetails details = PatternIds.details(task.patternId());
        if (details == null || patterns.containsKey(details)) {
            return;
        }
        PatternNeeds pattern = new PatternNeeds(task, details, job.meta().targetKeyId());
        patterns.put(details, pattern);
        pattern.addTo(byKey);
        for (GenericStack output : details.getOutputs()) {
            makers(KeyIndex.GLOBAL.idOf(output.what())).add(task);
        }
    }

    private ObjectArrayList<TaskState> makers(int id) {
        return makers.computeIfAbsent(id, k -> new ObjectArrayList<>());
    }
}
