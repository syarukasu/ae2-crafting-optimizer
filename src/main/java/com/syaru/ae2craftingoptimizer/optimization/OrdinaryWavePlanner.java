package com.syaru.ae2craftingoptimizer.optimization;

import java.math.BigInteger;
import java.util.List;

/** Sizes a prefix of complete AdvancedAE waves without replaying individual crafts. */
public final class OrdinaryWavePlanner {
    private OrdinaryWavePlanner() {}

    public record Task(BigInteger remaining, int deliveriesPerWave) {}

    public record Window(int waves, int executions) {}

    public static Window plan(List<Task> tasks, int grant, long stockAndReceiverWaves) {
        if (tasks.isEmpty() || grant <= 0 || stockAndReceiverWaves < 2) return null;
        long width = 0;
        for (var task : tasks) {
            if (task.deliveriesPerWave() <= 0 || task.remaining().signum() <= 0) return null;
            width += task.deliveriesPerWave();
            if (width > grant / 2) return null;
        }
        int waves = (int) Math.min(stockAndReceiverWaves, grant / width);
        for (var task : tasks) {
            long requested = (long) waves * task.deliveriesPerWave();
            if (task.remaining().compareTo(BigInteger.valueOf(requested)) < 0) {
                waves = (int) (task.remaining().longValueExact() / task.deliveriesPerWave());
                if (waves < 2) return null;
            }
        }
        return new Window(waves, (int) (width * waves));
    }
}
