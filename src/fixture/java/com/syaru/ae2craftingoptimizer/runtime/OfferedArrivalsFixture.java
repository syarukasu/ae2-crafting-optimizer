package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.waiting.OfferedArrivals;
import com.syaru.ae2craftingoptimizer.v3.job.JobMeta;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.PlanHeader;
import java.math.BigInteger;
import java.util.List;
import java.util.UUID;

/**
 * A final output that no requester takes is counted once, although the crafting service offers the arrival to
 * the v3 jobs and then calls the logic that shows the job: the order ends with its last product, not at half.
 * An insert another mod makes into the logic itself still counts.
 */
public final class OfferedArrivalsFixture {
    private static final int PRODUCT = 7;

    private OfferedArrivalsFixture() {
    }

    public static void main(String[] args) {
        finalOutputCountsOnce();
        directInsertCounts();
        nestedAndLeftOver();
        System.out.println("Offered arrivals fixture passed (a final output counts once, a direct insert counts, "
                + "nested calls and what an earlier tick left behind)");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /** The mixins' order of steps over a real job: the jobs, then the shown logic's insert, then storage. */
    private static final class Service {
        final OfferedArrivals<String> offered = new OfferedArrivals<>();
        final WaitingBitMask mask = new WaitingBitMask();
        final UnifiedJob job;
        long stored;

        Service(long ordered) {
            job = new UnifiedJob(new JobMeta(UUID.randomUUID(), 0,
                    new PlanHeader(PRODUCT, BigInteger.valueOf(ordered), BigInteger.ZERO, false), 0L), List.of());
            job.expectOutput(PRODUCT, BigInteger.valueOf(ordered), mask);
        }

        void arrive(long amount, long tick) {
            long taken = job.acceptInsertedLong(PRODUCT, amount, mask);
            offered.enter("product", tick);
            taken += logicInsert(amount - taken, tick);
            offered.leave();
            stored += amount - taken;
        }

        long logicInsert(long amount, long tick) {
            return offered.holds("product", tick) ? 0L : job.acceptInsertedLong(PRODUCT, amount, mask);
        }

        long made() {
            return job.meta().completedTarget().longValueExact();
        }
    }

    private static void finalOutputCountsOnce() {
        Service service = new Service(300);
        for (int batch = 1; batch <= 18; batch++) {
            service.arrive(16, batch);
            check(service.made() == 16L * batch && service.stored == 16L * batch,
                    "batch " + batch + " made " + service.made() + " stored " + service.stored);
            check(!service.job.isFinished(), "not finished at " + service.made());
        }
        service.arrive(12, 19);
        check(service.job.isFinished() && service.made() == 300 && service.stored == 300, "ends with the last product");
    }

    private static void directInsertCounts() {
        Service service = new Service(10);
        service.logicInsert(4, 1);
        check(service.made() == 4, "another mod's insert into the logic counts");
        service.arrive(6, 1);
        check(service.made() == 10, "and the service's after it");
    }

    private static void nestedAndLeftOver() {
        OfferedArrivals<String> offered = new OfferedArrivals<>();
        offered.enter("gold", 5);
        offered.enter("redstone", 5);
        check(offered.holds("redstone", 5) && !offered.holds("gold", 5), "the inner call's key");
        offered.leave();
        check(offered.holds("gold", 5), "the outer call goes on");
        check(!offered.holds("gold", 6), "nothing holds in a later tick");
        offered.enter("iron", 6);
        offered.leave();
        check(!offered.holds("gold", 6), "what an earlier tick left behind is dropped");
        offered.leave();
        check(!offered.holds("iron", 6), "leaving twice does nothing");
    }
}
