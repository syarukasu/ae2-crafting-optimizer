package com.syaru.ae2craftingoptimizer.v3.quantum;

/**
 * The operation budget of each job on a crafting CPU or quantum computer, per tick.
 *
 * <p>Advanced AE runs each job of a quantum computer on its own sub-CPU, and each sub-CPU asks the
 * cluster for its co-processors: every job gets {@code coProcessors + 1} operations per tick, however
 * many jobs run. A v3 job gets exactly that too. Splitting one budget between the jobs (a fair share)
 * would run each of them slower than Advanced AE runs it, which is a parallelism limit, so there is no
 * split: a job stalled on materials or busy machines spends nothing and takes nothing from the others,
 * and a job that ran out of work is never asked again in the same tick.
 */
public final class CoprocessorAllocator {
    private CoprocessorAllocator() {
    }

    /** The operations one job runs per tick on a CPU with {@code coProcessors} co-processors. */
    public static long opsPerJob(final int coProcessors) {
        return Math.max(0, coProcessors) + 1L;
    }
}
