package com.syaru.ae2craftingoptimizer.unified;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Daemon thread pools of the planners: a fixed number of threads, each let go after a minute idle, so that a server
 * with no order holds none.
 */
final class PlannerThreads {
    private static final long IDLE_SECONDS = 60L;

    private PlannerThreads() {
    }

    /** At most {@code threads} threads named {@code name}; further work waits in order. */
    static ExecutorService of(String name, int threads) {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(threads, threads, IDLE_SECONDS, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(), runnable -> {
                    Thread thread = new Thread(runnable, name);
                    thread.setDaemon(true);
                    return thread;
                });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }
}
