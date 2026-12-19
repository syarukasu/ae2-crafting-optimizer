package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.AEKey;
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
        errorEndsTheFuture();
        System.out.println("Normal plan future fixture passed (cancel reaches the VM's planning and stops its run; "
                + "an interrupted attempt ends; an Error of AE2's run ends the future)");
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

    /** An interrupted planner thread abandons its attempt at the next step: the plan reads as too complex. */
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
        check(plan.is(BigPlan.TOO_COMPLEX), "an interrupted attempt is abandoned");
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
}
