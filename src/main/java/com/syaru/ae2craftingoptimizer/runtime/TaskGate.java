package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.hooks.ticking.TickHandler;
import com.syaru.ae2craftingoptimizer.api.InsertVersioned;
import com.syaru.ae2craftingoptimizer.api.TaskState;
import java.util.Iterator;
import java.util.Map;

/**
 * M4 per-CPU gate around {@code executeCrafting}. A task whose last extraction failed for lack of
 * stock is skipped in O(1) while no insert has reached the CPU inventory since: extraction only
 * removes stock, a reinjection only returns what the same pass took, so it would fail again. The
 * walk order of the task map is untouched; skipping only consumes entries the loop would visit.
 * The gate also attributes each successful push of the pass to its task for {@link BatchExecutor}.
 */
public final class TaskGate {
    /** Longest a failure record may skip a task, bounding the cost of an unseen insert. */
    static final long SKIP_TTL = 20;
    private static final boolean HELPERS_VETOED = ForeignMixins.gateVetoed();

    private final PassLog log = new PassLog();
    private Object cpu;
    private ListCraftingInventory inventory;
    private long tick;
    private Map.Entry<?, ?> current;
    private boolean predicted;

    /** executeCrafting HEAD. */
    public void begin(Object cpuLogic, ListCraftingInventory cpuInventory) {
        cpu = cpuLogic;
        inventory = cpuInventory;
        tick = TickHandler.instance().getCurrentTick();
        current = null;
        predicted = false;
        log.reset(version());
        PassContext.open(this);
    }

    /** executeCrafting RETURN: closes the pass and hands over its log. */
    public PassLog end() {
        PassContext.close();
        current = null;
        return log;
    }

    public Object cpu() {
        return cpu;
    }

    public ListCraftingInventory inventory() {
        return inventory;
    }

    /** Whether nothing but this mod and listed compatible mods touch the CPU, helper and inventory. */
    public boolean usable() {
        return !HELPERS_VETOED && cpu != null && !ForeignMixins.cpuVetoed(cpu.getClass()) && version() >= 0;
    }

    /** The CPU inventory's insert version, or -1 without the version mixin. */
    public long version() {
        return inventory instanceof InsertVersioned versioned ? versioned.aco$insertVersion() : -1;
    }

    /** The redirected {@code Iterator.next()} of the task loop. Always returns the last entry visited. */
    public Object next(Iterator<?> tasks) {
        Object entry = tasks.next();
        while (tasks.hasNext() && skippable(entry)) {
            entry = tasks.next();
        }
        select(entry);
        return entry;
    }

    private boolean skippable(Object entry) {
        return !AcoFlags.ENABLE_DIAG && waitsForStock(entry);
    }

    private boolean waitsForStock(Object entry) {
        return AcoFlags.ENABLE_BATCH_EXECUTOR && entry instanceof Map.Entry<?, ?> row
                && row.getValue() instanceof TaskState state && failedSinceLastInsert(state);
    }

    private boolean failedSinceLastInsert(TaskState state) {
        return state.aco$value() > 0 && state.aco$failedVersion() == version() + 1
                && tick - state.aco$failedTick() < SKIP_TTL && usable();
    }

    private void select(Object entry) {
        current = entry instanceof Map.Entry<?, ?> row ? row : null;
        predicted = AcoFlags.ENABLE_DIAG && waitsForStock(entry);
        if (predicted) {
            Diag.add(Diag.Counter.BATCH_VERSION_SKIPS, 1);
        }
    }

    private TaskState currentTask(Object details) {
        return current != null && current.getKey() == details && current.getValue() instanceof TaskState state
                ? state : null;
    }

    /** {@code CraftingCpuHelper.extractPatternInputs} RETURN on the running pass. */
    void extracted(Object sourceInventory, Object details, boolean failed) {
        if (sourceInventory != inventory) {
            return;
        }
        if (AcoFlags.ENABLE_DIAG && predicted && !failed) {
            Diag.add(Diag.Counter.BATCH_FALSE_SKIPS, 1);
        }
        predicted = false;
        recordFailure(currentTask(details), failed);
    }

    private void recordFailure(TaskState state, boolean failed) {
        if (failed && state != null && version() >= 0) {
            state.aco$markFailed(version() + 1, tick);
        }
    }

    /** {@code PatternProviderLogic.pushPattern} returned true during the running pass. */
    void pushed(Object provider, IPatternDetails details) {
        TaskState state = currentTask(details);
        if (state == null) {
            log.taint();
        } else {
            log.add(provider, state, details);
        }
    }

}
