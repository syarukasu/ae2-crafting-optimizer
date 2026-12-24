package com.syaru.ae2craftingoptimizer.unified.exec;

import com.syaru.ae2craftingoptimizer.v3.exec.BatchSink;
import com.syaru.ae2craftingoptimizer.v3.exec.PassFold;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

/** Fixture access to a job's pass plan ({@link PassPlanner}) and the share computation it replaced. */
public final class PassProbe {
    private PassProbe() {
    }

    /** The sink's competition changes: the planner keeps or drops its turns. */
    public static void prepare(JobSink sink, boolean competing) {
        sink.prepareTurns(competing);
    }

    /**
     * The first batch of task {@code index} as ACO 3.0.1 computed it before the fold: the byproduct shares
     * indexed anew, asked of every task.
     */
    public static long reference(UnifiedJob job, int index, long available) {
        InputShare[] shares = InputShare.index(job.tasks());
        long batch = available;
        for (InputShare slot = shares[index]; slot != null; slot = slot.next()) {
            batch = Math.min(batch, slot.allow(job.cpuInventory(), batch));
        }
        return batch;
    }

    /** {@code sink} with every task folded alternating: the executor asks it for every first batch, as before. */
    public static BatchSink unfolded(JobSink sink, int tasks) {
        long[] all = PassFold.bits(tasks);
        for (int i = 0; i < tasks; i++) {
            PassFold.mark(all, i);
        }
        return (BatchSink) Proxy.newProxyInstance(PassProbe.class.getClassLoader(), new Class<?>[] {BatchSink.class},
                (proxy, method, args) -> {
                    if ("passFold".equals(method.getName())) {
                        return new PassFold(all, PassFold.bits(0), sink.passFold().turns());
                    }
                    try {
                        return method.invoke(sink, args);
                    } catch (InvocationTargetException failure) {
                        throw failure.getCause();
                    }
                });
    }
}
