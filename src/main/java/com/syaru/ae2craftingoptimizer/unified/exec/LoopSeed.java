package com.syaru.ae2craftingoptimizer.unified.exec;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.core.FlatSide;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import java.util.List;

/**
 * What a task leaves in the job's inventory for a task that goes round: one whose craft gives back a key it takes (a
 * catalyst, a culture that multiplies, a returned container). The plan counts on what those crafts give back, so the last
 * of the key must go into them and not into another recipe: taken there first, it never comes round again and the order
 * stands still for good. While {@code loop} has crafts left, the other tasks that take {@code key} leave it {@code seed},
 * one craft's need; nothing is left where nothing else can go on ({@code BatchExecutor}). Indexed with the job; a task
 * with no row is never asked.
 *
 * @param next the task's row for another key or another such loop, or null
 */
record LoopSeed(int key, long take, TaskState loop, long seed, LoopSeed next) {
    static LoopSeed[] index(List<TaskState> tasks) {
        LoopSeed[] rows = new LoopSeed[tasks.size()];
        Int2IntOpenHashMap takers = takers(tasks);
        for (TaskState task : tasks) {
            FlatPattern pattern = PatternIds.flat(task.patternId());
            for (int i = 0; pattern != null && i < pattern.inputCount(); i++) {
                if (takers.get(pattern.inputKeyId(i)) > 1 && returned(pattern, pattern.inputKeyId(i)) > 0L) {
                    leave(tasks, rows, task, i);
                }
            }
        }
        return rows;
    }

    /** How many tasks take each key. */
    private static Int2IntOpenHashMap takers(List<TaskState> tasks) {
        Int2IntOpenHashMap takers = new Int2IntOpenHashMap();
        for (TaskState task : tasks) {
            FlatPattern pattern = PatternIds.flat(task.patternId());
            for (int i = 0; pattern != null && i < pattern.inputCount(); i++) {
                takers.addTo(pattern.inputKeyId(i), 1);
            }
        }
        return takers;
    }

    /** What a craft of {@code pattern} gives back of its input {@code key}. */
    private static long returned(FlatPattern pattern, int key) {
        return amount(PatternIds.returned(pattern.patternId()), key);
    }

    private static long amount(FlatSide side, int key) {
        for (int i = 0; i < side.count(); i++) {
            if (side.keyId(i) == key) {
                return side.amount(i);
            }
        }
        return 0L;
    }

    /** Every other task that takes input {@code input} of {@code loop}, and does not give it all back, leaves its need. */
    private static void leave(List<TaskState> tasks, LoopSeed[] rows, TaskState loop, int input) {
        FlatPattern round = PatternIds.flat(loop.patternId());
        int key = round.inputKeyId(input);
        for (int other = 0; other < rows.length; other++) {
            long take = tasks.get(other) == loop ? 0L : spent(tasks.get(other), key);
            if (take > 0L) {
                rows[other] = row(key, take, loop, round.inputPerExec(input), rows[other]);
            }
        }
    }

    private static LoopSeed row(int key, long take, TaskState loop, long seed, LoopSeed next) {
        return new LoopSeed(key, take, loop, seed, next);
    }

    /** What a craft of {@code task} takes of {@code key}, or 0 where it gives as much back. */
    private static long spent(TaskState task, int key) {
        FlatPattern pattern = PatternIds.flat(task.patternId());
        for (int i = 0; pattern != null && i < pattern.inputCount(); i++) {
            if (pattern.inputKeyId(i) == key) {
                return returned(pattern, key) >= pattern.inputPerExec(i) ? 0L : pattern.inputPerExec(i);
            }
        }
        return 0L;
    }

    /** The crafts, at most {@code available}, that leave every loop still running its seed in {@code held}. */
    long allow(BigCountTable held, long available) {
        long allowed = available;
        for (LoopSeed row = this; row != null && allowed > 0L; row = row.next) {
            if (!row.loop.isDone()) {
                allowed = Math.min(allowed, Math.max(0L, held.getLongClamped(row.key) - row.seed) / row.take);
            }
        }
        return allowed;
    }
}
