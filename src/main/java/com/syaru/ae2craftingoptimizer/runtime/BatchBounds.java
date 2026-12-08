package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.TaskState;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.util.Arrays;

/**
 * How many more times a logged pass would repeat push for push. Every bound is O(1) per pushed task
 * or touched key; the stock and energy bounds keep one pass in reserve so that the trailing input
 * extraction and energy check of the last replayed pass succeed exactly as in the observed one.
 */
final class BatchBounds {
    private static final ReferenceOpenHashSet<TaskState> SEEN = new ReferenceOpenHashSet<>();
    private static final LongOpenHashSet TARGETS = new LongOpenHashSet();
    private static DispatchLane.FastBatch[] lanes = new DispatchLane.FastBatch[16];
    private static long[] demand = new long[256];
    private static int[] touched = new int[64];

    private BatchBounds() {
    }

    static DispatchLane.FastBatch lane(int index) {
        return lanes[index];
    }

    static long replays(TaskGate gate, PassLog log, int maxPatterns, IEnergyService energy) {
        long replays = Math.min((maxPatterns - log.size()) / log.size(), taskBound(log));
        if (replays <= 0 || !classify(log, gate.lanes())) {
            return 0;
        }
        replays = Math.min(replays, stockBound(gate.inventory().list, log));
        replays = Math.min(replays, energyBound(energy, log, replays));
        return replays <= 0 ? 0 : sinkBound(log, replays);
    }

    /** Each task keeps at least one copy; outputs times replays stay inside a long. */
    private static long taskBound(PassLog log) {
        SEEN.clear();
        long bound = Long.MAX_VALUE;
        int start = 0;
        for (int i = 1; i <= log.size(); i++) {
            if (i == log.size() || log.task(i) != log.task(start)) {
                bound = Math.min(bound, runBound(log, start, i));
                start = i;
            }
        }
        return bound;
    }

    private static long runBound(PassLog log, int start, int end) {
        TaskState task = log.task(start);
        if (!SEEN.add(task)) {
            return 0;
        }
        long bound = (task.aco$value() - 1) / (end - start);
        for (int i = start; i < end; i++) {
            bound = Math.min(bound, Long.MAX_VALUE / FlatPattern.maxOutput(log.pattern(i)) / (end - start));
        }
        return bound;
    }

    /** Fills the lanes; any slow push or two pushes into one target block keep the pass vanilla. */
    private static boolean classify(PassLog log, LaneClassifier classifier) {
        if (lanes.length < log.size()) {
            lanes = new DispatchLane.FastBatch[Math.max(log.size(), lanes.length * 2)];
        }
        TARGETS.clear();
        for (int i = 0; i < log.size(); i++) {
            if (!(classifier.classify(log.provider(i), log.pattern(i)) instanceof DispatchLane.FastBatch fast)
                    || !TARGETS.add(fast.sink().targetPos())) {
                clear(i);
                return false;
            }
            lanes[i] = fast;
        }
        return true;
    }

    static void clear(int size) {
        Arrays.fill(lanes, 0, size, null);
    }

    /** {@code maxCraftable}: stock divided by the pass's summed demand, one pass kept in reserve. */
    private static long stockBound(KeyCounter stock, PassLog log) {
        int count = sumDemand(log);
        long bound = Long.MAX_VALUE;
        for (int t = 0; t < count; t++) {
            int id = touched[t];
            bound = Math.min(bound, stock.get(KeyIndex.GLOBAL.key(id)) / demand[id] - 1);
            demand[id] = 0;
        }
        return bound;
    }

    private static int sumDemand(PassLog log) {
        if (demand.length < KeyIndex.GLOBAL.size()) {
            demand = Arrays.copyOf(demand, Math.max(KeyIndex.GLOBAL.size(), demand.length * 2));
        }
        int count = 0;
        for (int i = 0; i < log.size(); i++) {
            count = addDemand(lanes[i].pattern(), count);
        }
        return count;
    }

    private static int addDemand(FlatPattern pattern, int count) {
        int next = count;
        for (int k = 0; k < pattern.keyIds().length; k++) {
            int id = pattern.keyIds()[k];
            if (demand[id] == 0) {
                touched = next == touched.length ? Arrays.copyOf(touched, next * 2) : touched;
                touched[next++] = id;
            }
            demand[id] = saturatedAdd(demand[id], pattern.amounts()[k]);
        }
        return next;
    }

    private static long saturatedAdd(long a, long b) {
        long sum = a + b;
        return sum < 0 ? Long.MAX_VALUE : sum;
    }

    private static long energyBound(IEnergyService energy, PassLog log, long replays) {
        double perPass = passPower(log);
        if (perPass <= 0) {
            return replays;
        }
        double available = energy.extractAEPower((replays + 1) * perPass, Actionable.SIMULATE,
                PowerMultiplier.CONFIG);
        return (long) Math.floor((available + 0.01) / perPass) - 1;
    }

    static double passPower(PassLog log) {
        double sum = 0;
        for (int i = 0; i < log.size(); i++) {
            sum += lanes[i].pattern().power();
        }
        return sum;
    }

    private static long sinkBound(PassLog log, long limit) {
        long replays = limit;
        for (int i = 0; i < log.size() && replays > 0; i++) {
            replays = Math.min(replays, lanes[i].sink().probeMaxBatches(lanes[i].pattern(), replays));
        }
        return replays;
    }
}
