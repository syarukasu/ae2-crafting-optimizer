package com.syaru.ae2craftingoptimizer.v3.fixture;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.InventoryReturnSink;
import com.syaru.ae2craftingoptimizer.v3.job.JobRegistry;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import java.math.BigInteger;
import java.util.UUID;

/**
 * A job's CPU inventory going back to the network ({@link UnifiedJob#flushCpuInventory}): each key leaves
 * the CPU by exactly what the sink took ownership of, so returned + still held is the amount before,
 * whether the sink takes all, part, nothing, or throws in the middle; a second flush after a throw
 * returns the rest once, never a key twice. Amounts beyond a long ({@code 10^68}) mixed with long ones.
 */
public final class FlushReturnFixture {
    private static final BigInteger HUGE = BigInteger.TEN.pow(68);
    private static final int[] KEYS = {100, 101, 102, 103};

    private FlushReturnFixture() {
    }

    public static void main(final String[] args) {
        runAll();
        System.out.println("FlushReturnFixture: PASS");
    }

    public static void runAll() {
        fullReturnEmptiesTheCpu();
        partialReturnKeepsTheRest();
        refusedReturnKeepsEverything();
        throwingSinkNeitherDoublesNorLoses();
        cancelThroughTheRegistryKeepsRefusedItems();
    }

    private static UnifiedJob job() {
        final BigInteger execs = BigInteger.ONE;
        final UnifiedPlan plan = new UnifiedPlanBuilder(9, execs).addTask(1, execs).build(execs, false);
        final UnifiedJob job = new UnifiedJob(UUID.randomUUID(), 1, plan, 0L);
        job.cpuInventory().addBig(KEYS[0], HUGE);
        job.cpuInventory().addBig(KEYS[1], BigInteger.valueOf(7L));
        job.cpuInventory().addBig(KEYS[2], HUGE.add(BigInteger.valueOf(Long.MAX_VALUE)));
        job.cpuInventory().addBig(KEYS[3], BigInteger.valueOf(Long.MAX_VALUE));
        return job;
    }

    private static BigInteger before(final int index) {
        return switch (index) {
            case 0 -> HUGE;
            case 1 -> BigInteger.valueOf(7L);
            case 2 -> HUGE.add(BigInteger.valueOf(Long.MAX_VALUE));
            default -> BigInteger.valueOf(Long.MAX_VALUE);
        };
    }

    /** A sink that takes {@code numerator / 2} of each return (2: all, 1: half rounded down, 0: none). */
    private static InventoryReturnSink taking(final BigCountTable into, final int numerator) {
        return (id, amount) -> {
            final BigInteger taken = amount.multiply(BigInteger.valueOf(numerator)).shiftRight(1);
            into.addBig(id, taken);
            return taken;
        };
    }

    private static void conserved(final UnifiedJob job, final BigCountTable returned, final String what) {
        for (int i = 0; i < KEYS.length; i++) {
            FixtureAssert.checkEquals(before(i), returned.getBig(KEYS[i]).add(job.cpuInventory().getBig(KEYS[i])),
                    what + ": returned + held = before for key " + i);
        }
    }

    private static void fullReturnEmptiesTheCpu() {
        final UnifiedJob job = job();
        final BigCountTable returned = new BigCountTable();
        job.flushCpuInventory(taking(returned, 2));
        conserved(job, returned, "full");
        FixtureAssert.checkEquals(0, job.cpuInventory().nonZeroCount(), "a full return empties the CPU");
    }

    private static void partialReturnKeepsTheRest() {
        final UnifiedJob job = job();
        final BigCountTable returned = new BigCountTable();
        job.flushCpuInventory(taking(returned, 1));
        conserved(job, returned, "partial");
        FixtureAssert.checkEquals(BigInteger.valueOf(4L), job.cpuInventory().getBig(KEYS[1]),
                "the refused part (7 - 3) stays held in the CPU");
        FixtureAssert.checkEquals(HUGE.shiftRight(1), job.cpuInventory().getBig(KEYS[0]),
                "beyond a long the refused part stays exact");
    }

    private static void refusedReturnKeepsEverything() {
        final UnifiedJob job = job();
        final BigCountTable returned = new BigCountTable();
        job.flushCpuInventory(taking(returned, 0));
        conserved(job, returned, "refused");
        FixtureAssert.checkEquals(4, job.cpuInventory().nonZeroCount(), "nothing is cleared that was not taken");
    }

    private static void throwingSinkNeitherDoublesNorLoses() {
        final UnifiedJob job = job();
        final BigCountTable returned = new BigCountTable();
        final InventoryReturnSink full = taking(returned, 2);
        final InventoryReturnSink throwing = (id, amount) -> {
            if (id == KEYS[2]) {
                throw new IllegalStateException("storage failed");
            }
            return full.returnToNetwork(id, amount);
        };
        FixtureAssert.checkThrows(IllegalStateException.class, () -> job.flushCpuInventory(throwing),
                "the sink's failure goes on");
        conserved(job, returned, "after a throw");
        FixtureAssert.checkEquals(BigInteger.ZERO, job.cpuInventory().getBig(KEYS[0]), "keys returned before stay returned");
        FixtureAssert.checkEquals(before(2), job.cpuInventory().getBig(KEYS[2]), "the failing key stays held");
        job.flushCpuInventory(full);
        conserved(job, returned, "after the retry");
        FixtureAssert.checkEquals(0, job.cpuInventory().nonZeroCount(), "the retry returns the rest");
        FixtureAssert.checkEquals(HUGE, returned.getBig(KEYS[0]), "a key returned before the throw is not returned twice");
    }

    private static void cancelThroughTheRegistryKeepsRefusedItems() {
        final JobRegistry registry = new JobRegistry();
        final UnifiedJob job = job();
        registry.register(job);
        final BigCountTable returned = new BigCountTable();
        FixtureAssert.check(registry.cancel(job.meta().jobId(), new WaitingBitMask(), taking(returned, 1)),
                "cancel succeeds");
        conserved(job, returned, "cancel");
        FixtureAssert.check(!registry.cancel(job.meta().jobId(), new WaitingBitMask(), taking(returned, 2)),
                "a second cancel finds no job");
        conserved(job, returned, "second cancel");
    }
}
