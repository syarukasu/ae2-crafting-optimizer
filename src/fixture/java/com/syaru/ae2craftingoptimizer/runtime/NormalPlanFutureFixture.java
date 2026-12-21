package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.unified.PlanFutureProbe;
import com.syaru.ae2craftingoptimizer.unified.PlannerRuns;
import java.math.BigInteger;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A normal order's future (3.0.2 Part A): cancelling it cancels the DAG VM's planning and stops the planner run in
 * progress (its thread is interrupted and the attempt ends at its next step), and no run on a fresh snapshot starts
 * after it; an {@link Error} that AE2's own run throws (a {@code StackOverflowError} of the tree's recursion) ends the
 * future exceptionally instead of leaving the terminal waiting.
 */
public final class NormalPlanFutureFixture {
    private NormalPlanFutureFixture() {
    }

    public static void main(String[] args) throws Exception {
        FixtureSupport.markBootstrapped();
        cancelReachesPlanning();
        cancelStopsTheRun();
        interruptEndsTheAttempt();
        overBudgetIsNotCancelled();
        cancelledPlanRunsNoAe2();
        ae2MadeOnlyWhenLeftToIt();
        errorEndsTheFuture();
        burstIsBounded();
        System.out.println("Normal plan future fixture passed (cancel reaches the VM's planning and stops its run; "
                + "an interrupted attempt ends as cancelled, never as too complex, and starts no AE2 calculation; "
                + "AE2's calculation is made only for a plan left to it; an Error of AE2's run ends the future; a burst of AE2 "
                + "runs runs at most " + PlanFutureProbe.maxRuns() + " at once, and every run ends)");
    }

    /** Cancelling the order cancels the VM's planning it waits on. */
    private static void cancelReachesPlanning() {
        BigWorld world = new BigWorld();
        AEKey what = new BigWorld.Key("x", BigWorld.ITEMS, null, 1, 0);
        CompletableFuture<BigPlan> planning = new CompletableFuture<>();
        Future<ICraftingPlan> order = PlanFutureProbe.start(world.failing(what, new AssertionError("not run")), planning);
        check(order.cancel(true), "the order is cancelled");
        check(planning.isCancelled(), "cancelling the order cancels the VM's planning");
        check(order.isCancelled() && order.isDone(), "the order reads as cancelled");
    }

    /** A run in progress is interrupted; a run started after the cancel never runs. */
    private static void cancelStopsTheRun() throws InterruptedException {
        ExecutorService threads = Executors.newSingleThreadExecutor();
        PlannerRuns runs = new PlannerRuns(threads);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch stopped = new CountDownLatch(1);
        CompletableFuture<String> first = runs.run(() -> spin(started, stopped));
        CompletableFuture<String> result = runs.stoppedWith(first.thenCompose(value -> runs.run(() -> "again")));
        check(started.await(10, TimeUnit.SECONDS), "the run started");
        check(result.cancel(true), "the calculation is cancelled while its run is in progress");
        check(stopped.await(10, TimeUnit.SECONDS), "cancelling the calculation interrupts its run");
        AtomicBoolean ran = new AtomicBoolean();
        CompletableFuture<Boolean> late = runs.run(() -> ran.getAndSet(true));
        threads.shutdown();
        check(threads.awaitTermination(10, TimeUnit.SECONDS), "the planner thread ends");
        check(late.isCancelled() && !ran.get(), "a run started after the cancel never runs");
    }

    private static String spin(CountDownLatch started, CountDownLatch stopped) {
        started.countDown();
        while (!Thread.currentThread().isInterrupted()) {
            Thread.onSpinWait();
        }
        stopped.countDown();
        return "stopped";
    }

    /** An interrupted planner thread abandons its attempt at the next step: the plan reads as cancelled. */
    private static void interruptEndsTheAttempt() {
        BigWorld world = new BigWorld();
        AEKey what = new BigWorld.Key("y", BigWorld.ITEMS, null, 2, 0);
        Thread.currentThread().interrupt();
        BigPlan plan;
        try {
            plan = new BigCalculation(world.service, null, BigStock.of(world.stock), what).engines(0)
                    .run(BigInteger.TEN, false, 1_000_000);
        } finally {
            Thread.interrupted();
        }
        check(plan.is(BigPlan.CANCELLED) && !plan.is(BigPlan.TOO_COMPLEX) && !plan.known(),
                "an interrupted attempt ends as cancelled, not as too complex");
    }

    /** An attempt over its budget, not interrupted, reads as too complex, not as cancelled. */
    private static void overBudgetIsNotCancelled() {
        BigWorld world = new BigWorld();
        AEKey what = new BigWorld.Key("w", BigWorld.ITEMS, null, 5, 0);
        AEKey part = new BigWorld.Key("v", BigWorld.ITEMS, null, 6, 0);
        BigWorld.Input input = new BigWorld.Input(new GenericStack[] {new GenericStack(part, 1)}, 1, null, false);
        world.add(new BigWorld.Pattern("w", new GenericStack[] {new GenericStack(what, 1)},
                new BigWorld.Input[] {input}));
        BigPlan plan = new BigCalculation(world.service, null, BigStock.of(world.stock), what).engines(0)
                .run(BigInteger.TEN, false, 1);
        check(plan.is(BigPlan.TOO_COMPLEX) && !plan.is(BigPlan.CANCELLED), "a plan over budget is too complex");
    }

