package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.UnifiedCommand;
import com.syaru.ae2craftingoptimizer.unified.codec.JobCodec;
import com.syaru.ae2craftingoptimizer.unified.codec.JobCodecs;
import com.syaru.ae2craftingoptimizer.unified.codec.UnifiedStorage;
import com.syaru.ae2craftingoptimizer.unified.exec.JobSink;
import com.syaru.ae2craftingoptimizer.unified.exec.NeedBalanceProbe;
import com.syaru.ae2craftingoptimizer.unified.exec.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.exec.RuntimeHost;
import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.FixtureTicks;
import com.syaru.ae2craftingoptimizer.unified.front.GridCatalog;
import com.syaru.ae2craftingoptimizer.unified.front.OwedProbe;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.plan.UnifiedPlanner;
import com.syaru.ae2craftingoptimizer.unified.returns.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.storage.IStorageService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.big.BigCalculation;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import com.syaru.ae2craftingoptimizer.big.BigStock;
import com.syaru.ae2craftingoptimizer.api.StorageVersion;
import com.syaru.ae2craftingoptimizer.v3.config.AcoFlags;
import net.minecraft.core.BlockPos;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoSubmitResult;
import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import com.syaru.ae2craftingoptimizer.v3.job.TaskState;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.plan.PlannedTask;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlan;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import com.syaru.ae2craftingoptimizer.v3.runtime.GridRuntime;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;

/**
 * The Forge layer of v3 jobs on a simulated grid: an exact plan becomes a {@link UnifiedPlan} in AE2's
 * craft order, is submitted to an idle CPU (its items taken at submit, as AE2 takes them; what the
 * network withheld then is drawn a few ticks of work at a time), and runs to the end through the real sink, whose slow lane is AE2's own input
 * extraction (substitutes, container items) over the job's table; machine outputs come back through
 * the v3 insert route. A task short of network items waits without touching the network until its
 * storage changes; providers are looked up once per pattern until the grid's providers change. The
 * CPU's job survives a save, cancelling and a stale plan return every item, the insert route takes only
 * what jobs await, and what storage does not take goes to the return store at once, the CPU free.
 */
