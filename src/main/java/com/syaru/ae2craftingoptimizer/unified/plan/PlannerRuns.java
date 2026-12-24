package com.syaru.ae2craftingoptimizer.unified.plan;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * The planner runs behind one calculation ({@link UnifiedPlanner#calculate}): its first run and the run again on a
 * fresh snapshot when the first one's was stale. Cancelling the calculation's future stops the run in progress (its
 * planner thread is interrupted, which ends the attempt at its next step) and any run started after it, as AE2's own
 * calculation stops when its future is cancelled.
 */
public final class PlannerRuns {
    private static final Future<?> STOPPED = CompletableFuture.completedFuture(null);
    private final AtomicReference<Future<?>> running = new AtomicReference<>();
    private final ExecutorService threads;

    public PlannerRuns(ExecutorService threads) {
        this.threads = threads;
    }

    /**
     * Runs {@code work} on the planner threads; its future completes with what it returns or throws, and is cancelled
     * with the run. A run asked for after {@link #stop} is cancelled without being handed to a thread, and one stopped
     * before its thread takes it never starts.
     */
    public <T> CompletableFuture<T> run(Supplier<T> work) {
        CompletableFuture<T> done = new CompletableFuture<>();
        Run<T> task = new Run<>(done, work);
        Future<?> current = running.get();
        while (current != STOPPED && !running.compareAndSet(current, task)) {
            current = running.get();
        }
        if (current == STOPPED) {
            done.cancel(false);
        } else {
            threads.execute(task);
        }
        return done;
    }

    private static <T> void finish(CompletableFuture<T> done, Supplier<T> work) {
        try {
            done.complete(work.get());
        } catch (RuntimeException | Error failed) {
            done.completeExceptionally(failed);
        }
    }

    /** Stops the runs behind {@code result} once it is cancelled; nothing otherwise. */
    public <T> CompletableFuture<T> stoppedWith(CompletableFuture<T> result) {
        result.whenComplete((value, error) -> {
            if (result.isCancelled()) {
                stop();
            }
        });
        return result;
    }

    /** Interrupts the run in progress and cancels every run started from now on. */
    public void stop() {
        Future<?> task = running.getAndSet(STOPPED);
        if (task != null && task != STOPPED) {
            task.cancel(true);
        }
    }

    /** One run: its future is cancelled as soon as the run is, whether or not a thread had taken it. */
    private static final class Run<T> extends FutureTask<Void> {
        private final CompletableFuture<T> result;

        Run(CompletableFuture<T> result, Supplier<T> work) {
            super(() -> finish(result, work), null);
            this.result = result;
        }

        @Override
        protected void done() {
            if (isCancelled()) {
                result.cancel(false);
            }
        }
    }
}
