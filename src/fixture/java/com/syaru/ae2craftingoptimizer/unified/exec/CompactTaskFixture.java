package com.syaru.ae2craftingoptimizer.unified.exec;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.core.BigCounts;
import com.syaru.ae2craftingoptimizer.v3.job.JobMeta;
import com.syaru.ae2craftingoptimizer.v3.job.TaskRows;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.plan.PlanHeader;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** A count transitions back to a long independently of its neighbors. Slot claims are local to each draw. */
public final class CompactTaskFixture {
    private CompactTaskFixture() {
    }

    public static void main(String[] args) {
        counts();
        progress();
        bounds();
        claims();
        System.out.println("Compact task fixture passed: 10^1024, mixed counts, distinct and shared inputs");
    }

    private static void counts() {
        TaskRows rows = new TaskRows(4);
        BigInteger limit = BigInteger.TEN.pow(1024);
        TaskState high = rows.add(1, limit);
        TaskState low = rows.add(7, BigInteger.TEN);
        TaskState edge = rows.add(9, BigInteger.ONE.shiftLeft(63));
        TaskState max = rows.add(4, BigInteger.valueOf(Long.MAX_VALUE));
        high.markBlockedOn(3, 7, 8);
        low.markBlockedAtVersions(22, 33);
        low.clearBlockedVersion();
        low.decrementByLong(50);
        edge.decrementByLong(1);
        check(edge.remainingClamped() == Long.MAX_VALUE && edge.remainingExecutions().equals(max.remainingExecutions()));
        edge.decrementByLong(1);
        high.decrementByLong(Long.MAX_VALUE);
        check(high.remainingExecutions().equals(limit.subtract(BigInteger.valueOf(Long.MAX_VALUE))));
        check(high.isBlockedAt(7, 8) && high.blockerKeyId() == 3 && low.isDone());
        check(max.remainingClamped() == Long.MAX_VALUE && edge.remainingClamped() == Long.MAX_VALUE - 1);
        check(!low.isBlockedAt(22, 33) && low.blockerKeyId() == -1);
    }

    private static void progress() {
        BigInteger limit = BigInteger.TEN.pow(1024);
        JobMeta job = new JobMeta(UUID.randomUUID(), 2, new PlanHeader(42, limit, BigInteger.ONE, false), 18);
        check(job.completedTarget().signum() == 0);
        job.addCompleted(BigInteger.valueOf(7));
        check(job.remainingTarget() == job.remainingTarget());
        check(job.remainingTarget().add(job.completedTarget()).equals(limit));
        check(job.completedTarget().equals(BigInteger.valueOf(7)));
        job.addCompleted(limit);
        check(job.completedTarget().equals(limit) && job.remainingTarget().signum() == 0);
    }

    private static void bounds() {
        BigCountTable table = new BigCountTable();
        for (BigInteger n : new BigInteger[]{BigInteger.ZERO, BigInteger.TEN, BigInteger.valueOf(Long.MAX_VALUE),
                BigInteger.ONE.shiftLeft(63), BigInteger.ONE.shiftLeft(75), BigInteger.TEN.pow(1024)}) {
            table.setExact(49, n);
            for (long per : new long[]{1, 2, 3, 1000, Long.MAX_VALUE}) {
                for (long cap : new long[]{1, 100000L, Long.MAX_VALUE}) {
                    long actual = BigCounts.boundBatchMultiplier(table, 49, per, cap);
                    check(actual == n.divide(BigInteger.valueOf(per)).min(BigInteger.valueOf(cap)).longValueExact());
                }
            }
        }
    }

    private static void claims() {
        Random random = new Random(173);
        for (int test = 0; test < 1200; test++) {
            int[] ids = new int[1 + random.nextInt(50)];
            for (int i = 0; i < ids.length; i++) {
                ids[i] = random.nextInt(2) == 0 ? random.nextInt(8) : 1000 + i;
            }
            JobDraws.Keys keys = new JobDraws.Keys(new int[]{0, ids.length}, ids);
            Map<Integer, Long> ref = new HashMap<>();
            for (int i = 0; i < ids.length; i++) {
                check(keys.claimed(i) == ref.getOrDefault(ids[i], 0L));
                long value = random.nextInt(1000);
                ref.merge(ids[i], value, Long::sum);
                keys.claim(i, value);
            }
            keys.begin();
            for (int i = 0; i < ids.length; i++) {
                check(keys.claimed(i) == 0L && keys.id(i) == ids[i]);
            }
        }
    }

    private static void check(boolean valid) {
        if (!valid) {
            throw new AssertionError("compact task state differed");
        }
    }
}