public final class UnifiedJobFixture {
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    private UnifiedJobFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        amountsParse();
        runsToTheEnd();
        drawsAsNeeded();
        waitsForMaterialsWithoutPolling();
        drawMarksTheCpuDirty();
        survivesSave();
        cancelReturnsEverything();
        stalePlanTakesNothing();
        withheldDrawIsRefused();
        insertRouteTakesOnlyAwaited();
        returnsAreBounded();
        substituteLeavesPlannedKey();
        needBalanceNeverWraps();
        System.out.println("Unified job fixture passed (plan, submit, draws as needed, waits without polling, "
                + "cached providers, save, cancel, return store, routing, substitutes off planned keys)");
    }

    private static void amountsParse() {
        check(UnifiedCommand.amount("0") == null && UnifiedCommand.amount("-1") == null, "non-positive refused");
        check(BigInteger.ONE.equals(UnifiedCommand.amount("1")), "1 parses");
        String limit = "1" + "0".repeat(1024);
        check(new BigInteger(limit).equals(UnifiedCommand.amount(limit)), "10^1024 parses");
        check(UnifiedCommand.amount(limit.substring(0, 1024) + "1") == null, "beyond 10^1024 refused");
    }

    /**
     * A simulated network with one CPU: top needs 2 mid and a substitutable sub; mid needs 3 leaf in
     * buckets. The machine returns outputs and containers into the network at the start of the next tick.
     */
    public static final class World {
        static final int[] WORLDS = {0};
        static final int VERSION = 0;
        static final int EXTRACTS = 1;
        static final int LOOKUPS = 2;
        static final int GENERATION = 3;
        static final int DIRTY = 4;
        public final int number = ++WORLDS[0];
        public final BigWorld planner;
        final Map<AEKey, BigInteger> stock = new LinkedHashMap<>();
        public final AEKey top = key("top", null);
        public final AEKey mid = key("mid", null);
        public final AEKey leaf = key("leaf", null);
        public final AEKey bucket = key("bucket", null);
        final Object family = new Object();
        public final AEKey subA = key("subA", family);
        public final AEKey subB = key("subB", family);
        public final ClusterJobs slot;
        /** The CPU's storage before its v3 jobs reserve theirs (the CPU reports it with theirs out). */
        long freeBytes = Long.MAX_VALUE;
        final ICraftingService service;
        public final IGrid grid;
        public final UnifiedHost cpu;
        public final GridRuntime<AEKey> runtime;
        private final IActionSource src;
        private final Object[] cpus;
        public final List<GenericStack> machine = new java.util.ArrayList<>();
        final long[] counters = new long[5];
        public long acceptPerCall = Long.MAX_VALUE;
        public boolean refusePushes;
        /**
         * The network shows its stock but gives none (a SIMULATE sees it, a MODULATE takes nothing): a job submitted
         * meanwhile is refused and gets nothing, as AE2's {@code tryExtractInitialItems} refuses it.
         */
        boolean withholding;
        /** The network throws on its {@code n}-th MODULATE extract from now (0: never). */
        int throwOnExtract;
        /** The network throws on every MODULATE insert. */
        boolean insertThrows;
        /** The CPU's blocks are no longer there (chunk unload or re-form): the ticker drops the live job. */
        boolean gone;
        /** The CPU is not active on its grid (powered down): its saved state stays saved. */
        boolean offline;
        /** Whom the CPU is set to take orders from by itself. */
        appeng.api.config.CpuSelectionMode mode = appeng.api.config.CpuSelectionMode.ANY;
        /** The CPU has no grid node (its cable cut, or its core's chunk unloaded): its job is parked. */
        public boolean gridless;
        /** The CPU's logic reports its ACO orders' awaited items to the crafting service (an AE2 CPU). */
        boolean reportsWaits = true;
        /** The CPU runs its ACO orders itself, on no logic (an Advanced AE quantum computer). */
        boolean onCluster;
        /** The stamp of what the CPU's v3 jobs await that the crafting service read last ({@code aco$waitsChanged}). */
        long waitStamp;
        BigPlan lastPlan;
        public int pushes;
        /** The CPU logic fronts by job id ({@code aco$frontOf}): none unless a fixture fronts a job. */
        java.util.function.Function<Object, Object> fronts = id -> null;

        public World() {
            this(ClusterJobs.cpu());
        }

        /** A world whose CPU holds {@code jobs}: an AE2 CPU's, or a quantum computer's. */
        public World(ClusterJobs jobs) {
            this(jobs, new BigWorld(), true);
        }

        /** A world over {@code network}'s patterns, emitters and stock, with no patterns of its own. */
        public World(BigWorld network) {
            this(ClusterJobs.cpu(), network, false);
        }

        private World(ClusterJobs jobs, BigWorld network, boolean own) {
            slot = jobs;
            planner = network;
            if (own) {
                ownPatterns();
            } else {
                for (var entry : network.stock) {
                    stock.put(entry.getKey(), BigInteger.valueOf(entry.getLongValue()));
                }
            }
            ICraftingProvider provider = proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
                case "pushPattern" -> !refusePushes && craft((IPatternDetails) a[0], (KeyCounter[]) a[1]);
                case "isBusy" -> false;
                default -> throw new AssertionError(m.getName());
            });
            Object[] holder = new Object[2];
            service = (ICraftingService) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {ICraftingService.class, RuntimeHost.class, JobSink.Providers.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "aco$runtime" -> holder[0];
                        case "aco$providerGeneration" -> counters[GENERATION];
                        case "of" -> {
                            counters[LOOKUPS]++;
                            yield List.of(provider);
                        }
                        case "getCpus" -> com.google.common.collect.ImmutableSet.of(holder[1]);
                        case "getCraftingFor" -> planner.service.getCraftingFor((AEKey) a[0]);
                        default -> throw new AssertionError(m.getName());
                    });
            runtime = GridCatalog.runtime(service);
            holder[0] = runtime;
            MEStorage inventory = proxy(MEStorage.class, (m, a) -> switch (m.getName()) {
                case "insert" -> insert((AEKey) a[0], (Long) a[1], (Actionable) a[2]);
                case "extract" -> extract((AEKey) a[0], (Long) a[1], (Actionable) a[2]);
                default -> throw new AssertionError(m.getName());
            });
            IStorageService storage = (IStorageService) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {IStorageService.class, StorageVersion.class},
                    (p, m, a) -> "aco$storageVersion".equals(m.getName()) ? counters[VERSION] : inventory);
            IEnergyService energy = proxy(IEnergyService.class, (m, a) -> a[0]);
            grid = proxy(IGrid.class, (m, a) -> switch (m.getName()) {
                case "getCraftingService" -> service;
                case "getStorageService" -> storage;
                case "getEnergyService" -> energy;
                default -> throw new AssertionError(m.getName());
            });
            src = proxy(IActionSource.class, (m, a) -> null);
            cpus = holder;
            cpu = host(slot, () -> gone);
            holder[1] = cpu;
        }

        private void ownPatterns() {
            planner.add(new BigWorld.Pattern("mid", new GenericStack[] {new GenericStack(mid, 1)},
                    new BigWorld.Input[] {new BigWorld.Input(new GenericStack[] {new GenericStack(leaf, 1)}, 3, bucket,
                            false)}));
            planner.add(new BigWorld.Pattern("top", new GenericStack[] {new GenericStack(top, 1)},
                    new BigWorld.Input[] {input(mid, 2), new BigWorld.Input(new GenericStack[] {
                        new GenericStack(subA, 1)}, 1, null, true)}));
            stock.put(leaf, BigInteger.valueOf(1000));
            stock.put(subB, BigInteger.valueOf(100));
        }

        /**
         * A CPU of this world's grid over {@code cpuSlot}: the world's own, or the CPU AE2 re-forms when a
         * chunk loads again (from then on the one the crafting service lists).
         */
        UnifiedHost host(ClusterJobs cpuSlot, java.util.function.BooleanSupplier taken) {
            Codecs codecs = new Codecs(this);
            return (UnifiedHost) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {ICraftingCPU.class, UnifiedHost.class}, (p, m, a) -> switch (m.getName()) {
                        case "aco$jobs" -> cpuSlot;
                        case "aco$cpuGone" -> taken.getAsBoolean();
                        case "aco$ownJobs" -> false;
                        case "aco$cpuActive" -> !offline && !gridless;
                        case "aco$grid" -> gridless ? null : grid;
                        case "aco$level" -> null;
                        case "aco$codecs" -> codecs;
                        case "aco$capacityChanged" -> null;
                        case "aco$markDirty" -> {
                            counters[DIRTY]++;
                            yield null;
                        }
                        case "aco$src" -> src;
                        case "aco$coProcessors" -> 7;
                        case "aco$selectionMode" -> mode;
                        case "aco$frontOf" -> fronts.apply(a[0]);
                        case "aco$reportsOrderWaits" -> reportsWaits;
                        case "aco$ordersOnCluster" -> onCluster;
                        case "aco$waitsChanged" -> waitsChanged((Long) a[0]);
                        case "aco$freeBytes" -> Math.max(0L, freeBytes
                                - cpuSlot.engine().accounting().reservedTotal().min(LONG_MAX).longValue());
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == a[0];
                        default -> throw new AssertionError(m.getName());
                    });
        }

        /** As the CPUs remember the stamp the crafting service read last: whether {@code stamp} differs from it. */
        private boolean waitsChanged(long stamp) {
            boolean changed = stamp != waitStamp;
            waitStamp = stamp;
            return changed;
        }

        /** The CPU AE2 re-forms on reload replaces the world's own in the crafting service. */
        public UnifiedHost reformed(ClusterJobs cpuSlot) {
            UnifiedHost reformed = host(cpuSlot, () -> false);
            cpus[1] = reformed;
            return reformed;
        }

        /** The machine crafts at once; outputs and container items go into the network. */
        private boolean craft(IPatternDetails details, KeyCounter[] inputs) {
            pushes++;
            IPatternDetails.IInput[] slots = details.getInputs();
            for (int x = 0; x < slots.length; x++) {
                for (var entry : inputs[x]) {
                    AEKey container = slots[x].getRemainingKey(entry.getKey());
                    if (container != null) {
                        machine.add(new GenericStack(container, entry.getLongValue()));
                    }
                }
            }
            machine.addAll(List.of(details.getOutputs()));
            return true;
        }

        public void deliver() {
            List<GenericStack> out = List.copyOf(machine);
            machine.clear();
            for (GenericStack stack : out) {
                insert(stack.what(), stack.amount(), Actionable.MODULATE);
            }
        }

        /** As AE2's network: the crafting service's storage first (the v3 jobs), then the cells. */
        public long insert(AEKey key, long amount, Actionable mode) {
            if (insertThrows && mode == Actionable.MODULATE) {
                throw new IllegalStateException("storage insert failed");
            }
            long accepted = Math.min(amount, acceptPerCall);
            long jobs = RuntimeHost.take(runtime, key, accepted, mode);
            if (mode == Actionable.MODULATE) {
                stock.merge(key, BigInteger.valueOf(accepted - jobs), BigInteger::add);
                counters[VERSION]++;
            }
            return accepted;
        }

        private long extract(AEKey key, long amount, Actionable mode) {
            counters[EXTRACTS]++;
            if (mode == Actionable.MODULATE && throwOnExtract > 0 && --throwOnExtract == 0) {
                throw new IllegalStateException("storage extract failed");
            }
            counters[VERSION] += mode == Actionable.MODULATE ? 1 : 0;
            long taken = stock.getOrDefault(key, BigInteger.ZERO).min(BigInteger.valueOf(amount)).longValue();
            taken = withholding && mode == Actionable.MODULATE ? 0L : taken;
            if (mode == Actionable.MODULATE) {
                stock.merge(key, BigInteger.valueOf(-taken), BigInteger::add);
            }
            return taken;
        }

        /** Moves what the CPU's job holds back to owed and to the network ({@link OwedProbe#oweHeld}). */
        void oweHeld() {
            BigCountTable moved = OwedProbe.oweHeld(slot, slot.job());
            moved.forEachNonZero(id -> stock.merge(KeyIndex.GLOBAL.keyOf(id), moved.getBig(id), BigInteger::add));
        }

        public BigInteger stock(AEKey key) {
            return stock.getOrDefault(key, BigInteger.ZERO);
        }

        public UnifiedPlan plan(AEKey what, long amount) {
            planner.stock.clear();
            stock.forEach((key, value) -> planner.stock.add(key, value.min(LONG_MAX).longValue()));
            BigPlan plan = new BigCalculation(planner.service, null, BigStock.of(planner.stock), what)
                    .run(BigInteger.valueOf(amount), false);
            lastPlan = plan;
            return UnifiedPlanner.convert(plan);
        }

        public void tickUntilIdle(int maxTicks) {
            for (int tick = 1; tick <= maxTicks && slot.busy(); tick++) {
                deliver();
                FixtureTicks.serverTick(tick);
            }
            deliver();
        }

        /** Keys are named per world: the codec finds a key by name. */
        private static AEKey key(String name, Object family) {
            return new BigWorld.Key(name + "#" + WORLDS[0], BigWorld.ITEMS, family, 0, 0);
        }

        private static BigWorld.Input input(AEKey key, long multiplier) {
            return new BigWorld.Input(new GenericStack[] {new GenericStack(key, 1)}, multiplier, null, false);
        }
    }

    private static void runsToTheEnd() {
        World world = new World();
        UnifiedPlan plan = world.plan(world.top, 10);
        check(plan.isComplete(), "the plan is complete (subB substitutes subA)");
        List<IPatternDetails> order = List.copyOf(world.lastPlan.items().crafts().keySet());
        check(plan.tasks().size() == 2 && PatternIds.details(plan.tasks().get(0).patternId()) == order.get(0)
                && PatternIds.details(plan.tasks().get(1).patternId()) == order.get(1),
                "tasks keep the planner's craft order");
        check(executions(plan, "mid") == 20 && executions(plan, "top") == 10, "20 mid and 10 top crafts");
        AcoSubmitResult result = UnifiedSubmit.submit(world.grid, plan, -1, 0);
        check(result.isAccepted(), "submitted: " + result.status());
        check(world.stock(world.leaf).intValue() == 940 && world.stock(world.subB).intValue() == 90,
                "the plan's items are taken at submit, as AE2 takes them");
        check(world.slot.job().cpuInventory().getLongClamped(KeyIndex.GLOBAL.idOf(world.leaf)) == 60,
                "the CPU holds the plan's 60 leaf from the start");
        world.tickUntilIdle(500);
        check(world.counters[World.LOOKUPS] == 2, "providers looked up once per pattern: "
                + world.counters[World.LOOKUPS]);
        check(!world.slot.busy() && world.runtime.jobs().size() == 0, "the job ends and the CPU is free");
        check(world.stock(world.top).intValue() == 10, "10 top delivered: " + world.stock(world.top));
        check(world.stock(world.bucket).intValue() == 60, "60 buckets returned");
        check(world.stock(world.mid).signum() == 0 && world.stock(world.leaf).intValue() == 940
                && world.stock(world.subB).intValue() == 90, "nothing else changed");
        check(world.pushes == 30, "30 pushes");
        for (AEKey key : List.of(world.top, world.mid, world.bucket)) {
            check(WaitingBitMask.SHARED.refCount(KeyIndex.GLOBAL.lookup(key)) == 0, "no wait left on " + key);
        }
    }

    /**
     * What a slot owes (the part of a key beyond a long, or a saved slot's owed counts) the job draws as its tasks
     * need it, a few ticks of inputs at a time, never the whole order.
     */
    private static void drawsAsNeeded() {
        World world = new World();
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 100), -1, 0).isAccepted(), "submitted");
        world.oweHeld();
        check(world.stock(world.leaf).intValue() == 1000, "all owed");
        int leaf = KeyIndex.GLOBAL.idOf(world.leaf);
        long most = 0;
        for (int tick = 1; tick <= 500 && world.slot.busy(); tick++) {
            world.deliver();
            FixtureTicks.serverTick(tick);
            most = Math.max(most, world.slot.job() == null ? 0 : world.slot.job().cpuInventory().getLongClamped(leaf));
            check(tick != 3 || world.stock(world.leaf).intValue() > 400, "drawn as used, not at once");
            world.counters[World.GENERATION] += tick == 5 ? 1 : 0;
        }
        world.deliver();
        long window = 3 * 8 * AcoFlags.DRAW_TICKS;
        check(!world.slot.busy() && world.stock(world.top).intValue() == 100, "100 top delivered");
        check(most > 0 && most <= window, "at most " + window + " leaf held at once: " + most);
        check(world.stock(world.leaf).intValue() == 400 && world.stock(world.subB).signum() == 0,
                "exactly the plan's items used");
        long lookups = world.counters[World.LOOKUPS];
        check(lookups > 2 && lookups <= 4, "looked up again only after the providers changed: " + lookups);
    }

    /**
     * A task whose network items vanished waits: once it has looked, it is skipped without touching the
     * network until the storage changes, then runs on.
     */
    private static void waitsForMaterialsWithoutPolling() {
        World world = new World();
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        world.oweHeld();
        world.stock.put(world.leaf, BigInteger.ZERO);
        world.counters[World.VERSION]++;
        for (int tick = 1; tick <= 5; tick++) {
            world.deliver();
            FixtureTicks.serverTick(tick);
        }
        long extracts = world.counters[World.EXTRACTS];
        for (int tick = 6; tick <= 30; tick++) {
            world.deliver();
            FixtureTicks.serverTick(tick);
        }
        check(world.counters[World.EXTRACTS] == extracts, "no network access while waiting: "
                + (world.counters[World.EXTRACTS] - extracts));
        check(world.slot.busy() && world.slot.job() != null && world.pushes == 0, "the job waits for leaf");
        world.stock.put(world.leaf, BigInteger.valueOf(1000));
        world.counters[World.VERSION]++;
        world.tickUntilIdle(500);
        check(!world.slot.busy() && world.stock(world.top).intValue() == 10, "it runs on once leaf is back");
    }

    /**
     * Regression of #262: a tick that draws inputs but pushes nothing still marks the CPU dirty, so the
     * CPU's held items are saved with the network they left.
     */
    public static void drawMarksTheCpuDirty() {
        World world = new World();
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        world.oweHeld();
        world.refusePushes = true;
        long dirty = world.counters[World.DIRTY];
        FixtureTicks.serverTick(1);
        int leaf = KeyIndex.GLOBAL.idOf(world.leaf);
        check(world.pushes == 0 && world.slot.job().cpuInventory().getLongClamped(leaf) > 0,
                "inputs drawn, nothing pushed");
        check(world.counters[World.DIRTY] > dirty, "the draw marked the CPU dirty without a push");
        world.refusePushes = false;
        world.tickUntilIdle(500);
        check(!world.slot.busy() && world.stock(world.top).intValue() == 10, "and the job runs on");
    }

    private static int executions(UnifiedPlan plan, String pattern) {
        for (PlannedTask task : plan.tasks()) {
            if (pattern.equals(PatternIds.details(task.patternId()).toString())) {
                return task.executions().intValueExact();
            }
        }
        return 0;
    }

    private static void survivesSave() {
        World world = new World();
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        FixtureTicks.serverTick(1);
        UnifiedJob job = world.slot.job();
        AEKey extra = World.key("extra", null);
        BigInteger huge = BigInteger.TEN.pow(30);
        job.cpuInventory().addBig(KeyIndex.GLOBAL.idOf(extra), huge);
        Codecs codecs = new Codecs(world);
        UnifiedJob back = JobCodec.read(JobCodec.write(job, codecs), 42, null, codecs);
        check(back.meta().jobId().equals(job.meta().jobId()) && back.meta().cpuSlotId() == 42, "id and slot");
        check(back.meta().totalTarget().equals(job.meta().totalTarget())
                && back.meta().completedTarget().equals(job.meta().completedTarget()), "target and progress");
        check(back.cpuInventory().getBig(KeyIndex.GLOBAL.idOf(extra)).equals(huge), "10^30 held exactly");
        check(same(job.cpuInventory(), back.cpuInventory()) && same(job.waitingFor(), back.waitingFor()),
                "inventory and waits");
        List<TaskState> before = job.tasks();
        List<TaskState> after = back.tasks();
        int open = 0;
        for (TaskState task : before) {
            open += task.isDone() ? 0 : 1;
        }
        check(after.size() == open, "open tasks saved");
        world.tickUntilIdle(50);
        BigInteger perCall = LONG_MAX.multiply(BigInteger.valueOf(64));
        BigInteger stored = world.stock(extra);
        check(stored.equals(perCall), "returned in bounded steps: " + stored);
        check(stored.add(ReturnStores.pending(extra)).equals(huge), "10^30 conserved: storage and return store");
        check(!world.slot.busy() && world.slot.job() == null, "the CPU is free at once");
        int[] ids = ReturnStores.ids();
        check(ReturnStores.claim(ids[ids.length - 1], world.grid, Level.OVERWORLD, BlockPos.ZERO)
                && world.stock(extra).equals(perCall.add(perCall)), "a claim returns into the named grid");
        check(world.stock(extra).add(ReturnStores.pending(extra)).equals(huge), "still conserved");
        ReturnStores.detach();
    }

    private static boolean same(BigCountTable a, BigCountTable b) {
        boolean[] same = {a.nonZeroCount() == b.nonZeroCount()};
        a.forEachNonZero(id -> same[0] &= a.getBig(id).equals(b.getBig(id)));
        return same[0];
    }

    /** Names for keys and patterns: the fixture's keys cannot be written as AE2 tags. */
    public record Codecs(World world) implements JobCodecs {
        @Override
        public CompoundTag keyTag(AEKey key) {
            CompoundTag tag = new CompoundTag();
            tag.putString("n", key.toString());
            return tag;
        }

        @Override
        public AEKey key(CompoundTag tag) {
            for (int id = 0; id < KeyIndex.GLOBAL.size(); id++) {
                AEKey key = KeyIndex.GLOBAL.keyOf(id);
                if (key != null && key.toString().equals(tag.getString("n"))) {
                    return key;
                }
            }
            return null;
        }

        @Override
        public CompoundTag patternTag(IPatternDetails details) {
            CompoundTag tag = new CompoundTag();
            tag.putString("n", details.toString());
            return tag;
        }

        @Override
        public IPatternDetails pattern(CompoundTag tag, Level level) {
            for (List<IPatternDetails> list : world.planner.patterns.values()) {
                for (IPatternDetails details : list) {
                    if (details.toString().equals(tag.getString("n"))) {
                        return details;
                    }
                }
            }
            return null;
        }
    }

    /**
     * 3.0.3: a slot that could take a substitute leaves what another task was planned to take. Gear takes 2 ingots
     * (each leaves a mold), 3 more, and 2 dust; dust is made from a mold or an ingot, and an ingot. The plan makes
     * dust from the molds the gears give back. AE2's choice, which takes the first input the job holds, made dust from
     * ingots whenever the molds were out, and the last gears waited for ever on ingots the dust took (seen in the random
     * networks run as jobs); the job now runs to the end and delivers the whole order.
     */
    private static void substituteLeavesPlannedKey() {
        BigWorld network = new BigWorld();
        AEKey gear = World.key("gear", null);
        AEKey dust = World.key("dust", null);
        AEKey ingot = World.key("ingot", null);
        AEKey mold = World.key("mold", null);
        network.add(new BigWorld.Pattern("gear", new GenericStack[] {new GenericStack(gear, 1), new GenericStack(dust, 1)},
                new BigWorld.Input[] {new BigWorld.Input(new GenericStack[] {new GenericStack(ingot, 1)}, 2, mold, false),
                    new BigWorld.Input(new GenericStack[] {new GenericStack(ingot, 3), new GenericStack(ingot, 4)}, 1,
                            null, false), World.input(dust, 2)}));
        network.add(new BigWorld.Pattern("dust", new GenericStack[] {new GenericStack(dust, 1)}, new BigWorld.Input[] {
            new BigWorld.Input(new GenericStack[] {new GenericStack(mold, 1), new GenericStack(ingot, 1)}, 1, null, false),
            new BigWorld.Input(new GenericStack[] {new GenericStack(ingot, 1)}, 1, ingot, false)}));
        network.stock.add(mold, 10);
        network.stock.add(ingot, 165);
        World world = new World(network);
        BigPlan plan = new BigCalculation(network.service, null, BigStock.of(network.stock), gear)
                .run(BigInteger.valueOf(31), true);
        check(!plan.is(BigPlan.SIMULATION), "the plan makes dust from the molds given back: " + plan.items().crafts());
        check(UnifiedSubmit.submit(world.grid, UnifiedPlanner.convert(plan), -1, 0).isAccepted(), "submitted");
        world.tickUntilIdle(2000);
        check(!world.slot.busy(), "the job runs to the end, no task waiting for ever");
        check(world.stock(gear).equals(plan.amount()), "the whole order delivered: " + world.stock(gear));
    }

    /**
     * 3.0.3: a key's balance never wraps a long. The other tasks need 6e18 of a key, the pattern being chosen 6e18 more
     * (6e18 executions left, one each), the job holds 100: in longs {@code 100 - 6e18 - 6e18} wraps to a positive room;
     * the balance is exact from a quarter of the long range on, so there is no room and no copy. Random holdings and
     * needs on both sides of that bound give the room the exact sum gives.
     */
    private static void needBalanceNeverWraps() {
        AEKey key = World.key("wide", null);
        BigWorld.Pattern pattern = new BigWorld.Pattern("wide", new GenericStack[] {new GenericStack(World.key("out", null), 1)},
                new BigWorld.Input[] {World.input(key, 1)});
        int id = KeyIndex.GLOBAL.idOf(key);
        BigInteger six = BigInteger.valueOf(6_000_000_000_000_000_000L);
        NeedBalanceProbe probe = new NeedBalanceProbe(BigInteger.valueOf(100), six, pattern, six, id);
        check(probe.room(0L) == 0L && probe.room(1L) == 0L, "no room: the needs are 12e18 against 100 held");
        check(probe.copies(1L, Long.MAX_VALUE) == 0L, "and no copy");
        java.util.Random random = new java.util.Random(291);
        for (int i = 0; i < 20_000; i++) {
            long bound = random.nextBoolean() ? NeedBalanceProbe.limit() * 2 : 1_000_000L;
            BigInteger held = BigInteger.valueOf(Math.floorMod(random.nextLong(), bound));
            BigInteger others = BigInteger.valueOf(Math.floorMod(random.nextLong(), bound));
            BigInteger rem = BigInteger.valueOf(1 + Math.floorMod(random.nextLong(), bound));
            long thisCopy = Math.floorMod(random.nextLong(), 1000L);
            long room = new NeedBalanceProbe(held, others, pattern, rem, id).room(thisCopy);
            BigInteger exact = held.subtract(others).subtract(rem.subtract(BigInteger.ONE)).subtract(BigInteger.valueOf(thisCopy));
            check(BigInteger.valueOf(room).equals(exact.max(BigInteger.ZERO).min(LONG_MAX)),
                    "room " + room + " for held " + held + ", others " + others + ", rem " + rem + ", copy " + thisCopy);
        }
    }

    private static void cancelReturnsEverything() {
        World world = new World();
        Map<AEKey, BigInteger> initial = new HashMap<>(world.stock);
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 1), -1, 0).status()
                == AcoSubmitResult.Status.NO_AVAILABLE_CPU, "a busy CPU takes no second job");
        check(UnifiedJobs.cancel(world.cpu), "cancelled");
        check(!world.slot.busy() && world.runtime.jobs().size() == 0, "the CPU is free");
        world.stock.values().removeIf(value -> value.signum() == 0);
        check(world.stock.equals(initial), "every item back: " + world.stock);
    }

    private static void stalePlanTakesNothing() {
        World world = new World();
        UnifiedPlan plan = world.plan(world.top, 10);
        world.stock.put(world.leaf, BigInteger.valueOf(50));
        Map<AEKey, BigInteger> initial = new HashMap<>(world.stock);
        check(UnifiedSubmit.submit(world.grid, plan, -1, 0).status()
                == AcoSubmitResult.Status.INSUFFICIENT_NETWORK_STOCK, "a shortfall is refused");
        world.stock.values().removeIf(value -> value.signum() == 0);
        check(world.stock.equals(initial) && !world.slot.busy(), "nothing taken, the CPU is free");
    }

    /**
     * A network that shows its stock but gives none at the draw (stock that moved between the check and the draw):
     * the submit is refused and the network keeps every item, as AE2 refuses a job whose items it cannot take.
     */
    private static void withheldDrawIsRefused() {
        World world = new World();
        world.withholding = true;
        Map<AEKey, BigInteger> initial = new HashMap<>(world.stock);
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).status()
                == AcoSubmitResult.Status.INSUFFICIENT_NETWORK_STOCK, "a draw that comes short is refused");
        world.withholding = false;
        world.stock.values().removeIf(value -> value.signum() == 0);
        check(world.stock.equals(initial) && !world.slot.busy() && world.runtime.jobs().size() == 0,
                "nothing taken, nothing owed, the CPU is free");
    }

    private static void insertRouteTakesOnlyAwaited() {
        World world = new World();
        UnifiedJob job = world.runtime.submitDirect(0,
                new UnifiedPlanBuilder(KeyIndex.GLOBAL.idOf(world.top), BigInteger.valueOf(7)).build(BigInteger.ZERO,
                        false), 0);
        int mid = KeyIndex.GLOBAL.idOf(world.mid);
        int top = KeyIndex.GLOBAL.idOf(world.top);
        job.expectOutput(mid, BigInteger.valueOf(5), world.runtime.waitingMask());
        job.expectOutput(top, BigInteger.valueOf(7), world.runtime.waitingMask());
        check(RuntimeHost.take(world.runtime, world.mid, 8, Actionable.SIMULATE) == 5, "simulate offers 5");
        check(job.cpuInventory().isZero(mid), "simulate changes nothing");
        check(RuntimeHost.take(world.runtime, world.mid, 8, Actionable.MODULATE) == 5, "the job takes 5 of 8");
        check(job.cpuInventory().getLongClamped(mid) == 5 && RuntimeHost.take(world.runtime, world.mid, 8,
                Actionable.MODULATE) == 0, "held, and no longer awaited");
        check(RuntimeHost.take(world.runtime, world.top, 3, Actionable.MODULATE) == 0
                && job.meta().completedTarget().intValue() == 3, "the final output counts and goes on to storage");
        check(RuntimeHost.take(world.runtime, world.leaf, 3, Actionable.MODULATE) == 0, "unawaited keys pass");
        world.runtime.cancel(job.meta().jobId(), (id, amount) -> amount);
    }

    private static void returnsAreBounded() {
        World world = new World();
        world.acceptPerCall = 10;
        BigCountTable leftovers = new BigCountTable();
        UnifiedStorage storage = new UnifiedStorage(world.grid, null, leftovers);
        int leaf = KeyIndex.GLOBAL.idOf(world.leaf);
        check(storage.returnToNetwork(leaf, BigInteger.valueOf(1000)).intValue() == 1000,
                "the storage owns the whole return: stored or kept as leftovers");
        check(leftovers.getLongClamped(leaf) == 990 && world.stock(world.leaf).intValue() == 1010,
                "a full storage keeps the rest as leftovers");
        world.acceptPerCall = Long.MAX_VALUE;
        storage.returnToNetwork(leaf, BigInteger.valueOf(5));
        check(leftovers.getLongClamped(leaf) == 990 && world.stock(world.leaf).intValue() == 1015,
                "a later return stores in full");
    }

    private static <T> T proxy(Class<T> type, Handler handler) {
        return type.cast(Proxy.newProxyInstance(UnifiedJobFixture.class.getClassLoader(), new Class<?>[] {type},
                (p, m, a) -> switch (m.getName()) {
                    case "hashCode" -> System.identityHashCode(p);
                    case "equals" -> p == a[0];
                    case "toString" -> type.getSimpleName();
                    default -> handler.handle(m, a);
                }));
    }

    @FunctionalInterface
    private interface Handler {
        Object handle(java.lang.reflect.Method method, Object[] args);
    }
}
