package com.syaru.ae2craftingoptimizer.big;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.BigOrderHolder;
import com.syaru.ae2craftingoptimizer.api.ClusterOwner;
import java.math.BigInteger;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Public entry point for big orders: amounts of any size, run on one CPU as a series of AE2 jobs.
 * Other mods (AQE) use this class only, and its methods take the CPU as {@code Object} so they can be
 * called reflectively; everything else in this package may change.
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

    /**
     * The holder of a CPU's big orders: the CPU itself (AE2), or the cluster a sub-CPU belongs to
     * (Advanced AE, whose idle cluster is listed as its remaining-capacity CPU). Null if none.
     */
    public static BigOrderHolder holder(Object cpu) {
        if (cpu instanceof BigOrderHolder holder) {
            return holder;
        }
        return cpu instanceof ClusterOwner owner && owner.aco$cluster() instanceof BigOrderHolder holder ? holder
                : null;
    }

    /** Whether this CPU (or cluster) can carry big orders. */
    public static boolean supports(Object cpu) {
        return holder(cpu) != null;
    }

    /** Queues {@code amount} of {@code what} on the CPU; false if the CPU cannot carry big orders. */
    public static boolean submit(Object cpu, AEKey what, BigInteger amount) {
        BigOrderHolder holder = holder(cpu);
        if (holder == null) {
            return false;
        }
        holder.aco$bigOrders().add(what, amount);
        BigOrderTicker.register(holder);
        return true;
    }

    /** The CPU's orders, or null if it cannot carry any. */
    public static OrderStack of(Object cpu) {
        BigOrderHolder holder = holder(cpu);
        return holder == null ? null : holder.aco$bigOrders();
    }

    /** How many big orders the CPU (or cluster) carries, staged ones included. */
    public static int count(Object cpu) {
        OrderStack stack = of(cpu);
        return stack == null ? 0 : stack.orders().size();
    }

    /**
     * How many of the CPU's jobs are big order windows (0 or 1): a display that counts big orders
     * separately can leave these out of its ordinary job count.
     */
    public static int windows(Object cpu) {
        OrderStack stack = of(cpu);
        return stack == null || stack.isEmpty() || stack.orders().get(stack.orders().size() - 1).status()
                != BigOrder.RUNNING ? 0 : 1;
    }

    public static boolean cancel(Object cpu) {
        OrderStack stack = of(cpu);
        if (stack == null) {
            return false;
        }
        stack.cancelAll();
        return true;
    }
}
