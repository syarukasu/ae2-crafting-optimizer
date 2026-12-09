package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.unified.BreakDrops;
import com.syaru.ae2craftingoptimizer.unified.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.unified.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import net.minecraft.world.item.ItemStack;
import net.minecraft.nbt.CompoundTag;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Regressions of the independent audit of Issue #262, in one place.
 *
 * <ol>
 *   <li>Every compiled main class keeps at most 6 fields besides its constants (static final), and no
 *       mixin handler is a {@code @Redirect} or {@code @Overwrite} (ASM over the compiled classes).</li>
 *   <li>A saturated infinity cell ({@code Long.MAX_VALUE} published) that grows still moves the storage
 *       version, so a task waiting for materials wakes.</li>
 *   <li>A partial accept queues its remainder with the send list's side; a refusal has no side effect;
 *       a (provider, pattern) pair that took only part of a replay is refused for the rest of the tick,
 *       the provider's other patterns are not.</li>
 *   <li>A tick that draws inputs and pushes nothing marks the CPU dirty.</li>
 *   <li>A broken CPU goes as AE2's: it returns what it holds and drops the rest into the world, also
 *       for a job still in saved state; what cannot drop waits in the return store.</li>
 *   <li>On AE2's chunk unload path the core's unload drops the job from the grid, the mask and the
 *       ticker without returning anything; the CPU re-formed from the saved chunk resumes it, nothing
 *       duplicated, lost or left registered. A CPU on no grid parks its job.</li>
 *   <li>A task waiting for materials on an exact single-key slot sleeps on that key's versions alone:
 *       other keys moving through the network every tick never re-evaluate it; it wakes the tick the
 *       missing key arrives, also as growth of a saturated infinity row.</li>
 * </ol>
 */
public final class Audit262RegressionFixture {
    private static final int MAX_FIELDS = 6;
    private static final String REDIRECT = "Lorg/spongepowered/asm/mixin/injection/Redirect;";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    private static final AEKeyType ITEMS = FixtureSupport.type("items262", 1);
    private static final AEKey X = new FixtureSupport.Key("x262", ITEMS);
    private static final AEKey Z = new FixtureSupport.Key("z262", ITEMS);

    private Audit262RegressionFixture() {
    }

    public static void main(String[] args) throws IOException, ReflectiveOperationException {
        FixtureSupport.markBootstrapped();
        int classes = fieldBudgetAndHooks(Path.of(System.getProperty("aco.mixinClasses")));
        FlatNetworkLedgerFixture.saturatedInfinityWakesWaiters();
        SingleCraftingProviderExecutionFixture.remainderNeverWithoutSide();
        partialReplayRefusesThePair();
        UnifiedJobFixture.drawMarksTheCpuDirty();
        breakDropsWhatItCan();
        unloadDetachesAndReloadResumes();
        gridlessCpuParksItsJob();
        waitsOnlyForItsMissingKey();
        System.out.println("Audit #262 regression fixture passed (" + classes + " classes within " + MAX_FIELDS
                + " fields, no @Redirect/@Overwrite; saturated wake; sided remainder; dirty draw; break drops as AE2, the rest stashed; unload detaches and reload resumes; gridless parks;"
                + " waits on its missing key only)");
    }

