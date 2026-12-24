package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import java.util.Arrays;
import java.util.List;

/**
 * How far AE2's round robin moves for the tasks of a tick that ran out of inputs. AE2's crafting CPU goes over its tasks
 * until a time over them pushes nothing; each time, a task sweeps over its pattern's providers, a copy each, and one short
 * of inputs still takes a provider's turn before it gives up. ACO deals a task's sweeps at once ({@link ProviderRounds}), so
 * the turns such a task takes are made up at the end of the tick.
 */
final class SweepCount {
    private long[] sweeps = new long[0];
    /** The turn a task takes when its inputs run out amid a sweep: 1, or 0 at a sweep's end. */
    private byte[] amid = new byte[0];
    private boolean[] starved = new boolean[0];
    private long most;
    /** The visits of {@link ActiveTasks} to a task. */
    private long visits;

    void start(int tasks) {
        if (sweeps.length < tasks) {
            sweeps = new long[tasks];
            amid = new byte[tasks];
            starved = new boolean[tasks];
        }
        Arrays.fill(sweeps, 0, tasks, 0L);
        Arrays.fill(amid, 0, tasks, (byte) 0);
        Arrays.fill(starved, 0, tasks, false);
        most = 0L;
        visits = 0L;
    }

    void visited() {
        visits++;
    }

    long visits() {
        return visits;
    }

    /** Task {@code index} pushed over {@code more} sweeps, the last of them ended {@code amid} the providers or not. */
    void swept(int index, long more, boolean endedAmid) {
        sweeps[index] += more;
        amid[index] = endedAmid ? (byte) 1 : 0;
        starved[index] = false;
        most = Math.max(most, sweeps[index]);
    }

    /** Task {@code index} waits for inputs. */
    void starved(int index) {
        starved[index] = true;
    }

    /** The tick is over; {@code spent}: for want of operations, so no last time over the tasks pushed nothing. */
    void settle(List<TaskState> tasks, BatchSink sink, boolean spent) {
        long times = spent ? most : most + 1L;
        for (int i = 0; i < tasks.size(); i++) {
            long turns = starved[i] ? times - sweeps[i] + amid[i] : 0L;
            if (turns > 0L && !tasks.get(i).isDone()) {
                sink.passTurns(tasks.get(i), turns);
            }
        }
    }
}
