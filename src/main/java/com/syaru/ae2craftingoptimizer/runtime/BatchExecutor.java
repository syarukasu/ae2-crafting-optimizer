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

    /**
     * executeCrafting RETURN with vanilla's push count; returns the pushes to add to it. Every replay
     * goes through {@code pushGuard} ({@link CpuPushGuard#insertBatches}), the CPU's
     * {@code TickGuardState}; replays are bounded by the pass's {@code maxPatterns}, the CPU's remaining
     * operations ({@link CpuPushGuard#requested}).
     */
    public static int finishPass(TaskGate gate, CpuPushGuard pushGuard, int pushed, IEnergyService energy) {
        PassLog log = gate.end();
        if (!AcoFlags.ENABLE_BATCH_EXECUTOR || pushed <= 0) {
            return 0;
        }
        int applied = compress(new Pass(gate, log, pushGuard, energy), pushed);
        BatchBounds.clear(log.size());
        if (applied <= 0) {
            countSlow();
        }
        return applied;
    }

    private static int compress(Pass pass, int pushed) {
        ListCraftingInventory waiting = waitingFor(pass.gate().cpu());
        long replays = waiting != null && repeatable(pass, pushed)
                ? BatchBounds.replays(pass.gate(), pass.log(), pass.guard().requested(), pass.energy()) : 0;
        if (replays <= 0 || !sinksReady(pass.log().size())) {
            return 0;
        }
        int applied = apply(pass, waiting, replays);
        if (applied > 0) {
            pass.gate().advanceShortTasks(replays);
            countFast(replays, applied);
        }
        return applied;
    }

    /**
     * Whether the pass may be replayed. Every task with work left either pushed or gave up at once for
     * lack of stock; the latter's provider round robin is moved by {@link TaskGate#advanceShortTasks}.
     * A task that extracted its inputs and found every provider busy ends the compression, and so does a
     * (provider, pattern) pair the guard has refused in this tick.
     */
    private static boolean repeatable(Pass pass, int pushed) {
        PassLog log = pass.log();
        return !log.tainted() && log.size() == pushed && pass.gate().replayable(log)
                && !anyRejected(pass.guard(), log)
                && !(OverloadProbe.ACTIVE && OverloadProbe.pending(pass.gate().cpu()));
    }

    private static boolean anyRejected(CpuPushGuard pushGuard, PassLog log) {
        for (int i = 0; i < log.size(); i++) {
            if (pushGuard.isRejected(log.provider(i), log.pattern(i))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether every lane's sink may start a batch: a sink whose provider still has a send list would
     * refuse its lane, so the pass is not compressed and the next passes push one by one through AE2's
     * own {@code pushPattern}.
     */
    private static boolean sinksReady(int lanes) {
        for (int i = 0; i < lanes; i++) {
            if (!BatchBounds.lane(i).sink().ready()) {
                return false;
            }
        }
        return true;
    }

    private static ListCraftingInventory waitingFor(Object cpu) {
        return cpu instanceof CpuWaitingHost host && host.aco$job() instanceof JobAccess job
                ? job.aco$waitingFor() : null;
    }

    /**
     * Inserts each lane's replays through the guard; a refused lane keeps its inputs and books nothing.
     * Inputs, outputs awaited, task counts and energy are booked only for inserted lanes. Returns the
     * pushes applied.
     */
    private static int apply(Pass pass, ListCraftingInventory waiting, long replays) {
        PassLog log = pass.log();
        int applied = 0;
        for (int i = 0; i < log.size(); i++) {
            DispatchLane.FastBatch lane = BatchBounds.lane(i);
            InsertOutcome outcome = pass.guard().insertBatches(log.provider(i), log.pattern(i), lane, replays);
            if (outcome != InsertOutcome.REFUSED) {
                book(pass, i, waiting, replays);
                countRemainder(outcome);
                applied += (int) replays;
            }
        }
        return applied;
    }

    /** Books an inserted lane: inputs taken, outputs awaited, the task counted, AE energy drawn. */
    private static void book(Pass pass, int lane, ListCraftingInventory waiting, long replays) {
        FlatPattern pattern = BatchBounds.lane(lane).pattern();
        takeInputs(pass.gate().inventory(), pattern, replays);
        for (GenericStack output : pass.log().pattern(lane).getOutputs()) {
            waiting.insert(output.what(), replays * output.amount(), Actionable.MODULATE);
        }
        pass.log().task(lane).aco$consume(replays);
        pass.energy().extractAEPower(replays * pattern.power(), Actionable.MODULATE, PowerMultiplier.CONFIG);
    }

    private static void countRemainder(InsertOutcome outcome) {
        if (outcome == InsertOutcome.PARTIAL_QUEUED && AcoFlags.ENABLE_DIAG) {
            Diag.add(Diag.Counter.BATCH_REMAINDERS, 1);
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

    private static void countFast(long replays, int applied) {
        if (AcoFlags.ENABLE_DIAG) {
            Diag.add(Diag.Counter.BATCH_FAST_PASSES, 1);
            Diag.add(Diag.Counter.BATCH_REPLAYS, replays);
            Diag.add(Diag.Counter.BATCH_COMPRESSED_PUSHES, applied);
        }
    }

    /** The pass being compressed: its gate and log, the CPU's push guard and the grid's energy. */
    private record Pass(TaskGate gate, PassLog log, CpuPushGuard guard, IEnergyService energy) {
    }
}
