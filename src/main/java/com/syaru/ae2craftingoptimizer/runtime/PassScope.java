package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.CpuWaitingHost;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.api.TaskState;
import java.util.Map;

/** The CPU, inventory, job task map and server tick of the running {@code executeCrafting} pass. */
final class PassScope {
    private Object cpu;
    private ListCraftingInventory inventory;
    private TaskMap tasks;
    private long tick;

    void set(Object cpuLogic, ListCraftingInventory cpuInventory, long serverTick) {
        cpu = cpuLogic;
        inventory = cpuInventory;
        tick = serverTick;
        tasks = cpuLogic instanceof CpuWaitingHost host && host.aco$job() instanceof JobAccess job
                ? wrapped(job) : null;
    }

    /** The job's task map, wrapped in place on the job's first pass. */
    private static TaskMap wrapped(JobAccess job) {
        Map<IPatternDetails, ?> current = job.aco$tasks();
        if (current == null) {
            return null;
        }
        TaskMap map = TaskMap.of(current);
        if (map != current) {
            job.aco$tasks(map);
        }
        return map;
    }

    /** The running pass's task map, or null without a job. */
    TaskMap tasks() {
        return tasks;
    }

    /** Pass end: the task map is disarmed and not kept past the pass. */
    void clear() {
        if (tasks != null) {
            tasks.arm(null);
        }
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
