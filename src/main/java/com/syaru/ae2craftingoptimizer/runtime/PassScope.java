package com.syaru.ae2craftingoptimizer.runtime;

import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.CpuWaitingHost;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.api.TaskState;
import java.util.Map;

/** The CPU, inventory, job task map and server tick of the running {@code executeCrafting} pass. */
final class PassScope {
    private Object cpu;
    private ListCraftingInventory inventory;
    private Map<?, ?> tasks;
    private long tick;

    void set(Object cpuLogic, ListCraftingInventory cpuInventory, long serverTick) {
        cpu = cpuLogic;
        inventory = cpuInventory;
        tick = serverTick;
        tasks = cpuLogic instanceof CpuWaitingHost host && host.aco$job() instanceof JobAccess job
                ? job.aco$tasks() : null;
    }

    /** Pass end: the task map is not kept past the pass. */
    void clear() {
        tasks = null;
    }

    Object cpu() {
        return cpu;
    }

    ListCraftingInventory inventory() {
        return inventory;
    }

    long tick() {
        return tick;
    }

    /** The job's task for {@code details} (one hash lookup), or null. */
    TaskState task(Object details) {
        Object state = tasks == null ? null : tasks.get(details);
        return state instanceof TaskState task ? task : null;
    }
}
