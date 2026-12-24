package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.math.BigInteger;
import java.util.Set;
import java.util.function.IntConsumer;

/**
 * A v3 job read as AE2's CPU logic reads its own job for menus and the crafting service: stored items
 * (the job's inventory), items awaited from pushed patterns, outputs of patterns not pushed yet, and the
 * work left per key type. Amounts beyond a long are shown as {@code Long.MAX_VALUE}.
 */
final class FrontView {
    private FrontView() {
    }

    static long stored(UnifiedJob job, AEKey key) {
        int id = KeyIndex.GLOBAL.lookup(key);
        return job == null || id < 0 ? 0 : job.cpuInventory().getLongClamped(id);
    }

    static long waiting(UnifiedJob job, AEKey key) {
        int id = KeyIndex.GLOBAL.lookup(key);
        return job == null || id < 0 ? 0 : job.waitingFor().getLongClamped(id);
    }

    /** AE2's {@code getPendingOutputs}: what the tasks not pushed yet will make of {@code key}. */
    static long pending(UnifiedJob job, AEKey key) {
        int id = KeyIndex.GLOBAL.lookup(key);
        if (job == null || id < 0) {
            return 0;
        }
        BigInteger sum = BigInteger.ZERO;
        for (TaskState task : job.tasks()) {
            sum = sum.add(made(task, id));
        }
        return AmountMath.clampToLong(sum);
    }

    /** What the rest of {@code task} makes of key {@code id}. */
    private static BigInteger made(TaskState task, int id) {
        FlatPattern flat = PatternIds.flat(task.patternId());
        BigInteger sum = BigInteger.ZERO;
        for (int i = 0; flat != null && i < flat.outputCount(); i++) {
            if (flat.outputKeyId(i) == id) {
                sum = sum.add(task.remainingExecutions().multiply(BigInteger.valueOf(flat.outputPerExec(i))));
            }
        }
        return sum;
    }

    /** AE2's {@code getAllItems}: stored, awaited and pending amounts of every key, summed. */
    static void addAll(UnifiedJob job, KeyCounter out) {
        if (job == null) {
            return;
        }
        add(job.cpuInventory(), out);
        add(job.waitingFor(), out);
        for (TaskState task : job.tasks()) {
            addMade(out, task);
        }
    }

    private static void add(BigCountTable table, KeyCounter out) {
        table.forEachNonZero(id -> addKey(out, id, table.getBig(id)));
    }

    private static void addKey(KeyCounter out, int id, BigInteger amount) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        if (key != null && amount.signum() > 0) {
            long now = out.get(key);
            out.set(key, AmountMath.clampToLong(BigInteger.valueOf(now).add(amount)));
        }
    }

    /** AE2's {@code getAllWaitingFor}: every key the job awaits. */
    static void addWaiting(UnifiedJob job, Set<AEKey> out) {
        if (job != null) {
            job.waitingFor().forEachNonZero(id -> addIfKnown(out, id));
        }
    }

    /** Adds the key of each id it is given to {@code out}: made once per call, for every job it reads. */
    static IntConsumer adder(Set<AEKey> out) {
        return id -> addIfKnown(out, id);
    }

    private static void addIfKnown(Set<AEKey> out, int id) {
        AEKey key = KeyIndex.GLOBAL.keyOf(id);
        if (key != null) {
            out.add(key);
        }
    }

    /** The work left per key type: awaited items and outputs of tasks not pushed yet. */
    static Reference2ObjectOpenHashMap<AEKeyType, BigInteger> remainingByType(UnifiedJob job) {
        KeyCounter left = new KeyCounter();
        if (job != null) {
            add(job.waitingFor(), left);
            for (TaskState task : job.tasks()) {
                addMade(left, task);
            }
        }
        Reference2ObjectOpenHashMap<AEKeyType, BigInteger> byType = new Reference2ObjectOpenHashMap<>();
        for (var entry : left) {
            byType.merge(entry.getKey().getType(), BigInteger.valueOf(entry.getLongValue()), BigInteger::add);
        }
        return byType;
    }

    private static void addMade(KeyCounter out, TaskState task) {
        FlatPattern flat = PatternIds.flat(task.patternId());
        for (int i = 0; flat != null && i < flat.outputCount(); i++) {
            addKey(out, flat.outputKeyId(i),
                    task.remainingExecutions().multiply(BigInteger.valueOf(flat.outputPerExec(i))));
        }
    }
}
