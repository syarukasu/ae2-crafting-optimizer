package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.AcoV5;
import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.FixtureTicks;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoClusterCapacitySnapshot;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.exec.TickGuardState;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.quantum.CapacityView;
import com.syaru.ae2craftingoptimizer.v3.quantum.CoprocessorAllocator;
import com.syaru.ae2craftingoptimizer.v3.quantum.JobOrigin;
import com.syaru.ae2craftingoptimizer.v3.quantum.JobReservation;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumClusterEngine;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumJobDriver;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/**
 * The quantum computer runs many v3 jobs on one engine ({@link QuantumClusterEngine}):
 * <ol>
 *   <li>Every job runs each tick with the cluster's whole budget, as Advanced AE runs each sub-CPU (no
 *       fair-share split, which would run each job slower than Advanced AE), and is asked once per tick:
 *       a stalled job is not asked again in the same tick.</li>
 *   <li>Storage is reserved exactly as BigInteger (10^500), overbooking is refused, a cancel frees it.</li>
 *   <li>A chunk unload only detaches (no cancel, no stash); broken blocks drop and stash every job.</li>
 *   <li>The same-tick negative cache ({@link TickGuardState}) is per provider when busy and per
 *       (provider, pattern) when refused.</li>
 *   <li>On a real host: two orders run side by side on one quantum computer and both finish, the v5 API
 *       shows both reservations exactly, an order beyond the free storage is refused, both jobs are
 *       saved and read back, and broken blocks leave no job, wait or reservation behind.</li>
 * </ol>
 */
