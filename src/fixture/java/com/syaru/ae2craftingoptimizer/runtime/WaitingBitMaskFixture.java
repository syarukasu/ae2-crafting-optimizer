package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.waiting.CpuWaiting;
import com.syaru.ae2craftingoptimizer.runtime.waiting.GridWaiting;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import appeng.api.config.Actionable;
import appeng.api.config.CpuSelectionMode;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.CraftingJobStatus;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.CpuLogicOwner;
import com.google.common.collect.ImmutableSet;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;
import net.minecraft.network.chat.Component;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

/**
 * M1/M2: the insertIntoCpus gate. Every verdict is compared with the brute-force answer "no CPU of
 * the grid lists the key in its waitingFor and no CPU is untracked": a skip while some CPU waits is a
 * false negative and must never happen; the mask is also exact (no false positives).
 */
public final class WaitingBitMaskFixture {
    private static long tick;

    private WaitingBitMaskFixture() {
    }

    public static void main(String[] args) throws IOException {
        noWaitingIsImmediateZero();
        addCollectReblock();
        cancelAndNbtRestore();
        specialWaitersFallBack();
        long falseNegatives = randomizedFalseNegatives();
        check(falseNegatives == 0, "false negatives: " + falseNegatives);
        gridWithoutCpusBypassesAtOnce();
        directDeliveryEqualsInsertIntoCpus();
        otherOrdersAndManualItems();
        gateNeverListsMachines();
        aqeClusterMixinIsAllowedInWaitingGate();
        System.out.println("M1/M2 WaitingBitMask fixture passed (randomized false negatives = 0)");
    }

    /** AQE's single-core cluster discovery mixin on CraftingService keeps the waiting gate active. */
    private static void aqeClusterMixinIsAllowedInWaitingGate() {
        check(ForeignMixins.knownCpuMixin("com.syaru.advancedquantumengineering.mixin.CraftingServiceAqeClustersMixin"),
                "AQE CraftingServiceAqeClustersMixin must be allowed in ForeignMixins.WAITING");
        check(!ForeignMixins.knownCpuMixin("com.example.UnknownCraftingServiceMixin"),
                "unknown mixins stay fail-closed");
    }

    // --- insertIntoCpus without Grid.getMachines ------------------------------------------------

    /** A grid without CPUs (a storage subnet) returns 0 at HEAD even for keys other grids wait for. */
    private static void gridWithoutCpusBypassesAtOnce() {
        Grid busy = new Grid(1);
        AEKey key = new FixtureSupport.Key("subnet_waited");
        busy.logics.get(0).start(new KeyCounter());
        busy.logics.get(0).add(key, 8);
        check(WaitingBitMask.SHARED.isWaited(KeyIndex.GLOBAL.lookup(key)), "another grid's CPU waits for the key");
        Grid subnet = new Grid(0);
        check(subnet.gate.bypass(key, ++tick), "a grid without CPUs returns 0 at HEAD although the key is waited");
        check(subnet.gate.trackedCpus() == 0 && subnet.gate.specialWaiters() == 0, "no CPU and no special waiter");
        Grid hidden = new Grid(0, () -> 1);
        check(!hidden.gate.bypass(key, ++tick) && !hidden.gate.direct(),
                "an inactive cluster that holds a job keeps insertIntoCpus as it is");
        check(hidden.gate.specialWaiters() == 1, "it counts as a special waiter");
        Grid opaque = new Grid(0);
        opaque.cpus.add(new OpaqueCpu());
        check(!opaque.gate.bypass(key, ++tick) && !opaque.gate.direct(), "an untracked CPU keeps the method");
        busy.logics.get(0).finish();
        System.out.println("  grid without CPUs: bypassed at HEAD; hidden jobs and untracked CPUs keep the method");
    }

