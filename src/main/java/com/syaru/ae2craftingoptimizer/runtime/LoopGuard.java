package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.InsertVersioned;
import com.syaru.ae2craftingoptimizer.api.TaskState;
import java.util.function.Function;

/**
 * Watchdog guard of AE2's own task loop, for the jobs a CPU logic keeps itself (the slow path; standard
 * crafts otherwise run on the v3 engine). AE2's {@code tickCraftingLogic} repeats {@code executeCrafting}
 * while it pushes, and each pass extracts the inputs of every task: a task that cannot push would extract,
 * walk its providers and reinject in every pass, O(passes x tasks) per tick (Issue #262's hang). Such a
 * task is left out of the loop ({@link TaskMap}):
 *
 * <ul>
 *   <li>dormant: every provider of its pattern was busy or refused it in this tick, a whole round of its
 *       provider cycle, so later passes of the tick would end the same;</li>
 *   <li>short: its last extraction failed for lack of stock and no insert reached the CPU inventory since
 *       (extraction only removes stock), at most {@link #SKIP_TTL} ticks; the provider step AE2 would take
 *       is owed and taken when the task is next looped over or the tick ends.</li>
 * </ul>
 *
 * <p>Every other call of the loop runs as compiled, so a pass pushes exactly what AE2's would, and other
 * mods' hooks inside {@code executeCrafting} (AE2 Machines, Thunderbolt) still run.</p>
 */
public final class LoopGuard {
    /** Longest a failure record may skip a task, bounding the cost of an unseen insert. */
    static final long SKIP_TTL = 20;
    private static final boolean HELPERS_VETOED = ForeignMixins.gateVetoed();

    private final PassScope scope = new PassScope();
    private final TaskCursor cursor = new TaskCursor();
    private final PassTasks passTasks = new PassTasks();

    /** executeCrafting HEAD at server tick {@code serverTick}; {@code providerLists} is {@code getProviders}. */
    public void begin(Object cpuLogic, ListCraftingInventory cpuInventory,
            Function<IPatternDetails, ? extends Iterable<?>> providerLists, long serverTick) {
        scope.set(cpuLogic, cpuInventory, serverTick);
        passTasks.reset(providerLists);
        cursor.clear();
        PassContext.open(this);
        if (scope.tasks() != null && usable()) {
            scope.tasks().arm(this);
        }
    }

    /** executeCrafting RETURN: the pass is over. */
    public void end() {
        PassContext.close();
        cursor.clear();
        scope.clear();
    }

    public Object cpu() {
        return scope.cpu();
    }

    public ListCraftingInventory inventory() {
        return scope.inventory();
    }

    /** Whether nothing but this mod and listed compatible mods touch the CPU, helper and inventory. */
    public boolean usable() {
        return !HELPERS_VETOED && cpu() != null && !ForeignMixins.cpuVetoed(cpu().getClass()) && version() >= 0;
    }

    /** The CPU inventory's insert version, or -1 without the version mixin. */
    public long version() {
        return scope.inventory() instanceof InsertVersioned versioned ? versioned.aco$insertVersion() : -1;
    }

    /** The CPU's {@code tickCraftingLogic} RETURN: the provider steps still owed are taken. */
    public void tickEnd() {
        passTasks.debt().settleAll();
    }

    /** The task loop ({@link TaskMap}) reaches a task it keeps: the provider steps it is owed are taken. */
    void looping(IPatternDetails details) {
        passTasks.debt().settle(details);
    }

    /** Whether the pass leaves a task out of AE2's loop: dormant in this tick, or known short of stock. */
    boolean skips(IPatternDetails details, Object value) {
        if (!(value instanceof TaskState state) || state.aco$value() <= 0) {
            return false;
        }
        if (state.aco$dormantTick() == scope.tick() + 1) {
            Diag.count(Diag.Counter.BATCH_DORMANT_SKIPS);
            return true;
        }
        if (AcoFlags.ENABLE_DIAG || !predictsFailure(state)) {
            return false;
        }
        passTasks.debt().owe(details, 1);
        return true;
    }

    /**
     * {@code reinjectPatternInputs} HEAD outside an extraction: AE2's loop gives the running task's inputs
     * back after trying every provider it could. The task is dormant for the rest of the tick when every
     * provider of its pattern is busy or refused it in this tick.
     */
    void loopReinject(Object target, PushRefusals refusals) {
        if (target == scope.inventory() && !cursor.extracting() && refusals != null) {
            Object details = cursor.details();
            TaskState state = cursor.state(details);
            if (state != null && saturated(details, refusals)) {
                state.aco$markDormant(scope.tick() + 1);
            }
        }
    }

    private boolean saturated(Object details, PushRefusals refusals) {
        return details instanceof IPatternDetails pattern && passTasks.saturated(pattern, refusals);
    }

    /** {@code extractPatternInputs} HEAD: notes a new task, then answers whether the attempt is known to fail. */
    boolean skipsExtraction(Object sourceInventory, Object details) {
        if (sourceInventory != scope.inventory()) {
            return false;
        }
        if (!cursor.on(details)) {
            TaskState state = scope.task(details);
            cursor.moveTo(details, state, predictsFailure(state));
        }
        cursor.extracting(true);
        boolean skip = !AcoFlags.ENABLE_DIAG && cursor.predicted() && cursor.state(details) != null;
        if (skip) {
            cursor.extracting(false);
            cursor.unpredict();
        }
        return skip;
    }

    private boolean predictsFailure(TaskState state) {
        return state != null && state.aco$value() > 0 && state.aco$failedVersion() == version() + 1
                && scope.tick() - state.aco$failedTick() < SKIP_TTL && usable();
    }

    /** {@code CraftingCpuHelper.extractPatternInputs} RETURN on the running pass. */
    void extracted(Object sourceInventory, Object details, boolean failed) {
        if (sourceInventory != scope.inventory()) {
            return;
        }
        cursor.extracting(false);
        cursor.unpredict();
        TaskState state = cursor.state(details);
        if (failed && state != null && version() >= 0) {
            state.aco$markFailed(version() + 1, scope.tick());
        }
    }
}
