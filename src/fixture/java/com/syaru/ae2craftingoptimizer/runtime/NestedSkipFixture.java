package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.waiting.GridWaiting;
import java.util.ArrayList;
import java.util.List;

/**
 * The re-entry skip of {@code CraftingServiceWaitingMixin}: the call the jobs' rest makes skips the jobs,
 * and only that call. A CPU that, taking the rest, inserts again (the same key or another) reaches the
 * jobs as any call does; a call that throws leaves nothing armed. The service below is the mixin's
 * {@code insertIntoCpus} reduced to its order of steps: skip check at the head, jobs, then the rest.
 */
public final class NestedSkipFixture {
    private NestedSkipFixture() {
    }

    public static void main(String[] args) {
        restSkipsTheJobsOnce();
        nestedCallsReachTheJobs();
        throwingRestLeavesNothingArmed();
        System.out.println("Nested skip fixture passed (rest skips once, nested same and other key reach the jobs, "
                + "a throw leaves nothing armed)");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /** The mixin's order of steps over a scripted jobs list and CPU. */
    private static final class Service {
        final GridWaiting.NestedSkip skip = new GridWaiting.NestedSkip();
        final List<String> jobOffers = new ArrayList<>();
        long jobsTake;
        String cpuInsertsAgain;
        boolean cpuThrows;

        long insert(String key, long amount) {
            long taken = takeIntoJobs(key, amount);
            return taken > 0 ? taken : cpu(key, amount);
        }

        private long takeIntoJobs(String key, long amount) {
            if (skip.spend()) {
                return 0;
            }
            jobOffers.add(key);
            long taken = Math.min(amount, jobsTake);
            jobsTake -= taken;
            return taken <= 0 ? 0 : taken + rest(key, amount - taken);
        }

        private long rest(String key, long rest) {
            if (rest <= 0) {
                return 0;
            }
            skip.arm();
            try {
                return insert(key, rest);
            } finally {
                skip.disarm();
            }
        }

        private long cpu(String key, long amount) {
            if (cpuThrows) {
                throw new IllegalStateException("cpu failed");
            }
            String again = cpuInsertsAgain;
            cpuInsertsAgain = null;
            if (again != null) {
                insert(again, 1);
            }
            return amount;
        }
    }

    private static void restSkipsTheJobsOnce() {
        Service service = new Service();
        service.jobsTake = 3;
        check(service.insert("gold", 10) == 10, "jobs 3, CPUs the 7 left");
        check(service.jobOffers.equals(List.of("gold")), "the rest's own call does not offer to the jobs again");
        service.jobsTake = 2;
        check(service.insert("gold", 5) == 5 && service.jobOffers.size() == 2, "the next outside call offers again");
    }

    private static void nestedCallsReachTheJobs() {
        Service service = new Service();
        service.jobsTake = 3;
        service.cpuInsertsAgain = "redstone";
        service.insert("gold", 10);
        check(service.jobOffers.equals(List.of("gold", "redstone")),
                "a CPU's own insert inside the rest offers to the jobs: " + service.jobOffers);
        service.jobsTake = 3;
        service.cpuInsertsAgain = "gold";
        service.insert("gold", 10);
        check(service.jobOffers.equals(List.of("gold", "redstone", "gold", "gold")),
                "also of the same key: " + service.jobOffers);
    }

    private static void throwingRestLeavesNothingArmed() {
        Service service = new Service();
        service.jobsTake = 3;
        service.cpuThrows = true;
        try {
            service.insert("gold", 10);
            throw new AssertionError("expected the CPU's exception");
        } catch (IllegalStateException expected) {
            check(expected.getMessage().equals("cpu failed"), "the CPU's exception goes on");
        }
        service.cpuThrows = false;
        service.jobsTake = 1;
        service.insert("gold", 1);
        check(service.jobOffers.size() == 2, "after the throw the next call offers to the jobs");
        check(!service.skip.spend(), "nothing is left armed");
    }
}
