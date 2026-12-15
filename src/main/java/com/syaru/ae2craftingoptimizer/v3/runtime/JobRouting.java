package com.syaru.ae2craftingoptimizer.v3.runtime;

import com.syaru.ae2craftingoptimizer.v3.job.JobRegistry;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import java.math.BigInteger;
import java.util.Arrays;
import java.util.List;

/**
 * Hands an inserted key to the jobs that await it. Each job takes what it awaits, as much as it awaits,
 * and only what no job claimed goes to the next job. A completed target that the requester does not
 * keep goes on to ME storage. Count it towards that order only, never as a second delivery. Where AE2 always
 * starts at its first CPU, each key here keeps its own turn: once a job has actually taken some of a
 * key, the next insertion of that key starts at the job after it, so that an order registered later is
 * not starved of an intermediate that earlier orders keep awaiting. A simulation starts at the same turn
 * and moves nothing. Jobs that left the registry during the call (cancelled, finished, moved) are
 * skipped; jobs that joined it wait for the next call.
 */
final class JobRouting {
    private final JobRegistry jobs;
    private final WaitingBitMask mask;
    /** Per key, the last recipient plus one. Zero means no previous delivery. */
    private int[] turns = new int[0];

    JobRouting(final JobRegistry jobs, final WaitingBitMask mask) {
        this.jobs = jobs;
        this.mask = mask;
    }

    long routeLong(final int keyId, final long amount, final boolean simulate) {
        final List<UnifiedJob> rows = this.jobs.activeJobs();
        final int count = rows.size();
        final int epoch = this.jobs.epoch();
        final int start = start(keyId, count);
        long taken = 0L;
        long remaining = amount;
        int last = -1;
        for (int step = 0; step < count && remaining > 0L; step++) {
            final int index = wrap(start + step, count);
            final UnifiedJob job = rows.get(index);
            if (!current(job, epoch)) {
                continue;
            }
            final long due = finalWaitLong(job, keyId);
            final long got = offerLong(job, keyId, remaining, simulate);
            final long credited = Math.max(got, Math.min(due, remaining));
            if (credited > 0L) {
                taken += got;
                remaining -= credited;
                last = index;
            }
        }
        turn(keyId, last, simulate);
        return taken;
    }

    BigInteger route(final int keyId, final BigInteger amount, final boolean simulate) {
        final List<UnifiedJob> rows = this.jobs.activeJobs();
        final int count = rows.size();
        final int epoch = this.jobs.epoch();
        final int start = start(keyId, count);
        BigInteger taken = BigInteger.ZERO;
        BigInteger remaining = amount;
        int last = -1;
        for (int step = 0; step < count && remaining.signum() > 0; step++) {
            final int index = wrap(start + step, count);
            final UnifiedJob job = rows.get(index);
            if (!current(job, epoch)) {
                continue;
            }
            final BigInteger due = finalWait(job, keyId);
            final BigInteger got = offer(job, keyId, remaining, simulate);
            final BigInteger credited = got.max(due.min(remaining));
            if (credited.signum() > 0) {
                taken = taken.add(got);
                remaining = remaining.subtract(credited);
                last = index;
            }
        }
        turn(keyId, last, simulate);
        return taken;
    }

    private static long finalWaitLong(final UnifiedJob job, final int keyId) {
        return keyId == job.meta().targetKeyId() && !job.isCancelled() ? job.waitingFor().getLongClamped(keyId) : 0L;
    }

    private static BigInteger finalWait(final UnifiedJob job, final int keyId) {
        return keyId == job.meta().targetKeyId() && !job.isCancelled() ? job.waitingFor().getBig(keyId) : BigInteger.ZERO;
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

    private int start(final int keyId, final int count) {
        if (keyId < 0 || keyId >= this.turns.length) {
            return 0;
        }
        final int turn = this.turns[keyId];
        // A sole waiter is very often the same job again. This is only a starting hint.
        final int index = turn > 0 && this.mask.refCount(keyId) == 1 ? turn - 1 : turn;
        return index < count ? index : index % count;
    }

    private static int wrap(final int index, final int count) {
        return index < count ? index : index - count;
    }

    /** After a delivery some job took part of, the key's next insertion starts at the job after it. */
    private void turn(final int keyId, final int last, final boolean simulate) {
        if (simulate || last < 0 || keyId < 0) {
            return;
        }
        if (keyId >= this.turns.length) {
            this.turns = Arrays.copyOf(this.turns, Math.max(keyId + 1, this.turns.length * 2));
        }
        this.turns[keyId] = last + 1;
    }
}
