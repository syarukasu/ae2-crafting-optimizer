package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import com.syaru.ae2craftingoptimizer.v3.quantum.JobOrigin;
import com.syaru.ae2craftingoptimizer.v3.quantum.JobReservation;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumClusterEngine;
import com.syaru.ae2craftingoptimizer.v3.quantum.QuantumJobDriver;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** One shared assembler with eleven orders. The machine, not the CPU, determines the available space. */
public final class QuantumTurnFixture {
    private static final long OPS = Integer.MAX_VALUE;
    private static final int[] READY = {0, 4, 7, 8, 10};

    private QuantumTurnFixture() {
    }

    public static void main(String[] args) {
        evenlyContested();
        blockedAndIdle();
        changeDuringCallback();
        System.out.println("Quantum turn fixture passed (11 full budgets, 576000 pushes split fairly, churn, no idle turn)");
    }

    private static void evenlyContested() {
        Driver driver = new Driver(11);
        for (int id : READY) {
            driver.demand[id] = OPS;
        }
        for (int t = 0; t < 1200; t++) {
            long result = driver.tick(t, 480L);
            check(result == 480L, "no machine slot left unused");
            check(driver.visits.size() == 11 && driver.visits.stream().distinct().count() == 11, "once per job");
            check(driver.lastWinner == READY[t % READY.length], "ready order rotates independently of gaps");
        }
        for (int id : READY) {
            check(driver.total[id] == 115200L, "equal access for all five candidates " + id);
        }
        Arrays.fill(driver.demand, OPS);
        check(driver.tick(1200L, OPS * 11L) == OPS * 11L, "all eleven can consume their entire budget immediately");
    }

    private static void blockedAndIdle() {
        Driver driver = new Driver(5);
        driver.demand[1] = 2;
        driver.demand[3] = OPS;
        driver.processing = true;
        check(driver.tick(0, 9) == 12 && driver.total[3] == 7, "use the rest this tick and do unrelated work");
        driver.processing = false;
        check(driver.tick(1, 0) == 0 && driver.visits.get(0) == 4, "start after the largest consumer");
        check(driver.tick(2, 9) == 9 && driver.visits.get(0) == 4, "busy did not steal the next start");
        check(driver.engine.finish(driver.id(0)), "removed before the cursor");
        driver.tick(3, 9);
        check(driver.visits.get(0) == 4, "removal preserves the next live order");
        driver.engine.reset();
        driver.add(2);
        driver.tick(4, 7);
        check(driver.visits.equals(List.of(2)), "no old slots after reset");
    }

    private static void changeDuringCallback() {
        Driver driver = new Driver(4);
        Arrays.fill(driver.demand, OPS);
        driver.mutate = true;
        driver.tick(10, 8);
        check(!driver.visits.contains(4), "new order waits for its first full tick");
        check(!driver.visits.contains(1), "cancelled successor was not called");
        driver.tick(11, 7);
        check(driver.visits.equals(List.of(2, 3, 4)), "oldest surviving successor leads and every job runs");
        driver.engine.onCoreChunkUnloaded(driver);
        check(driver.engine.tickCluster(OPS, 12, driver) == 0, "unloaded engine does no work");
        driver.engine.restoreFromNbt(driver.reservation(3));
        driver.engine.restoreFromNbt(driver.reservation(4));
        driver.tick(13, OPS);
        check(driver.visits.equals(List.of(3, 4)), "fresh snapshot after reload");
    }

    private static final class Driver implements QuantumJobDriver {
        final QuantumClusterEngine engine = new QuantumClusterEngine(Integer.MAX_VALUE, BigInteger.TEN.pow(100));
        final long[] demand = new long[11];
        final long[] total = new long[11];
        final List<Integer> visits = new ArrayList<>();
        long space;
        int lastWinner;
        boolean processing;
        boolean mutate;

        Driver(int jobs) {
            for (int i = 0; i < jobs; i++) {
                add(i);
            }
        }

        void add(int i) {
            check(engine.trySubmit(reservation(i)), "submitted " + i);
        }

        JobReservation reservation(int i) {
            return new JobReservation(id(i), 0, JobOrigin.BIG_ORDER, 1, BigInteger.ONE, BigInteger.TEN.pow(80));
        }

        UUID id(int i) {
            return new UUID(13, i);
        }

        long tick(long tick, long capacity) {
            visits.clear();
            space = capacity;
            lastWinner = -1;
            return engine.tickCluster(OPS, tick, this);
        }

        @Override
        public TickOutcome tickJob(UUID id, long ops, long tick) {
            int index = (int) id.getLeastSignificantBits();
            visits.add(index);
            check(ops == OPS, "full co-processor count");
            long pushed = Math.min(space, demand[index]);
            if (pushed > 0L) {
                space -= pushed;
                total[index] += pushed;
                if (lastWinner < 0) {
                    lastWinner = index;
                }
            }
            boolean done = mutate && index == 0;
            if (done) {
                mutate = false;
                check(engine.cancelJob(id(1), this), "cancelled while running");
                add(4);
            }
            return new TickOutcome(processing && index == 0 ? 3 : pushed, false, done, BigInteger.TEN, pushed);
        }

        @Override
        public void detachForUnload(UUID id) { }

        @Override
        public void cancelAndReturn(UUID id) { }

        @Override
        public void breakDropAndStash(UUID id) { }

        @Override
        public void markClusterDirty() { }
    }
}
