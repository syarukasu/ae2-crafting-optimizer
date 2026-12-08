package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.CpuSelectionMode;
import appeng.api.networking.crafting.CraftingJobStatus;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.CpuLogicOwner;
import com.syaru.ae2craftingoptimizer.api.CpuWaitingHost;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.network.chat.Component;

/**
 * M1/M2: the insertIntoCpus gate. Every verdict is compared with the brute-force answer "no CPU of
 * the grid lists the key in its waitingFor and no CPU is untracked": a skip while some CPU waits is a
 * false negative and must never happen; the mask is also exact (no false positives).
 */
public final class WaitingBitMaskFixture {
    private static long tick;

    private WaitingBitMaskFixture() {
    }

    public static void main(String[] args) {
        noWaitingIsImmediateZero();
        addCollectReblock();
        cancelAndNbtRestore();
        specialWaitersFallBack();
        long falseNegatives = randomizedFalseNegatives();
        check(falseNegatives == 0, "false negatives: " + falseNegatives);
        System.out.println("M1/M2 WaitingBitMask fixture passed (randomized false negatives = 0)");
    }

    private static void noWaitingIsImmediateZero() {
        Grid grid = new Grid(2);
        AEKey key = new FixtureSupport.Key("idle");
        check(grid.gate.bypass(key, ++tick), "no waiting CPU: insertIntoCpus returns 0 at HEAD");
        check(KeyIndex.GLOBAL.peek(key) < 0, "a key nobody waits for is never indexed by the gate");
    }

    private static void addCollectReblock() {
        Grid grid = new Grid(2);
        AEKey key = new FixtureSupport.Key("ingot");
        Logic logic = grid.logics.get(0);
        logic.start(new KeyCounter());
        logic.add(key, 5);
        check(!grid.gate.bypass(key, ++tick), "a waiting CPU blocks the skip");
        logic.add(key, -5);
        check(grid.gate.bypass(key, ++tick), "collected in full: the skip is allowed again");
        logic.add(key, 1);
        check(!grid.gate.bypass(key, ++tick), "waiting again: blocked again");
        grid.logics.get(1).start(new KeyCounter());
        grid.logics.get(1).add(key, 2);
        logic.add(key, -1);
        check(!grid.gate.bypass(key, ++tick), "the other CPU still waits");
        check(WaitingBitMask.refCount(KeyIndex.GLOBAL.peek(key)) == 1, "one CPU left");
        grid.logics.get(1).finish();
        check(grid.gate.bypass(key, ++tick), "finished: released");
    }

    private static void cancelAndNbtRestore() {
        Grid grid = new Grid(1);
        AEKey first = new FixtureSupport.Key("plate");
        AEKey second = new FixtureSupport.Key("gear");
        Logic logic = grid.logics.get(0);
        logic.start(new KeyCounter());
        logic.add(first, 3);
        logic.add(second, 4);
        logic.finish();
        check(grid.gate.bypass(first, ++tick) && grid.gate.bypass(second, tick), "cancel releases every key");
        KeyCounter restored = new KeyCounter();
        restored.add(second, 9);
        logic.start(restored);
        check(grid.gate.bypass(first, ++tick), "NBT restore: keys of the old job stay released");
        check(!grid.gate.bypass(second, tick), "NBT restore: the loaded waitingFor blocks again");
        check(logic.waiting.size() == 1, "one mirrored key after the restore");
        logic.finish();
    }

    private static void specialWaitersFallBack() {
        Grid grid = new Grid(1);
        grid.cpus.add(new OpaqueCpu());
        GridWaiting.bumpEpoch();
        AEKey key = new FixtureSupport.Key("anything");
        check(!grid.gate.bypass(key, ++tick), "an untracked CPU disables the skip for every key");
        check(grid.gate.specialWaiters() == 1, "it is counted as a special waiter");
        grid.cpus.remove(grid.cpus.size() - 1);
        grid.gate.markDirty();
        check(grid.gate.bypass(key, ++tick), "after it left the grid the skip is allowed again");
    }