    /** Scans every compiled main class; returns how many were checked. */
    private static int fieldBudgetAndHooks(Path root) throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(path -> path.toString().endsWith(".class")).forEach(files::add);
        }
        List<String> over = new ArrayList<>();
        for (Path file : files) {
            ClassNode node = new ClassNode();
            new ClassReader(Files.readAllBytes(file)).accept(node, ClassReader.SKIP_CODE);
            int fields = 0;
            for (FieldNode field : node.fields) {
                boolean constant = (field.access & Opcodes.ACC_STATIC) != 0 && (field.access & Opcodes.ACC_FINAL) != 0;
                boolean synthetic = (field.access & Opcodes.ACC_SYNTHETIC) != 0;
                fields += constant || synthetic ? 0 : 1;
            }
            if (fields > MAX_FIELDS) {
                over.add(node.name + " (" + fields + ")");
            }
            for (MethodNode method : node.methods) {
                check(!annotated(method.visibleAnnotations, REDIRECT) && !annotated(method.invisibleAnnotations, REDIRECT)
                        && !annotated(method.visibleAnnotations, OVERWRITE)
                        && !annotated(method.invisibleAnnotations, OVERWRITE),
                        "no @Redirect/@Overwrite: " + node.name + "." + method.name);
            }
        }
        check(files.size() > 100, "the compiled classes were found: " + files.size());
        check(over.isEmpty(), "classes over " + MAX_FIELDS + " fields besides constants: " + over);
        return files.size();
    }

    private static boolean annotated(List<AnnotationNode> annotations, String descriptor) {
        if (annotations == null) {
            return false;
        }
        for (AnnotationNode annotation : annotations) {
            if (descriptor.equals(annotation.desc)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Pass compression goes through the CPU's push guard: a replay that a target takes only in part
     * queues the rest on the sink's side and refuses that (provider, pattern) pair for the rest of the
     * tick; the refused pair's next replay is refused at once, without touching the target, while the
     * provider's other pattern is still replayed.
     */
    private static void partialReplayRefusesThePair() {
        CpuWorld world = new CpuWorld(true);
        CpuWorld.Provider provider = world.provider(1);
        provider.machine.capacity.put(X, 10L);
        IPatternDetails details = world.pattern(new GenericStack[] {new GenericStack(Z, 1)},
                new CpuWorld.Input(new GenericStack(X, 1), 3, null));
        IPatternDetails other = world.pattern(new GenericStack[] {new GenericStack(Z, 1)},
                new CpuWorld.Input(new GenericStack(Z, 1), 1, null));
        AdapterSink sink = new AdapterSink(provider, provider.machine, provider.side, 7);
        DispatchLane.FastBatch lane = new DispatchLane.FastBatch(FlatPatterns.build(details), sink);
        DispatchLane.FastBatch otherLane = new DispatchLane.FastBatch(FlatPatterns.build(other), sink);
        CpuPushGuard guard = new CpuPushGuard();
        guard.begin(1000, 1);
        check(guard.insertBatches(provider, details, lane, 3) == InsertOutcome.COMPLETE
                && !guard.isRejected(provider, details), "a whole replay leaves the pair open");
        check(guard.insertBatches(provider, details, lane, 2) == InsertOutcome.PARTIAL_QUEUED
                && provider.sendDirection == provider.side && provider.sendList.getLong(X) == 5,
                "a partial replay queues the remainder with the side");
        check(guard.isRejected(provider, details), "and refuses the pair for the rest of the tick");
        long held = provider.machine.contents.getLong(X);
        provider.sendList.clear();
        provider.sendDirection = null;
        check(guard.insertBatches(provider, details, lane, 1) == InsertOutcome.REFUSED
                && provider.machine.contents.getLong(X) == held && provider.sendList.isEmpty(),
                "a refused pair's next replay is refused without touching the target");
        check(!guard.isRejected(provider, other) && guard.insertBatches(provider, other, otherLane, 4)
                == InsertOutcome.COMPLETE && provider.machine.contents.getLong(Z) == 4,
                "the same provider's other pattern still replays");
        guard.begin(1000, 2);
        check(!guard.isRejected(provider, details), "the next tick forgets the refusal");
    }

    /**
     * {@code breakCluster} (the blocks are broken), as AE2's own CPU: the job is cancelled, held items
     * return to the network and what it refuses drops into the world; what cannot drop (AE2's drop limit,
     * non-item keys, beyond a long) waits in the return store, and the CPU is free. A job still in saved
     * state (grid offline, never restored) goes the same way.
     */
    private static void breakDropsWhatItCan() {
        brokenCpuDropsWhatTheNetworkRefuses();
        brokenCpuReturnsToTheNetworkFirst();
        brokenBeforeRestoreDropsTheSavedItems();
        brokenCpuStashesWhatCannotDrop();
    }

    /** A world whose CPU holds drawn inputs and pushes nothing; returns the amount of its leaf held. */
    private static BigInteger drawn(UnifiedJobFixture.World world) {
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        world.refusePushes = true;
        UnifiedTicker.tick(1);
        BigInteger held = world.slot.job().cpuInventory().getBig(KeyIndex.GLOBAL.id(world.leaf));
        check(held.signum() > 0, "inputs drawn into the CPU");
        return held;
    }

    /** Drops everything asked into {@code dropped}. */
    private static BreakDrops all(Map<AEKey, Long> dropped) {
        return (key, amount) -> {
            dropped.merge(key, amount, Long::sum);
            return amount;
        };
    }

    private static void brokenCpuDropsWhatTheNetworkRefuses() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger held = drawn(world);
        world.acceptPerCall = 0;
        Map<AEKey, Long> dropped = new HashMap<>();
        UnifiedJobs.onClusterBroken(world.cpu, all(dropped));
        check(!world.slot.busy() && world.slot.job() == null, "a broken CPU is free at once");
        check(dropped.getOrDefault(world.leaf, 0L) == held.longValueExact(),
                "what the network refused drops into the world: " + dropped);
        check(ReturnStores.pending(world.leaf).signum() == 0, "and nothing waits in the return store");
        ReturnStores.detach();
    }

    private static void brokenCpuReturnsToTheNetworkFirst() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger held = drawn(world);
        BigInteger stock = world.stock(world.leaf);
        Map<AEKey, Long> dropped = new HashMap<>();
        UnifiedJobs.onClusterBroken(world.cpu, all(dropped));
        check(world.stock(world.leaf).equals(stock.add(held)) && dropped.isEmpty(),
                "a network with room takes everything back; nothing drops");
        ReturnStores.detach();
    }

    private static void brokenBeforeRestoreDropsTheSavedItems() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger held = drawn(world);
        CompoundTag data = new CompoundTag();
        world.slot.write(data, new UnifiedJobFixture.Codecs(world));
        world.slot.read(data);
        world.offline = true;
        check(world.slot.busy() && world.slot.job() == null, "the CPU holds a saved, unrestored job");
        check(!UnifiedJobs.cancel(world.cpu) && world.slot.busy(), "a cancel leaves a saved job saved");
        world.acceptPerCall = 0;
        Map<AEKey, Long> dropped = new HashMap<>();
        UnifiedJobs.onClusterBroken(world.cpu, all(dropped));
        check(!world.slot.busy(), "a broken CPU leaves no saved job behind");
        check(dropped.getOrDefault(world.leaf, 0L) == held.longValueExact(),
                "the saved job's held items drop into the world: " + dropped);
        check(ReturnStores.pending(world.leaf).signum() == 0, "and nothing waits in the return store");
        ReturnStores.detach();
    }

    /**
     * Regression of the review of #262: AE2 drops at most about a thousand stacks of an item and no
     * fluid; ACO drops what AE2 drops and moves the rest (also beyond a long) to the return store.
     */
    private static void brokenCpuStashesWhatCannotDrop() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger held = drawn(world);
        BigInteger huge = BigInteger.TEN.pow(30);
        world.slot.job().cpuInventory().addBig(KeyIndex.GLOBAL.id(world.bucket), BigInteger.valueOf(7));
        world.slot.job().cpuInventory().addBig(KeyIndex.GLOBAL.id(world.subA), huge);
        world.acceptPerCall = 0;
        long limit = 5;
        Map<AEKey, Long> dropped = new HashMap<>();
        UnifiedJobs.onClusterBroken(world.cpu, (key, amount) -> {
            long taken = key == world.bucket ? 0 : key == world.leaf ? Math.min(amount, limit) : amount;
            dropped.merge(key, taken, Long::sum);
            return taken;
        });
        check(!world.slot.busy(), "a broken CPU is free at once");
        check(dropped.get(world.leaf) == limit && ReturnStores.pending(world.leaf).equals(held.subtract(
                BigInteger.valueOf(limit))), "an item beyond the drop limit waits in the return store");
        check(ReturnStores.pending(world.bucket).intValue() == 7, "a key that cannot drop waits in full");
        check(BreakDrops.dropped(world.bucket, 7, List.of(ItemStack.EMPTY, ItemStack.EMPTY)) == 0,
                "a non-item key's drop stacks count for nothing: all of it goes to the return store");
        check(ReturnStores.pending(world.subA).equals(huge.subtract(BigInteger.valueOf(Long.MAX_VALUE)))
                && dropped.get(world.subA) == Long.MAX_VALUE, "beyond a long: a long drops, the rest waits");
        ReturnStores.detach();
    }

    /**
     * Regression of the review of #262, on AE2's chunk unload path ({@code AENetworkBlockEntity
     * .onChunkUnloaded} of the CPU's blocks, which the block entity mixins hand to
     * {@link UnifiedJobs#onChunkUnloaded}; the chunk was saved just before): a non-core block changes
     * nothing; the core drops the job from the grid's runtime, the waiting mask and the ticker without
     * returning or stashing anything. Awaited keys entering the network meanwhile are not taken, a late
     * {@code breakCluster} of the stale CPU finds nothing, and the CPU re-formed from the saved chunk
     * resumes and finishes with exactly the plan's items: nothing duplicated, nothing lost, nothing left
     * registered.
     */
    private static void unloadDetachesAndReloadResumes() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        UnifiedTicker.tick(1);
        UnifiedJob job = world.slot.job();
        int mid = KeyIndex.GLOBAL.id(world.mid);
        int top = KeyIndex.GLOBAL.id(world.top);
        check(world.pushes > 0 && !world.machine.isEmpty() && WaitingBitMask.refCount(mid) > 0,
                "pushed; the machine still holds the outputs");
        UnifiedJobs.onChunkUnloaded(world.cpu, false);
        check(world.slot.job() == job && world.runtime.jobs().size() == 1 && UnifiedTicker.isRegistered(world.cpu),
                "a non-core block's unload changes nothing");
        CompoundTag chunk = new CompoundTag();
        world.slot.write(chunk, new UnifiedJobFixture.Codecs(world));
        UnifiedJobs.onChunkUnloaded(world.cpu, true);
        check(world.slot.job() == null && !world.slot.busy() && world.runtime.jobs().size() == 0,
                "the core's unload drops the job from the grid");
        check(WaitingBitMask.refCount(mid) == 0 && WaitingBitMask.refCount(top) == 0
                && !UnifiedTicker.isRegistered(world.cpu), "no wait and no ticker entry left");
        BigInteger leaf = world.stock(world.leaf);
        world.insert(world.mid, 4, Actionable.MODULATE);
        world.insert(world.top, 2, Actionable.MODULATE);
        check(world.stock(world.mid).intValue() == 4 && world.stock(world.top).intValue() == 2,
                "awaited keys entering the network while unloaded are not taken");
        int pushes = world.pushes;
        UnifiedTicker.tick(2);
        Map<AEKey, Long> dropped = new HashMap<>();
        UnifiedJobs.onClusterBroken(world.cpu, all(dropped));
        check(world.pushes == pushes && dropped.isEmpty() && world.stock(world.leaf).equals(leaf)
                && ReturnStores.pending(world.leaf).signum() == 0,
                "the unloaded CPU neither runs nor returns, drops or stashes anything");
        ClusterJobs reloaded = ClusterJobs.cpu();
        UnifiedHost reformed = world.reformed(reloaded);
        check(reloaded.read(chunk), "the re-formed CPU reads the saved chunk");
        UnifiedTicker.register(reformed);
        // The load tick ends before the machine delivers: AE2 too lists a re-formed CPU for inserts only at
        // the end of a tick (CraftingService.onServerEndTick -> updateCPUClusters).
        UnifiedTicker.tick(3);
        check(reloaded.job() != null && world.runtime.jobs().size() == 1 && WaitingBitMask.refCount(mid) > 0,
                "the re-formed CPU restores the job and its waits");
        for (int tick = 4; tick <= 500 && reloaded.busy(); tick++) {
            world.deliver();
            UnifiedTicker.tick(tick);
        }
        world.deliver();
        check(!reloaded.busy() && world.runtime.jobs().size() == 0 && !UnifiedTicker.isRegistered(reformed),
                "the reloaded job resumes and ends");
        check(world.stock(world.top).intValue() == 12 && world.stock(world.mid).intValue() == 4,
                "10 top crafted; the 2 top and 4 mid inserted while unloaded are untouched");
        check(world.stock(world.leaf).intValue() == 940 && world.stock(world.bucket).intValue() == 60
                && world.pushes == 30, "exactly the plan's items used: nothing duplicated or lost");
        check(WaitingBitMask.refCount(mid) == 0 && WaitingBitMask.refCount(top) == 0
                && ReturnStores.pending(world.leaf).signum() == 0, "no wait or return left behind");
        ReturnStores.detach();
    }

    /**
     * A CPU on no grid (its cable cut) parks its job: out of the grid's runtime and the waiting mask, so
     * awaited keys entering the old grid pass by as with AE2; back on the grid it runs on.
     */
    private static void gridlessCpuParksItsJob() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
        UnifiedTicker.tick(1);
        int mid = KeyIndex.GLOBAL.id(world.mid);
        world.gridless = true;
        UnifiedTicker.tick(2);
        check(world.slot.job() != null && world.runtime.jobs().size() == 0 && WaitingBitMask.refCount(mid) == 0
                && UnifiedTicker.isRegistered(world.cpu), "the job is parked off the grid");
        world.insert(world.mid, 4, Actionable.MODULATE);
        check(world.stock(world.mid).intValue() == 4, "an awaited key passes a parked job");
        world.gridless = false;
        UnifiedTicker.tick(3);
        check(world.runtime.jobs().size() == 1 && WaitingBitMask.refCount(mid) > 0, "back on the grid, it waits again");
        world.tickUntilIdle(500);
        check(!world.slot.busy() && world.runtime.jobs().size() == 0 && WaitingBitMask.refCount(mid) == 0,
                "back on the grid it runs to its end");
        check(world.stock(world.top).intValue() == 10 && world.stock(world.mid).intValue() == 4
                && world.stock(world.leaf).intValue() == 940, "exactly the plan's items used");
    }

    /**
     * Regression of the review of #262 on the real ledger: a v3 job's task waits on the one input it
     * lacks. Another key changes in the network every tick (a storage bus row and an infinity cell row,
     * which move the grid's version each tick) and the task is not looked at again (no draw); the tick
     * the missing key enters the network it wakes and pushes. A task waiting on a key whose infinity row
     * is saturated wakes when the row grows, though the published amount stays {@code Long.MAX_VALUE}.
     */
    private static void waitsOnlyForItsMissingKey() throws ReflectiveOperationException {
        LedgerWorld world = new LedgerWorld();
        LedgerWorld.Infinity cell = new LedgerWorld.Infinity(new LedgerWorld.Registry());
        LedgerWorld.Bus bus = new LedgerWorld.Bus();
        AEKey have = new FixtureSupport.Key("have262");
        AEKey wanted = new FixtureSupport.Key("wanted262");
        AEKey noise = new FixtureSupport.Key("noise262");
        AEKey out = new FixtureSupport.Key("out262");
        world.network.mount(0, cell);
        world.network.mount(5, bus);
        bus.rows.put(noise, 1);
        world.step();
        int wantedId = KeyIndex.GLOBAL.id(wanted);
        com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern pattern = new com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern(
                262, com.syaru.ae2craftingoptimizer.v3.exec.FlatSide.of(new int[] {KeyIndex.GLOBAL.id(have), wantedId},
                        new long[] {1, 1}),
                com.syaru.ae2craftingoptimizer.v3.exec.FlatSide.of(new int[] {KeyIndex.GLOBAL.id(out)}, new long[] {1}),
                com.syaru.ae2craftingoptimizer.v3.exec.DispatchLane.FAST_BATCH);
        BigInteger ten = BigInteger.TEN;
        UnifiedJob job = new UnifiedJob(java.util.UUID.randomUUID(), 0,
                new com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder(KeyIndex.GLOBAL.id(out), ten)
                        .addExtracted(KeyIndex.GLOBAL.id(have), ten).addTask(262, ten).build(ten, false), 0);
        LedgerSink sink = new LedgerSink(world, cell, wanted, job);
        sink.flat = pattern;
        com.syaru.ae2craftingoptimizer.v3.exec.BatchExecutor executor =
                new com.syaru.ae2craftingoptimizer.v3.exec.BatchExecutor(sink);
        com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask mask = new com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask();
        executor.executeTick(job, 64, sink, mask);
        check(sink.draws == 1 && sink.pushed == 0 && job.tasks().get(0).blockerKeyId() == wantedId,
                "the task waits on the key it lacks");
        long grid = world.ledger.version();
        for (int tick = 0; tick < 50; tick++) {
            bus.rows.put(noise, tick + 2);
            cell.insert(out, 1, Actionable.MODULATE, null);
            world.step();
            executor.executeTick(job, 64, sink, mask);
        }
        check(world.ledger.version() != grid, "the grid's version moved with the other keys");
        check(sink.draws == 1 && sink.pushed == 0, "50 ticks of other keys never re-evaluate it: " + sink.draws);
        cell.insert(wanted, 4, Actionable.MODULATE, null);
        world.step();
        executor.executeTick(job, 64, sink, mask);
        check(sink.pushed == 4 && job.tasks().get(0).blockerKeyId() == wantedId,
                "the tick the missing key arrives it wakes, pushes what came and waits again");
        // The next update publishes the job's own draw of the key: that key changed, one look.
        world.step();
        executor.executeTick(job, 64, sink, mask);
        int draws = sink.draws;
        for (int tick = 0; tick < 20; tick++) {
            bus.rows.put(noise, 100 + tick);
            world.step();
            executor.executeTick(job, 64, sink, mask);
        }
        check(sink.draws == draws && sink.pushed == 4, "and sleeps through other keys again");
        saturatedBlockerWakes(world, cell);
    }

    private static void saturatedBlockerWakes(LedgerWorld world, LedgerWorld.Infinity cell)
            throws ReflectiveOperationException {
        AEKey saturated = new FixtureSupport.Key("saturated262");
        int id = KeyIndex.GLOBAL.id(saturated);
        cell.insertBig(saturated, LedgerWorld.LONG_MAX.add(BigInteger.valueOf(1000)));
        world.step();
        world.step();
        com.syaru.ae2craftingoptimizer.v3.job.TaskState waiting =
                new com.syaru.ae2craftingoptimizer.v3.job.TaskState(0, BigInteger.TEN);
        waiting.markBlockedOn(id, 7, world.ledger.keyVersion(id));
        cell.insert(new FixtureSupport.Key("other262"), 5, Actionable.MODULATE, null);
        world.step();
        check(waiting.isBlockedAt(7, world.ledger.keyVersion(id)), "another key leaves it asleep");
        cell.insertBig(saturated, BigInteger.valueOf(5000));
        world.step();
        check(world.host.stacks.get(saturated) == Long.MAX_VALUE, "still published as Long.MAX_VALUE");
        check(!waiting.isBlockedAt(7, world.ledger.keyVersion(id)), "the saturated row grew: it wakes");
    }

    /**
     * A v3 job's sink on a {@link LedgerWorld}: the network versions are the real ledger's, a draw takes
     * the missing key from the infinity cell, a fast push always goes through.
     */
    private static final class LedgerSink implements com.syaru.ae2craftingoptimizer.v3.exec.BatchSink,
            com.syaru.ae2craftingoptimizer.v3.plan.PatternCatalog {
        private final LedgerWorld world;
        private final LedgerWorld.Infinity cell;
        private final AEKey wanted;
        private final UnifiedJob job;
        com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern flat;
        int draws;
        long pushed;

        LedgerSink(LedgerWorld world, LedgerWorld.Infinity cell, AEKey wanted, UnifiedJob job) {
            this.world = world;
            this.cell = cell;
            this.wanted = wanted;
            this.job = job;
        }

        @Override
        public com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern patternById(int patternId) {
            return patternId == 262 ? flat : null;
        }

        @Override
        public List<com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern> patternsProducing(int keyId) {
            return List.of();
        }

        @Override
        public long networkVersion() {
            return world.ledger.version();
        }

        @Override
        public long networkKeyVersion(int keyId) {
            return world.ledger.keyVersion(keyId);
        }

        @Override
        public boolean drawInputs(com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern flat, long executions) {
            draws++;
            long got = cell.extract(wanted, executions, Actionable.MODULATE, null);
            job.cpuInventory().addLong(KeyIndex.GLOBAL.id(wanted), got);
            return got > 0;
        }

        @Override
        public List<com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding> providersFor(int patternId) {
            return List.of(new com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding(0, 1, true, false));
        }

        @Override
        public long queryFastCapacity(com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding binding,
                com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern flat, long maxBatch) {
            return maxBatch;
        }

        @Override
        public boolean pushFastBatch(com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding binding,
                com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern flat, long batchCount) {
            pushed += batchCount;
            return true;
        }

        @Override
        public boolean slowInputsReady(com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern flat) {
            return true;
        }

        @Override
        public boolean pushSlowSingle(com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding binding,
                com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern flat) {
            return false;
        }

        @Override
        public long boundByEnergy(com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern flat, long maxBatch) {
            return maxBatch;
        }

        @Override
        public void consumeEnergy(com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern flat, long executedCount) {
            // no energy in this world
        }
    }
}
