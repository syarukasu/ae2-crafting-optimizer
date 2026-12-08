package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.hooks.ticking.TickHandler;
import com.syaru.ae2craftingoptimizer.api.InsertVersioned;
import com.syaru.ae2craftingoptimizer.api.TaskState;
import java.util.function.Function;

/**
 * M4 per-CPU gate around {@code executeCrafting}. A task whose last extraction failed for lack of
 * stock gets null from {@code extractPatternInputs} at once while no insert has reached the CPU
 * inventory since: extraction only removes stock, a reinjection only returns what the same pass took,
 * so the attempt would fail again. Everything else of the loop runs as in AE2, including the
 * {@code getProviders(...).iterator().next()} that advances the provider round robin for a task whose
 * extraction failed. The gate also attributes each successful push of the pass to its task for
 * {@link BatchExecutor}.
 *
 * <p>The gate redirects nothing: it learns the task from the first {@code extractPatternInputs} of
 * each task (every task with work left extracts before anything else, and the pattern is the task
 * map's key), looking the task up in the job's task map.</p>
 */
public final class TaskGate {
    /** Longest a failure record may skip a task, bounding the cost of an unseen insert. */
    static final long SKIP_TTL = 20;
    private static final boolean HELPERS_VETOED = ForeignMixins.gateVetoed();

    private static final LaneClassifier LANES = Lanes::classify;

    private final PassLog log = new PassLog();
    private final LaneClassifier lanes;
    private final PassScope scope = new PassScope();
    private final TaskCursor cursor = new TaskCursor();
    private final PassTasks passTasks = new PassTasks();

    public TaskGate() {
        this(LANES);
    }

    /** A gate whose pushes are classified by {@code lanes} instead of {@link Lanes#classify}. */
    TaskGate(LaneClassifier lanes) {
        this.lanes = lanes;
    }

    LaneClassifier lanes() {
        return lanes;
    }

    /** executeCrafting HEAD; {@code providerLists} is {@code CraftingService.getProviders}. */
    public void begin(Object cpuLogic, ListCraftingInventory cpuInventory,
            Function<IPatternDetails, ? extends Iterable<?>> providerLists) {
        begin(cpuLogic, cpuInventory, providerLists, TickHandler.instance().getCurrentTick());
    }

    /** executeCrafting HEAD at server tick {@code serverTick}. */
    public void begin(Object cpuLogic, ListCraftingInventory cpuInventory,
            Function<IPatternDetails, ? extends Iterable<?>> providerLists, long serverTick) {
        scope.set(cpuLogic, cpuInventory, serverTick);
        passTasks.reset(providerLists);
        cursor.clear();
        log.reset(version());
        PassContext.open(this);
    }

    /** executeCrafting RETURN: closes the pass and hands over its log. */
    public PassLog end() {
        PassContext.close();
        cursor.clear();
        scope.clear();
        passTasks.close();
        return log;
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

    /**
     * Whether the gate allows a replay of the pass that wrote {@code passLog}: the gate is usable, no
     * insert reached the CPU inventory since the pass started, and every task with work left either
     * pushed or gave up at once for lack of stock.
     */
    boolean replayable(PassLog passLog) {
        return passTasks.accounted() && usable() && version() == passLog.startVersion();
    }

    /** Moves the provider round robin of the pass's short tasks as {@code passes} more passes would. */
    void advanceShortTasks(long passes) {
        passTasks.advance(passes);
    }

    /**
     * {@code extractPatternInputs} HEAD: notes a new task, then answers whether the attempt is known to
     * fail. The failure record is kept as it is, so its tick still bounds how long an unseen insert can
     * be missed.
     */
    boolean skipsExtraction(Object sourceInventory, Object details) {
        if (sourceInventory != scope.inventory()) {
            return false;
        }
        if (!cursor.on(details)) {
            select(details);
        }
        TaskState state = cursor.state(details);
        boolean skip = !AcoFlags.ENABLE_DIAG && cursor.predicted() && state != null;
        if (skip) {
            cursor.unpredict();
            passTasks.failed(state, details);
        }
        return skip;
    }

    private void select(Object details) {
        TaskState state = scope.task(details);
        boolean predicted = predictsFailure(state);
        cursor.moveTo(details, state, predicted);
        if (state != null && state.aco$value() > 0) {
            passTasks.visited();
        }
        if (AcoFlags.ENABLE_DIAG && predicted) {
            Diag.add(Diag.Counter.BATCH_VERSION_SKIPS, 1);
        }
    }

    private boolean predictsFailure(TaskState state) {
        return AcoFlags.ENABLE_BATCH_EXECUTOR && state != null && failedSinceLastInsert(state);
    }

    private boolean failedSinceLastInsert(TaskState state) {
        return state.aco$value() > 0 && state.aco$failedVersion() == version() + 1
                && scope.tick() - state.aco$failedTick() < SKIP_TTL && usable();
    }

    /** {@code CraftingCpuHelper.extractPatternInputs} RETURN on the running pass. */
    void extracted(Object sourceInventory, Object details, boolean failed) {
        if (sourceInventory != scope.inventory()) {
            return;
        }
        countFalseSkip(failed);
        cursor.unpredict();
        TaskState state = cursor.state(details);
        if (failed && state != null) {
            recordFailure(state, details);
        }
    }

    /** Diagnostics: a predicted failure that extracted after all was a false skip. */
    private void countFalseSkip(boolean failed) {
        if (AcoFlags.ENABLE_DIAG && cursor.predicted() && !failed) {
            Diag.add(Diag.Counter.BATCH_FALSE_SKIPS, 1);
        }
    }

    private void recordFailure(TaskState state, Object details) {
        passTasks.failed(state, details);
        if (version() >= 0) {
            state.aco$markFailed(version() + 1, scope.tick());
        }
    }

    /** {@code PatternProviderLogic.pushPattern} returned true during the running pass. */
    void pushed(Object provider, IPatternDetails details) {
        TaskState state = cursor.state(details);
        if (state == null) {
            log.taint();
        } else {
            passTasks.pushed(state);
            log.add(provider, state, details);
        }
    }
}
