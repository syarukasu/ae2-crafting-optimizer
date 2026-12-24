package com.syaru.ae2craftingoptimizer.unified.exec;

import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.math.BigInteger;
import java.util.List;

/**
 * The same byproduct can supply several recipes, including the one that recycles it. Draining it
 * in the first recipe can stop the entire chain. Count whole rounds of all consumers and give
 * the first consumer the first turn on the remainder. Only a fresh supply is split: if the
 * others do not use their share, the ordinary next pass uses it in this tick. No stock is moved
 * here. The index is built with the job and never retains a provider or a grid.
 */
record InputShare(int key, long cost, long round, TaskState task, InputShare later, InputShare next) {
    static InputShare[] index(List<TaskState> tasks) {
        InputShare[] shares = new InputShare[tasks.size()];
        if (tasks.size() < 2) {
            return shares;
        }
        var costs = byproducts(tasks);
        if (!costs.isEmpty()) {
            for (int i = tasks.size() - 1; i >= 0; i--) {
                shares[i] = inputs(tasks.get(i), costs);
            }
        }
        return shares;
    }

    private static Int2ObjectOpenHashMap<InputShare> byproducts(List<TaskState> tasks) {
        var costs = new Int2ObjectOpenHashMap<InputShare>();
        for (TaskState task : tasks) {
            FlatPattern pattern = PatternIds.flat(task.patternId());
            if (pattern != null && pattern.outputCount() > 1) {
                for (int i = 0; i < pattern.outputCount(); i++) {
                    costs.put(pattern.outputKeyId(i), null);
                }
            }
        }
        return costs;
    }

    private static InputShare inputs(TaskState task, Int2ObjectOpenHashMap<InputShare> costs) {
        FlatPattern pattern = PatternIds.flat(task.patternId());
        if (pattern == null || task.isDone()) {
            return null;
        }
        InputShare row = null;
        for (int i = 0; i < pattern.inputCount(); i++) {
            int id = pattern.inputKeyId(i);
            if (costs.containsKey(id)) {
                row = link(task, i, costs, row);
            }
        }
        return row;
    }

    /** Each consumer joins the chain for the input and the list of shares for its own task. */
    private static InputShare link(TaskState task, int i, Int2ObjectOpenHashMap<InputShare> costs, InputShare row) {
        FlatPattern pattern = PatternIds.flat(task.patternId());
        int id = pattern.inputKeyId(i);
        long amount = pattern.inputPerExec(i);
        InputShare other = costs.get(id);
        InputShare use = new InputShare(id, amount, total(amount, other), task, other, row);
        costs.put(id, use);
        return other == null ? row : use;
    }

    /** A negative round marks the rare case where even one turn needs more than a long. */
    private static long total(long amount, InputShare other) {
        if (other == null) {
            return amount;
        }
        return other.round < 0L || other.round > Long.MAX_VALUE - amount ? -1L : amount + other.round;
    }

    long allow(BigCountTable held, long available) {
        if (later.task.isDone() && later.later == null) {
            return available;
        }
        if (held.isOverflow(key)) {
            return wide(held.getBig(key), available);
        }
        long stock = held.getLongClamped(key);
        if (stock < cost) {
            return available;
        }
        return round < 0L ? 1L : 1L + (stock - cost) / round;
    }

    private long wide(BigInteger stock, long available) {
        BigInteger turn = BigInteger.valueOf(cost);
        for (InputShare use = later; use != null; use = use.later) {
            if (!use.task.isDone()) {
                turn = turn.add(BigInteger.valueOf(use.cost));
            }
        }
        BigInteger left = stock.subtract(BigInteger.valueOf(cost));
        return AmountMath.minBigAndLong(left.divide(turn).add(BigInteger.ONE), available);
    }
}
