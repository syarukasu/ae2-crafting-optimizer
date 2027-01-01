package com.syaru.ae2craftingoptimizer.v3.runtime;

import com.syaru.ae2craftingoptimizer.v3.job.AwaitingJobs;
import com.syaru.ae2craftingoptimizer.v3.job.JobRegistry;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.math.BigInteger;
import java.util.List;
import java.util.function.IntPredicate;

/**
 * Hands an inserted key to the jobs that await it, as AE2's {@code CraftingService.insertIntoCpus} hands it to
 * its CPUs: every call starts at the first job, in registration order; each job takes what it awaits, as much
 * as it awaits, and the next job is offered what the jobs before it did not take. A job's take is what its
 * {@code CraftingCpuLogic.insert} returns: for an awaited final output, it counts the whole amount as delivered
 * and returns what its requester took, so the rest goes on to the next job and then to ME storage, as in AE2. A
 * simulation walks the same order and moves nothing. Jobs that left the registry during the call (cancelled,
 * finished, moved) are skipped, as AE2's CPU with no job takes nothing; jobs that joined it wait for the next call.
 * A job that awaits none of the key would take nothing, so only those that do are asked ({@link AwaitingJobs}).
 */
final class JobRouting {
    private final JobRegistry jobs;
    private final WaitingBitMask mask;

    JobRouting(final JobRegistry jobs, final WaitingBitMask mask) {
        this.jobs = jobs;
        this.mask = mask;
    }

    long routeLong(final int keyId, final long amount, final boolean simulate) {
        final AwaitingJobs awaiting = this.jobs.awaiting();
        final long end = awaiting.end();
        long taken = 0L;
        AwaitingJobs.Seat seat = awaiting.next(keyId, -1L);
        while (seat != null && seat.order() < end && taken < amount) {
            taken += offerLong(seat.job(), keyId, amount - taken, simulate);
            seat = awaiting.next(keyId, seat.order());
        }
        return taken;
    }

    /** {@link #routeLong} of a key that may stand for another one a job awaits. */
    long routeStandIn(final int keyId, final long amount, final boolean simulate, final IntPredicate stands) {
        final List<UnifiedJob> rows = this.jobs.activeJobs();
        final int epoch = this.jobs.epoch();
        long taken = 0L;
        for (int index = 0; index < rows.size() && taken < amount; index++) {
            final UnifiedJob job = rows.get(index);
            final int awaited = current(job, epoch) ? job.awaited(keyId, stands) : UnifiedJob.NOT_AWAITED;
            if (awaited != UnifiedJob.NOT_AWAITED) {
                final BigInteger rest = BigInteger.valueOf(amount - taken);
                taken += (simulate ? job.acceptableAs(awaited, keyId, rest)
                        : job.acceptInsertedAs(awaited, keyId, rest, this.mask)).longValue();
            }
        }
        return taken;
    }

    BigInteger route(final int keyId, final BigInteger amount, final boolean simulate) {
        final AwaitingJobs awaiting = this.jobs.awaiting();
        final long end = awaiting.end();
        BigInteger taken = BigInteger.ZERO;
        AwaitingJobs.Seat seat = awaiting.next(keyId, -1L);
        while (seat != null && seat.order() < end && taken.compareTo(amount) < 0) {
            taken = taken.add(offer(seat.job(), keyId, amount.subtract(taken), simulate));
            seat = awaiting.next(keyId, seat.order());
        }
        return taken;
    }

    private long offerLong(final UnifiedJob job, final int keyId, final long amount, final boolean simulate) {
        return simulate ? job.acceptableLong(keyId, amount) : job.acceptInsertedLong(keyId, amount, this.mask);
    }

    private BigInteger offer(final UnifiedJob job, final int keyId, final BigInteger amount,
            final boolean simulate) {
        return simulate ? job.acceptable(keyId, amount) : job.acceptInserted(keyId, amount, this.mask);
    }

    /** Whether {@code job} of the walked list is still registered: always, unless membership changed. */
    private boolean current(final UnifiedJob job, final int epoch) {
        return epoch == this.jobs.epoch() || this.jobs.holds(job);
    }
}
