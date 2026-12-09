package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.unified.JobCodec;
import com.syaru.ae2craftingoptimizer.unified.ReturnStores;
import com.syaru.ae2craftingoptimizer.unified.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.UnifiedSlot;
import com.syaru.ae2craftingoptimizer.unified.UnifiedSubmit;
import com.syaru.ae2craftingoptimizer.unified.UnifiedTicker;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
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
 *       a provider that took only part of a replay is refused for the rest of the tick.</li>
 *   <li>A tick that draws inputs and pushes nothing marks the CPU dirty.</li>
 *   <li>A broken CPU goes as AE2's: it returns what it holds and drops the rest into the world, also
 *       for a job still in saved state; a CPU whose chunk unloads only drops the live job (its saved
 *       state holds the items), so nothing is duplicated.</li>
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
        partialReplayRefusesTheProvider();
        UnifiedJobFixture.drawMarksTheCpuDirty();
        breakDropsUnloadDoesNotDuplicate();
        System.out.println("Audit #262 regression fixture passed (" + classes + " classes within " + MAX_FIELDS
                + " fields, no @Redirect/@Overwrite; saturated wake; sided remainder; dirty draw; break drops as AE2 vs unload)");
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
     * queues the rest on the sink's side and refuses the provider for the rest of the tick; a refused
     * provider's next replay is refused at once, without touching the target.
     */
    private static void partialReplayRefusesTheProvider() {
        CpuWorld world = new CpuWorld(true);
        CpuWorld.Provider provider = world.provider(1);
        provider.machine.capacity.put(X, 10L);
        FlatPattern pattern = FlatPatterns.build(world.pattern(new GenericStack[] {new GenericStack(Z, 1)},
                new CpuWorld.Input(new GenericStack(X, 1), 3, null)));
        AdapterSink sink = new AdapterSink(provider, provider.machine, provider.side, 7);
        CpuPushGuard guard = new CpuPushGuard();
        check(guard.allows(1), "a fresh tick allows the pass");
        check(guard.insertBatches(provider, sink, pattern, 3) == InsertOutcome.COMPLETE && !guard.isRejected(provider),
                "a whole replay leaves the provider open");
        check(guard.insertBatches(provider, sink, pattern, 2) == InsertOutcome.PARTIAL_QUEUED
                && provider.sendDirection == provider.side && provider.sendList.getLong(X) == 5,
                "a partial replay queues the remainder with the side");
        check(guard.isRejected(provider), "and refuses the provider for the rest of the tick");
        long held = provider.machine.contents.getLong(X);
        provider.sendList.clear();
        provider.sendDirection = null;
        check(guard.insertBatches(provider, sink, pattern, 1) == InsertOutcome.REFUSED
                && provider.machine.contents.getLong(X) == held && provider.sendList.isEmpty(),
                "a refused provider's next replay is refused without touching the target");
        check(guard.allows(2) && !guard.isRejected(provider), "the next tick forgets the refusal");
    }

    /**
     * {@code breakCluster} (the blocks are broken), as AE2's own CPU: the job is cancelled, held items
     * return to the network and what it refuses drops into the world; nothing goes to the return store
     * and the CPU is free. A job still in saved state (grid offline, never restored) is dropped the same
     * way. A chunk unload ({@code aco$cpuGone} at the next tick) only drops the live job: nothing is
     * returned, stashed or dropped, the CPU's saved state keeps the items.
     */
    private static void breakDropsUnloadDoesNotDuplicate() {
        brokenCpuDropsWhatTheNetworkRefuses();
        brokenCpuReturnsToTheNetworkFirst();
        brokenBeforeRestoreDropsTheSavedItems();
        unloadOnlyDropsTheLiveJob();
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

    private static void brokenCpuDropsWhatTheNetworkRefuses() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger held = drawn(world);
        world.acceptPerCall = 0;
        Map<AEKey, Long> dropped = new HashMap<>();
        UnifiedJobs.onClusterBroken(world.cpu, (key, amount) -> dropped.merge(key, amount, Long::sum));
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
        UnifiedJobs.onClusterBroken(world.cpu, (key, amount) -> dropped.merge(key, amount, Long::sum));
        check(world.stock(world.leaf).equals(stock.add(held)) && dropped.isEmpty(),
                "a network with room takes everything back; nothing drops");
        ReturnStores.detach();
    }

    private static void brokenBeforeRestoreDropsTheSavedItems() {
        UnifiedJobFixture.World world = new UnifiedJobFixture.World();
        BigInteger held = drawn(world);
        UnifiedJobFixture.Codecs codecs = new UnifiedJobFixture.Codecs(world);
        CompoundTag state = new CompoundTag();
        state.put("job", JobCodec.write(world.slot.job(), codecs));
        CompoundTag data = new CompoundTag();
        data.put(UnifiedSlot.TAG, state);
        world.slot.read(data);
        world.offline = true;
        check(world.slot.busy() && world.slot.job() == null, "the CPU holds a saved, unrestored job");
        check(!UnifiedJobs.cancel(world.cpu) && world.slot.busy(), "a cancel leaves a saved job saved");
        world.acceptPerCall = 0;
        Map<AEKey, Long> dropped = new HashMap<>();
        UnifiedJobs.onClusterBroken(world.cpu, (key, amount) -> dropped.merge(key, amount, Long::sum), codecs);
        check(!world.slot.busy(), "a broken CPU leaves no saved job behind");
        check(dropped.getOrDefault(world.leaf, 0L) == held.longValueExact(),
                "the saved job's held items drop into the world: " + dropped);
        check(ReturnStores.pending(world.leaf).signum() == 0, "and nothing waits in the return store");
        ReturnStores.detach();
    }

    private static void unloadOnlyDropsTheLiveJob() {
        UnifiedJobFixture.World unloaded = new UnifiedJobFixture.World();
        drawn(unloaded);
        BigInteger stock = unloaded.stock(unloaded.leaf);
        unloaded.gone = true;
        UnifiedTicker.tick(2);
        check(unloaded.slot.job() == null, "an unloaded CPU drops its live job");
        check(unloaded.stock(unloaded.leaf).equals(stock) && ReturnStores.pending(unloaded.leaf).signum() == 0,
                "nothing returned or stashed on unload: the saved state alone holds the items");
        ReturnStores.detach();
    }
}
