package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import com.syaru.ae2craftingoptimizer.api.TaskState;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;

/**
 * The tasks of one executeCrafting pass as {@link BatchExecutor} needs them: how many with work left
 * were visited, how many pushed, and which gave up at once for lack of stock. AE2 still takes one
 * provider from such a task's round robin each pass, so a replay must move that cursor too.
 */
final class PassTasks {
    private final ObjectArrayList<IPatternDetails> shortTasks = new ObjectArrayList<>();
    private Function<IPatternDetails, ? extends Iterable<?>> providers = details -> List.of();
    private int visited;
    private int pushing;
    private TaskState lastPusher;

    /** Pass start; {@code providerLists} is {@code CraftingService.getProviders}. */
    void reset(Function<IPatternDetails, ? extends Iterable<?>> providerLists) {
        providers = providerLists;
        shortTasks.clear();
        visited = 0;
        pushing = 0;
        lastPusher = null;
    }

    /** Pass end: no task state is kept past the pass. */
    void close() {
        lastPusher = null;
    }

    void visited() {
        visited++;
    }

    void pushed(TaskState state) {
        if (state != lastPusher) {
            pushing++;
            lastPusher = state;
        }
    }

    /** The extraction of {@code details} failed; before the task's first push it gives up the task. */
    void failed(TaskState state, Object details) {
        if (state != lastPusher && details instanceof IPatternDetails pattern) {
            shortTasks.add(pattern);
        }
    }

    /** Whether every task with work left either pushed or gave up at once for lack of stock. */
    boolean accounted() {
        return visited == pushing + shortTasks.size();
    }

    /**
     * Moves the provider round robin of every short task as {@code passes} more AE2 passes would: each
     * calls {@code getProviders(details).iterator()} and takes one provider before giving up the task.
     */
    void advance(long passes) {
        for (IPatternDetails details : shortTasks) {
            Iterable<?> list = providers.apply(details);
            for (long i = 0; i < passes; i++) {
                Iterator<?> it = list.iterator();
                if (!it.hasNext()) {
                    break;
                }
                it.next();
            }
        }
    }
}
