package com.syaru.ae2craftingoptimizer.big;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.BigOrderHolder;
import java.math.BigInteger;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Public entry point for big orders: amounts of any size, run on one CPU as a series of AE2 jobs.
 * Other mods (AQE) use this class only; everything else in this package may change.
 */
public final class BigOrders {
    public static final int API_VERSION = 4;
    /** Planner steps allowed per attempt before a plan counts as too complex. */
    public static final long STEP_BUDGET = 2_000_000;
    private static final ExecutorService PLANNERS = Executors.newFixedThreadPool(2, runnable -> {
        Thread thread = new Thread(runnable, "ACO big order planner");
        thread.setDaemon(true);
        return thread;
    });

    private BigOrders() {
    }

    /** The executor the planners of all CPUs share. */
    public static Executor planners() {
        return PLANNERS;
    }

    /** Whether this CPU can carry big orders. */
    public static boolean supports(ICraftingCPU cpu) {
        return cpu instanceof BigOrderHolder;
    }

    /** Queues {@code amount} of {@code what} on the CPU; false if the CPU cannot carry big orders. */
    public static boolean submit(ICraftingCPU cpu, AEKey what, BigInteger amount) {
        if (!(cpu instanceof BigOrderHolder holder)) {
            return false;
        }
        holder.aco$bigOrders().add(what, amount);
        return true;
    }

    /** The CPU's orders, or null if it cannot carry any. */
    public static OrderStack of(ICraftingCPU cpu) {
        return cpu instanceof BigOrderHolder holder ? holder.aco$bigOrders() : null;
    }

    /** How many big orders the CPU carries, staged ones included. */
    public static int count(ICraftingCPU cpu) {
        OrderStack stack = of(cpu);
        return stack == null ? 0 : stack.orders().size();
    }

    public static boolean cancel(ICraftingCPU cpu) {
        OrderStack stack = of(cpu);
        if (stack == null) {
            return false;
        }
        stack.cancelAll();
        return true;
    }
}