    /**
     * The gate as the crafting service mixin runs it ({@link #gated}) against {@code insertIntoCpus} itself
     * ({@link #vanilla}) on twin grids: every call returns the same amount and leaves every CPU's
     * {@code waitingFor} the same, and the gated grid never runs the method.
     */
    private static void directDeliveryEqualsInsertIntoCpus() {
        Random random = new Random(26212L);
        List<AEKey> keys = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            keys.add(new FixtureSupport.Key("deliver" + i));
        }
        Machines machines = new Machines();
        Grid gated = new Grid(5);
        Grid vanilla = new Grid(5);
        long calls = 0;
        long direct = 0;
        for (int step = 0; step < 20000; step++) {
            int cpu = random.nextInt(5);
            AEKey key = keys.get(random.nextInt(keys.size()));
            int action = random.nextInt(8);
            if (action == 0) {
                KeyCounter loaded = new KeyCounter();
                loaded.add(key, 1 + random.nextInt(40));
                gated.logics.get(cpu).start(copy(loaded));
                vanilla.logics.get(cpu).start(loaded);
            } else if (action == 1) {
                gated.logics.get(cpu).finish();
                vanilla.logics.get(cpu).finish();
            } else if (action == 2) {
                long amount = 1 + random.nextInt(30);
                gated.logics.get(cpu).add(key, amount);
                vanilla.logics.get(cpu).add(key, amount);
            } else {
                long amount = random.nextInt(4) == 0 ? Long.MAX_VALUE : 1 + random.nextInt(60);
                Actionable type = random.nextInt(3) == 0 ? Actionable.SIMULATE : Actionable.MODULATE;
                long now = ++tick;
                int before = machines.calls.get();
                long mine = gated(gated, machines, key, amount, type, now);
                direct += machines.calls.get() == before ? 1 : 0;
                long theirs = vanilla(vanilla, machines, key, amount, type);
                check(mine == theirs, "insertIntoCpus took " + theirs + " of " + key + ", the gate " + mine);
                calls++;
            }
            for (int i = 0; i < 5; i++) {
                check(same(gated.logics.get(i).list, vanilla.logics.get(i).list), "waitingFor of CPU " + i);
            }
        }
        check(direct == calls, "every gated call was served without the method: " + direct + " / " + calls);
        for (Grid grid : List.of(gated, vanilla)) {
            grid.logics.forEach(Logic::finish);
        }
        System.out.println("  direct delivery: " + calls + " inserts equal to insertIntoCpus, method run 0 times");
    }

    /**
     * A service that visits its CPUs in an order of its own (Crazy AE2 Addons' priorities), and CPUs that await items a player
     * brings beside their job's (ExtendedAE Plus): the gate hands a key to the one CPU that takes it and leaves the method the
     * keys more than one would, so every call returns and leaves what the method alone does.
     */
    private static void otherOrdersAndManualItems() {
        Random random = new Random(27010L);
        List<AEKey> keys = new ArrayList<>();
        for (int i = 0; i < 9; i++) {
            keys.add(new FixtureSupport.Key("order" + i));
        }
        Grid gated = new Grid(6, () -> 0, true);
        Grid vanilla = new Grid(6, () -> 0, true);
        long calls = 0;
        long direct = 0;
        for (int step = 0; step < 30000; step++) {
            int cpu = random.nextInt(6);
            AEKey key = keys.get(random.nextInt(keys.size()));
            int action = random.nextInt(9);
            long amount = 1 + random.nextInt(40);
            boolean manual = random.nextInt(6) == 0;
            if (action < 4) {
                for (Grid grid : List.of(gated, vanilla)) {
                    Logic logic = grid.logics.get(cpu);
                    if (action == 0) {
                        KeyCounter loaded = new KeyCounter();
                        loaded.add(key, amount);
                        logic.start(loaded);
                        if (manual) {
                            logic.manual.add(keys.get(0), amount);
                            GridWaiting.bumpEpoch();
                        }
                    } else if (action == 1) {
                        logic.finish();
                    } else {
                        logic.add(key, amount);
                    }
                }
                continue;
            }
            Actionable type = random.nextInt(3) == 0 ? Actionable.SIMULATE : Actionable.MODULATE;
            long routed = gated.gate.route(key, amount, type, ++tick);
            direct += routed == GridWaiting.METHOD ? 0 : 1;
            long mine = routed == GridWaiting.METHOD ? lastFirst(gated, key, amount, type) : routed;
            long theirs = lastFirst(vanilla, key, amount, type);
            check(mine == theirs, "the service took " + theirs + " of " + key + ", the gate " + mine);
            for (int i = 0; i < 6; i++) {
                check(same(gated.logics.get(i).list, vanilla.logics.get(i).list)
                        && same(gated.logics.get(i).manual, vanilla.logics.get(i).manual), "what CPU " + i + " awaits");
            }
            calls++;
        }
        check(direct * 2 > calls && direct < calls, "most calls direct, the contested ones not: " + direct + " of " + calls);
        for (Grid grid : List.of(gated, vanilla)) {
            grid.logics.forEach(Logic::finish);
        }
        System.out.println("  another order and manual items: " + calls + " inserts as the method alone, " + direct + " without it");
    }

    /** {@code insertIntoCpus} of a service that visits the CPU listed last first. */
    private static long lastFirst(Grid grid, AEKey what, long amount, Actionable type) {
        long inserted = 0;
        for (int i = grid.logics.size() - 1; i >= 0; i--) {
            inserted += grid.logics.get(i).aco$insert(what, amount - inserted, type);
        }
        return inserted;
    }

    /** {@code CraftingServiceWaitingMixin.aco$gate}: HEAD skip, else direct delivery, else the method. */
    private static long gated(Grid grid, Machines machines, AEKey what, long amount, Actionable type, long now) {
        long routed = grid.gate.route(what, amount, type, now);
        return routed == GridWaiting.METHOD ? vanilla(grid, machines, what, amount, type) : routed;
    }

    /** Advanced AE's {@code insertIntoCpus} as an add-on extends it: its CPU list is rebuilt per call. */
    private static long vanilla(Grid grid, Machines machines, AEKey what, long amount, Actionable type) {
        machines.grid.getMachines(Logic.class);
        long inserted = 0;
        for (Logic logic : grid.logics) {
            inserted += logic.aco$insert(what, amount - inserted, type);
        }
        return inserted;
    }

    /** The compiled gate delivers by itself and never asks the grid for its machines. */
    private static void gateNeverListsMachines() throws IOException {
        Path classes = Path.of(System.getProperty("aco.mixinClasses"));
        ClassNode mixin = new ClassNode();
        new ClassReader(Files.readAllBytes(classes.resolve(
                "com/syaru/ae2craftingoptimizer/mixin/CraftingServiceWaitingMixin.class"))).accept(mixin, 0);
        ClassNode waiting = new ClassNode();
        try (var in = GridWaiting.class.getResourceAsStream("GridWaiting.class")) {
            new ClassReader(in).accept(waiting, 0);
        }
        String gate = "com/syaru/ae2craftingoptimizer/runtime/waiting/GridWaiting";
        check(calls(mixin, "aco$gate", mixin.name, "aco$route") && calls(mixin, "aco$route", gate, "route"),
                "aco$gate routes through GridWaiting.route");
        check(calls(waiting, "route", gate, "deliver"), "GridWaiting.route delivers through GridWaiting.deliver");
        System.out.println("  compiled gate: GridWaiting.route -> deliver at HEAD, Grid.getMachines never called");
    }

    /** Whether {@code from} calls {@code owner.name}; fails if any method of the class lists machines. */
    private static boolean calls(ClassNode type, String from, String owner, String name) {
        boolean found = false;
        for (MethodNode method : type.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode call) {
                    check(!"getMachines".equals(call.name), type.name + "." + method.name + " lists machines");
                    found |= from.equals(method.name) && owner.equals(call.owner) && name.equals(call.name);
                }
            }
        }
        return found;
    }

    private static KeyCounter copy(KeyCounter counter) {
        KeyCounter copy = new KeyCounter();
        copy.addAll(counter);
        return copy;
    }

    private static boolean same(KeyCounter mine, KeyCounter theirs) {
        if (mine == null || theirs == null) {
            return mine == theirs;
        }
        return FixtureSupport.snapshot(mine).equals(FixtureSupport.snapshot(theirs));
    }

    /** A grid whose {@code getMachines} counts its calls and builds a set each time, as AE2's does. */
    private static final class Machines {
        final AtomicInteger calls = new AtomicInteger();
        final IGrid grid = (IGrid) Proxy.newProxyInstance(IGrid.class.getClassLoader(), new Class<?>[] {IGrid.class},
                (proxy, method, args) -> {
                    if ("getMachines".equals(method.getName())) {
                        calls.incrementAndGet();
                        return ImmutableSet.of();
                    }
                    throw new AssertionError("unexpected grid call " + method.getName());
                });
    }

    private static void noWaitingIsImmediateZero() {
        Grid grid = new Grid(2);
        AEKey key = new FixtureSupport.Key("idle");
        check(grid.gate.bypass(key, ++tick), "no waiting CPU: insertIntoCpus returns 0 at HEAD");
        check(KeyIndex.GLOBAL.lookup(key) < 0, "a key nobody waits for is never indexed by the gate");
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
        check(WaitingBitMask.SHARED.refCount(KeyIndex.GLOBAL.lookup(key)) == 1, "one CPU left");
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
        final GridWaiting gate;

        Grid(int count) {
            this(count, () -> 0);
        }

        Grid(int count, java.util.function.IntSupplier hiddenJobs) {
            this(count, hiddenJobs, false);
        }

        Grid(int count, java.util.function.IntSupplier hiddenJobs, boolean sorted) {
            gate = new GridWaiting(new Object(), new GridWaiting.CpuCensus() {
                @Override
                public Iterable<ICraftingCPU> aco$cpus() {
                    return cpus;
                }

                @Override
                public int aco$hiddenJobs() {
                    return hiddenJobs.getAsInt();
                }
            }, sorted);
            for (int i = 0; i < count; i++) {
                Logic logic = new Logic();
                logics.add(logic);
                cpus.add(new TrackedCpu(logic));
            }
        }
    }

    /** The CPU logic as the waiting mixins see it: postChange per row, resync on submit/load/finish. */
    private static final class Logic implements CpuWaiting.Host {
        final CpuWaiting waiting = new CpuWaiting();
        /** What a player is to bring for the job, beside its list. */
        final KeyCounter manual = new KeyCounter();
        KeyCounter list;

        void start(KeyCounter loaded) {
            list = loaded;
            waiting.resync(list);
            GridWaiting.bumpEpoch();
        }

        @Override
        public boolean aco$awaitsAside() {
            return !manual.isEmpty();
        }

        void finish() {
            list = null;
            manual.clear();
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

        /** AE2's {@code CraftingCpuLogic.insert}: takes up to what {@code waitingFor} lists, on MODULATE. */
        @Override
        public long aco$insert(AEKey what, long amount, Actionable type) {
            long take = list == null ? 0 : Math.min(amount, list.get(what));
            if (take > 0 && type == Actionable.MODULATE) {
                add(what, -take);
            }
            long more = list == null ? 0 : Math.min(amount - Math.max(0, take), manual.get(what));
            if (more > 0 && type == Actionable.MODULATE) {
                manual.remove(what, more);
                manual.removeZeros();
            }
            return Math.max(0, take) + Math.max(0, more);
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
