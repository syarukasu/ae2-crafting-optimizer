package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntPredicate;

/**
 * The assembler tasks of a competing job. Their positions in the first pass rotate after the
 * largest actual user. Processing slots keep their positions. A blocked recipe cannot move the
 * cursor or waste a machine slot; all tasks and all repeat passes retain their full opportunity.
 * The job's immutable task array, per-task provider cursors and saved plan are never reordered.
 */
public final class AssemblyTurns {
    private final int[] positions;
    private final int[] ranks;
    private final long[] used;
    private int first;
    private long total;
    private long largest;

    public AssemblyTurns(List<TaskState> tasks, IntPredicate assembler) {
        IntArrayList slots = new IntArrayList();
        ranks = new int[tasks.size()];
        for (int i = 0; i < tasks.size(); i++) {
            TaskState task = tasks.get(i);
            if (!task.isDone() && assembler.test(task.patternId())) {
                slots.add(i);
                ranks[i] = slots.size();
            }
        }
        positions = slots.toIntArray();
        used = new long[positions.length];
    }

    void arrange(IntArrayList order) {
        total = 0;
        largest = 0;
        Arrays.fill(used, 0L);
        if (first == 0) {
            return;
        }
        int cursor = first;
        for (int slot : positions) {
            order.set(slot, positions[cursor]);
            cursor = cursor + 1 == positions.length ? 0 : cursor + 1;
        }
    }

    void pushed(int index, long accepted) {
        int rank = ranks[index] - 1;
        if (rank < 0) {
            return;
        }
        total += accepted;
        used[rank] += accepted;
        if (used[rank] > largest) {
            largest = used[rank];
            first = rank + 1 == positions.length ? 0 : rank + 1;
        }
    }

    public long accepted() {
        return total;
    }
}
