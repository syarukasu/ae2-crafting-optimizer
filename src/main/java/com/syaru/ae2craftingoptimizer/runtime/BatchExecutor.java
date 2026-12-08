package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.GenericStack;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.CpuWaitingHost;
import com.syaru.ae2craftingoptimizer.api.JobAccess;

/**
 * M4 pass compression. AE2 runs {@code executeCrafting} again and again within a tick while pushes
 * succeed, and when nothing but its own pushes changes in between, each later pass repeats the
 * previous one push for push. After a pass whose every push went through the FastBatch lane, the
 * {@code r} provable repeats are applied at once: inputs taken {@code r} times per key, inserted
 * {@code r} times per key into the same target, outputs awaited, task counts and energy charged,
 * and {@code r * pushes} reported to the tick loop so the CPU's operation budget is the same.
 */
public final class BatchExecutor {
    private BatchExecutor() {
    }

    /** executeCrafting RETURN with vanilla's push count; returns the pushes to add to it. */
    public static int finishPass(TaskGate gate, int maxPatterns, int pushed, IEnergyService energy) {
        PassLog log = gate.end();
        if (!AcoFlags.ENABLE_BATCH_EXECUTOR || pushed <= 0) {
            return 0;
        }
        ListCraftingInventory waiting = waitingFor(gate.cpu());
        long replays = waiting != null && repeatable(gate, log, pushed)
                ? BatchBounds.replays(gate, log, maxPatterns, energy) : 0;
        if (replays <= 0) {
            BatchBounds.clear(log.size());
            countSlow();
            return 0;
        }
        apply(gate.inventory(), log, waiting, replays);
        gate.advanceShortTasks(replays);
        energy.extractAEPower(replays * BatchBounds.passPower(log), Actionable.MODULATE, PowerMultiplier.CONFIG);
        BatchBounds.clear(log.size());
        countFast(replays, pushed);
        return (int) (replays * pushed);
    }

    /**
     * Whether the pass may be replayed. Every task with work left either pushed or gave up at once for
     * lack of stock; the latter's provider round robin is moved by {@link TaskGate#advanceShortTasks}.
     * A task that extracted its inputs and found every provider busy ends the compression.
     */
    private static boolean repeatable(TaskGate gate, PassLog log, int pushed) {
        return !log.tainted() && log.size() == pushed && gate.replayable(log)
                && !(OverloadProbe.ACTIVE && OverloadProbe.pending(gate.cpu()));
    }

    private static ListCraftingInventory waitingFor(Object cpu) {
        return cpu instanceof CpuWaitingHost host && host.aco$job() instanceof JobAccess job
                ? job.aco$waitingFor() : null;
    }

    private static void apply(ListCraftingInventory inventory, PassLog log, ListCraftingInventory waiting,
            long replays) {
        for (int i = 0; i < log.size(); i++) {
            DispatchLane.FastBatch lane = BatchBounds.lane(i);
            takeInputs(inventory, lane.pattern(), replays);
            if (!lane.sink().insertBatches(lane.pattern(), replays) && AcoFlags.ENABLE_DIAG) {
                Diag.add(Diag.Counter.BATCH_REMAINDERS, 1);
            }
            for (GenericStack output : log.pattern(i).getOutputs()) {
                waiting.insert(output.what(), replays * output.amount(), Actionable.MODULATE);
            }
            log.task(i).aco$consume(replays);
        }
    }

    private static void takeInputs(ListCraftingInventory inventory, FlatPattern pattern, long replays) {
        for (int k = 0; k < pattern.keys().length; k++) {
            long wanted = replays * pattern.amounts()[k];
            long taken = inventory.extract(pattern.keys()[k], wanted, Actionable.MODULATE);
            if (taken != wanted && AcoFlags.ENABLE_DIAG) {
                Diag.add(Diag.Counter.BATCH_STOCK_ERRORS, 1);
            }
        }
    }

    private static void countSlow() {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(Diag.Counter.BATCH_SLOW_PASSES, 1);
        }
    }

    private static void countFast(long replays, int pushed) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(Diag.Counter.BATCH_FAST_PASSES, 1);
            Diag.add(Diag.Counter.BATCH_REPLAYS, replays);
            Diag.add(Diag.Counter.BATCH_COMPRESSED_PUSHES, replays * pushed);
        }
    }
}