public final class QuantumUnifiedFixture {
    private QuantumUnifiedFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        everyJobGetsTheWholeBudget();
        exactCapacityRejectionAndCancel();
        unloadVersusBreak();
        guardGranularity();
        twoOrdersOnOneQuantumComputer();
        brokenQuantumComputerLeavesNothing();
        System.out.println("Quantum unified fixture passed (whole budget per job as Advanced AE, each job once"
                + " per tick, exact 10^500 reservations, unload detaches, break stashes, negative cache"
                + " granularity, two orders in parallel on one quantum computer, saved and read back)");
    }

    private static void everyJobGetsTheWholeBudget() {
        QuantumClusterEngine engine = new QuantumClusterEngine(Integer.MAX_VALUE, BigInteger.TEN.pow(1000));
        UUID std1 = UUID.randomUUID();
        UUID std2 = UUID.randomUUID();
        UUID big1 = UUID.randomUUID();
        UUID big2 = UUID.randomUUID();
        check(engine.trySubmit(job(std1, JobOrigin.STANDARD_CRAFT, BigInteger.valueOf(500))), "submit std1");
        check(engine.trySubmit(job(std2, JobOrigin.STANDARD_CRAFT, BigInteger.valueOf(800))), "submit std2");
        check(engine.trySubmit(job(big1, JobOrigin.BIG_ORDER, BigInteger.TEN.pow(900))), "submit big1");
        check(engine.trySubmit(job(big2, JobOrigin.BIG_ORDER, BigInteger.TEN.pow(900))), "submit big2");
        CapacityView view = engine.capacityView();
        check(view.standardJobCount() == 2 && view.bigJobCount() == 2 && view.totalJobCount() == 4, "2 + 2 jobs");
        Map<UUID, Long> work = new HashMap<>(Map.of(std1, 0L, std2, 10L, big1, 500_000L, big2, 500_000L));
        Map<UUID, Long> executed = new HashMap<>();
        Map<UUID, Integer> asked = new HashMap<>();
        StubDriver driver = new StubDriver() {
            @Override
            public TickOutcome tickJob(UUID jobId, long opsBudget, long serverTick) {
                asked.merge(jobId, 1, Integer::sum);
                long done = Math.min(work.get(jobId), opsBudget);
                work.put(jobId, work.get(jobId) - done);
                executed.merge(jobId, done, Long::sum);
                boolean finished = jobId.equals(std2) && work.get(jobId) == 0;
                return new TickOutcome(done, done > 0, finished, BigInteger.valueOf(work.get(jobId)));
            }
        };
        long ops = CoprocessorAllocator.opsPerJob(99_999);
        check(ops == 100_000L, "co-processors + 1 operations per job");
        long pushed = engine.tickCluster(ops, 1L, driver);
        check(executed.get(big1) == 100_000L && executed.get(big2) == 100_000L,
                "each big job runs the whole 100,000 operations, as an Advanced AE sub-CPU: " + executed);
        check(pushed == 200_010L, "no job runs slower beside the others: " + pushed);
        for (int count : asked.values()) {
            check(count == 1, "each job asked once per tick: " + asked);
        }
        check(engine.activeJobCount() == 3 && engine.capacityView().standardJobCount() == 1
                && engine.capacityView().bigJobCount() == 2, "the finished job leaves the cluster");
        check(driver.dirtyMarks == 1, "the cluster is marked dirty once");
    }

    private static void exactCapacityRejectionAndCancel() {
        QuantumClusterEngine engine = new QuantumClusterEngine(Integer.MAX_VALUE, BigInteger.TEN.pow(500));
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        BigInteger sixTenths = BigInteger.valueOf(6).multiply(BigInteger.TEN.pow(499));
        check(engine.trySubmit(job(first, JobOrigin.BIG_ORDER, sixTenths)), "the first fits");
        check(!engine.trySubmit(job(second, JobOrigin.BIG_ORDER, sixTenths)), "the second would overbook");
        check(engine.capacityView().reservedBytes().equals(sixTenths), "exactly the first reserved");
        StubDriver driver = new StubDriver();
        check(engine.cancelJob(first, driver) && driver.cancelled == 1, "cancelled once");
        check(engine.capacityView().reservedBytes().signum() == 0, "its storage is free at once");
        check(engine.trySubmit(job(second, JobOrigin.BIG_ORDER, sixTenths)), "the second fits now");
    }

    private static void unloadVersusBreak() {
        QuantumClusterEngine engine = new QuantumClusterEngine(Integer.MAX_VALUE, BigInteger.TEN.pow(100));
        JobReservation first = job(UUID.randomUUID(), JobOrigin.BIG_ORDER, BigInteger.TEN);
        JobReservation second = job(UUID.randomUUID(), JobOrigin.STANDARD_CRAFT, BigInteger.TEN);
        check(engine.trySubmit(first) && engine.trySubmit(second), "two jobs");
        StubDriver driver = new StubDriver();
        engine.onCoreChunkUnloaded(driver);
        check(driver.detached == 2 && driver.brokenStashed == 0 && driver.cancelled == 0,
                "an unload only detaches");
        check(engine.activeJobCount() == 0 && !engine.trySubmit(job(UUID.randomUUID(), JobOrigin.BIG_ORDER,
                BigInteger.ONE)), "an unloaded cluster takes nothing");
        engine.restoreFromNbt(first);
        engine.restoreFromNbt(second);
        check(engine.activeJobCount() == 2, "both restored on reload");
        engine.onClusterBroken(driver);
        check(driver.brokenStashed == 2 && engine.activeJobCount() == 0
                && engine.capacityView().reservedBytes().signum() == 0, "a break drops and stashes both");
    }

    private static void guardGranularity() {
        TickGuardState guard = new TickGuardState();
        guard.markRejected(TickGuardState.pairKey(1, 10));
        check(guard.isRejected(TickGuardState.pairKey(1, 10)), "the refused pair is skipped");
        check(!guard.isRejected(TickGuardState.pairKey(1, 20)), "the provider's other pattern is still asked");
        guard.markRejected(TickGuardState.busyKey(2));
        check(guard.isRejected(TickGuardState.busyKey(2)), "a busy provider is skipped as a whole");
        guard.resetForTick();
        check(!guard.isRejected(TickGuardState.pairKey(1, 10)) && !guard.isRejected(TickGuardState.busyKey(2)),
                "a new tick asks again");
    }

    private static void twoOrdersOnOneQuantumComputer() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World(ClusterJobs.quantum());
        UnifiedPlan ten = world.plan(world.top, 10);
        UnifiedPlan five = world.plan(world.top, 5);
        BigInteger bytes = ten.header().bytesRequired().add(five.header().bytesRequired());
        world.freeBytes = bytes.longValueExact();
        AcoSubmitResult first = UnifiedSubmit.submit(world.grid, ten, -1, 0);
        AcoSubmitResult second = UnifiedSubmit.submit(world.grid, five, -1, 0);
        check(first.isAccepted() && second.isAccepted() && !first.jobIdOrNull().equals(second.jobIdOrNull()),
                "both orders run on the one quantum computer");
        check(!UnifiedSubmit.submit(world.grid, world.plan(world.top, 1), -1, 0).isAccepted(),
                "an order beyond the free storage is refused");
        check(AcoV5.jobsOn(world.cpu) == 2 && AcoV5.jobSnapshotsOn(world.cpu).size() == 2, "the v5 API sees both");
        Map<UUID, BigInteger> reserved = AcoV5.clusterReservations(world.cpu);
        check(reserved.get(first.jobIdOrNull()).equals(ten.header().bytesRequired())
                && reserved.get(second.jobIdOrNull()).equals(five.header().bytesRequired()), "exact reservations");
        AcoClusterCapacitySnapshot capacity = AcoV5.clusterCapacity(world.cpu);
        check(capacity.reservedBytes().equals(bytes) && capacity.availableBytes().signum() == 0
                && capacity.bigJobCount() == 2, "the capacity snapshot adds up: " + capacity);
        CompoundTag saved = new CompoundTag();
        world.slot.write(saved, new UnifiedJobFixture.Codecs(world));
        ClusterJobs reread = ClusterJobs.quantum();
        check(reread.read(saved) && reread.count() == 2, "both jobs are saved and read back");
        world.tickUntilIdle(500);
        check(!world.slot.busy() && world.runtime.jobs().size() == 0, "both finish");
        check(world.stock(world.top).intValue() == 15, "15 top delivered: " + world.stock(world.top));
        check(AcoV5.clusterReservations(world.cpu).isEmpty()
                && world.slot.engine().capacityView().reservedBytes().signum() == 0, "every reservation released");
    }

    private static void brokenQuantumComputerLeavesNothing() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World(ClusterJobs.quantum());
        BigInteger leaf = world.stock(world.leaf);
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted()
                && UnifiedSubmit.submit(world.grid, world.plan(world.top, 5), -1, 0).isAccepted(), "two orders");
        world.refusePushes = true;
        for (int tick = 1; tick <= 3; tick++) {
            world.deliver();
            FixtureTicks.serverTick(tick);
        }
        UnifiedJobs.onClusterBroken(world.cpu, (key, amount) -> 0);
        check(!world.slot.busy() && world.runtime.jobs().size() == 0 && AcoV5.jobsOn(world.cpu) == 0,
                "no job left after the break");
        check(world.stock(world.leaf).equals(leaf), "every drawn leaf is back in the network");
        check(world.slot.engine().capacityView().reservedBytes().signum() == 0, "no reservation left");
    }

    private static JobReservation job(UUID id, JobOrigin origin, BigInteger bytes) {
        return new JobReservation(id, 1, origin, 1, bytes, bytes);
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    /** Counts the engine's calls. */
    private static class StubDriver implements QuantumJobDriver {
        int detached;
        int cancelled;
        int brokenStashed;
        int dirtyMarks;

        @Override
        public TickOutcome tickJob(UUID jobId, long opsBudget, long serverTick) {
            return new TickOutcome(0L, false, false, BigInteger.ZERO);
        }

        @Override
        public void detachForUnload(UUID jobId) {
            detached++;
        }

        @Override
        public void cancelAndReturn(UUID jobId) {
            cancelled++;
        }

        @Override
        public void breakDropAndStash(UUID jobId) {
            brokenStashed++;
        }

        @Override
        public void markClusterDirty() {
            dirtyMarks++;
        }
    }
}