    /** A plan cancelled on the planner thread ends the order as cancelled; AE2's calculation is never made. */
    private static void cancelledPlanRunsNoAe2() {
        BigWorld world = new BigWorld();
        AEKey what = new BigWorld.Key("u", BigWorld.ITEMS, null, 7, 0);
        Thread.currentThread().interrupt();
        BigPlan cancelled;
        try {
            cancelled = new BigCalculation(world.service, null, BigStock.of(world.stock), what).engines(0)
                    .run(BigInteger.ONE, false, 1_000_000);
        } finally {
            Thread.interrupted();
        }
        AtomicInteger made = new AtomicInteger();
        Future<ICraftingPlan> order = PlanFutureProbe.start(plan -> null, world.failing(what,
                new AssertionError("AE2's calculation must not run")), CompletableFuture.completedFuture(cancelled), made);
        check(order.isCancelled() && made.get() == 0, "a cancelled plan starts no AE2 calculation");
    }

    /** A plan the VM stands for makes no AE2 calculation; one too complex makes it then, once. */
    private static void ae2MadeOnlyWhenLeftToIt() throws InterruptedException {
        BigWorld world = new BigWorld();
        AEKey what = new BigWorld.Key("t", BigWorld.ITEMS, null, 8, 0);
        world.stock.add(what, 4);
        BigPlan planned = new BigCalculation(world.service, null, BigStock.of(world.stock), what).engines(0)
                .run(BigInteger.ONE, false, 1_000_000);
        ICraftingPlan built = BigWorld.proxy(ICraftingPlan.class, (m, a) -> null);
        AtomicInteger made = new AtomicInteger();
        Future<ICraftingPlan> order = PlanFutureProbe.start(plan -> built, world.failing(what,
                new AssertionError("not run")), CompletableFuture.completedFuture(planned), made);
        check(order.isDone() && !order.isCancelled() && made.get() == 0, "the VM's plan makes no AE2 calculation");
        AtomicInteger left = new AtomicInteger();
        Future<ICraftingPlan> complex = PlanFutureProbe.start(plan -> built, world.failing(what,
                new StackOverflowError("run")), CompletableFuture.completedFuture(over(world, what)), left);
        try {
            complex.get(10, TimeUnit.SECONDS);
        } catch (ExecutionException | java.util.concurrent.TimeoutException expected) {
            check(expected instanceof ExecutionException, "AE2's run ends the order");
        }
        check(left.get() == 1, "a plan too complex makes AE2's calculation once, then: " + left.get());
    }

    private static BigPlan over(BigWorld world, AEKey what) {
        return new BigCalculation(world.service, null, BigStock.of(world.stock), what).engines(0)
                .run(BigInteger.valueOf(1_000_000), false, 0);
    }

    /** AE2's run throws an Error: the order's future ends exceptionally with it. */
    private static void errorEndsTheFuture() throws InterruptedException {
        BigWorld world = new BigWorld();
        AEKey what = new BigWorld.Key("z", BigWorld.ITEMS, null, 3, 0);
        CompletableFuture<BigPlan> planning = new CompletableFuture<>();
        Future<ICraftingPlan> order = PlanFutureProbe.start(world.failing(what, new StackOverflowError("deep tree")),
                planning);
        planning.completeExceptionally(new IllegalStateException("the VM could not plan"));
        try {
            order.get(10, TimeUnit.SECONDS);
            check(false, "the order should not complete normally");
        } catch (ExecutionException expected) {
            check(expected.getCause() instanceof StackOverflowError, "the Error of AE2's run ends the order: "
                    + expected.getCause());
        } catch (java.util.concurrent.TimeoutException hung) {
            check(false, "the order hangs after AE2's run threw an Error");
        }
    }

    /**
     * A burst of orders left to AE2, beyond the most AE2 runs at once: as many run at once as the bound, no more, the
     * rest wait for a thread, and every order ends with its run's plan once the runs go on.
     */
    private static void burstIsBounded() throws Exception {
        BigWorld world = new BigWorld();
        AEKey what = new BigWorld.Key("b", BigWorld.ITEMS, null, 5, 0);
        ICraftingPlan built = BigWorld.proxy(ICraftingPlan.class, (m, a) -> null);
        int bound = PlanFutureProbe.maxRuns();
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger running = new AtomicInteger();
        AtomicInteger peak = new AtomicInteger();
        java.util.List<Future<ICraftingPlan>> orders = new java.util.ArrayList<>();
        for (int i = 0; i < bound + 8; i++) {
            CompletableFuture<BigPlan> planning = new CompletableFuture<>();
            orders.add(PlanFutureProbe.start(world.calculation(what, () -> held(running, peak, release, built)),
                    planning));
            planning.completeExceptionally(new IllegalStateException("left to AE2"));
        }
        for (int wait = 0; wait < 1000 && running.get() < bound; wait++) {
            Thread.sleep(10);
        }
        Thread.sleep(100);
        check(running.get() == bound && peak.get() == bound, "at most " + bound + " AE2 runs at once: " + peak.get());
        release.countDown();
        for (Future<ICraftingPlan> order : orders) {
            check(order.get(10, TimeUnit.SECONDS) == built, "every order of the burst ends with its run's plan");
        }
        check(peak.get() == bound, "never more than " + bound + " at once: " + peak.get());
    }

    private static ICraftingPlan held(AtomicInteger running, AtomicInteger peak, CountDownLatch release,
            ICraftingPlan plan) {
        peak.accumulateAndGet(running.incrementAndGet(), Math::max);
        try {
            check(release.await(30, TimeUnit.SECONDS), "the burst is released");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            running.decrementAndGet();
        }
        return plan;
    }
}