    private static long randomizedFalseNegatives() {
        Random random = new Random(20261208L);
        List<Grid> grids = List.of(new Grid(4), new Grid(3), new Grid(1));
        List<AEKey> keys = new ArrayList<>();
        for (int i = 0; i < 48; i++) {
            keys.add(new FixtureSupport.Key("k" + i));
        }
        long falseNegatives = 0;
        for (int step = 0; step < 20000; step++) {
            Grid grid = grids.get(random.nextInt(grids.size()));
            mutate(random, grid.logics.get(random.nextInt(grid.logics.size())), keys);
            AEKey probe = keys.get(random.nextInt(keys.size()));
            long now = ++tick;
            for (Grid each : grids) {
                boolean skip = each.gate.bypass(probe, now);
                boolean anyWaits = anyWaits(grids, probe);
                falseNegatives += skip && anyWaits ? 1 : 0;
                check(skip == !anyWaits, "the mask is exact for " + probe);
            }
        }
        for (Grid grid : grids) {
            grid.logics.forEach(Logic::finish);
        }
        return falseNegatives;
    }

    private static void mutate(Random random, Logic logic, List<AEKey> keys) {
        AEKey key = keys.get(random.nextInt(keys.size()));
        int action = random.nextInt(10);
        if (logic.list == null || action == 0) {
            KeyCounter loaded = new KeyCounter();
            for (int i = random.nextInt(4); i > 0; i--) {
                loaded.add(keys.get(random.nextInt(keys.size())), 1 + random.nextInt(9));
            }
            logic.start(loaded);
        } else if (action == 1) {
            logic.finish();
        } else if (action < 6) {
            logic.add(key, 1 + random.nextInt(5));
        } else {
            logic.add(key, -Math.min(logic.list.get(key), 1 + random.nextInt(5)));
        }
    }

    /** A key is waited for server-wide: the mask is global, so every grid sees every CPU's keys. */
    private static boolean anyWaits(List<Grid> grids, AEKey key) {
        for (Grid grid : grids) {
            for (Logic logic : grid.logics) {
                if (logic.list != null && logic.list.get(key) > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** One grid: its CPUs and the insertIntoCpus gate of its crafting service. */
    private static final class Grid {
        final List<ICraftingCPU> cpus = new ArrayList<>();
        final List<Logic> logics = new ArrayList<>();
        final GridWaiting gate = new GridWaiting(new Object(), () -> cpus);

        Grid(int count) {
            for (int i = 0; i < count; i++) {
                Logic logic = new Logic();
                logics.add(logic);
                cpus.add(new TrackedCpu(logic));
            }
        }
    }

    /** The CPU logic as the waiting mixins see it: postChange per row, resync on submit/load/finish. */
    private static final class Logic implements CpuWaitingHost {
        final CpuWaiting waiting = new CpuWaiting();
        KeyCounter list;

        void start(KeyCounter loaded) {
            list = loaded;
            waiting.resync(list);
            GridWaiting.bumpEpoch();
        }

        void finish() {
            list = null;
            waiting.resync(null);
            GridWaiting.bumpEpoch();
        }

        void add(AEKey key, long delta) {
            if (list == null || delta == 0) {
                return;
            }
            list.add(key, delta);
            if (list.get(key) <= 0) {
                list.remove(key);
            }
            waiting.onChange(key, list);
        }

        @Override
        public CpuWaiting aco$cpuWaiting() {
            return waiting;
        }

        @Override
        public boolean aco$hasJob() {
            return list != null;
        }

        @Override
        public Object aco$job() {
            return null;
        }
    }

    private static class OpaqueCpu implements ICraftingCPU {
        @Override
        public boolean isBusy() {
            return true;
        }

        @Override
        public CraftingJobStatus getJobStatus() {
            return null;
        }

        @Override
        public void cancelJob() {
            throw new AssertionError("the gate never cancels");
        }

        @Override
        public long getAvailableStorage() {
            return 0;
        }

        @Override
        public int getCoProcessors() {
            return 0;
        }

        @Override
        public Component getName() {
            return null;
        }

        @Override
        public CpuSelectionMode getSelectionMode() {
            return CpuSelectionMode.ANY;
        }
    }

    private static final class TrackedCpu extends OpaqueCpu implements CpuLogicOwner {
        private final Logic logic;

        TrackedCpu(Logic logic) {
            this.logic = logic;
        }

        @Override
        public Object aco$craftingLogic() {
            return logic;
        }
    }
}
