package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.google.gson.internal.UnsafeAllocator;
import com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine;
import com.gregtechceu.gtceu.utils.ItemStackHashStrategy;
import com.syaru.ae2craftingoptimizer.api.CopyBatchPort;
import com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin;
import com.syaru.ae2craftingoptimizer.compat.GtBufferAccess;
import com.syaru.ae2craftingoptimizer.compat.GtBufferBatch;
import com.syaru.ae2craftingoptimizer.compat.GtBufferHost;
import com.syaru.ae2craftingoptimizer.compat.GtBufferProbe;
import com.syaru.ae2craftingoptimizer.compat.GtSlotAccess;
import com.syaru.ae2craftingoptimizer.unified.JobSink;
import com.syaru.ae2craftingoptimizer.unified.PatternIds;
import com.syaru.ae2craftingoptimizer.unified.SlowLaneProbe;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.exec.FlatPattern;
import com.syaru.ae2craftingoptimizer.v3.exec.ProviderBinding;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
import com.syaru.ae2craftingoptimizer.v3.plan.UnifiedPlanBuilder;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidStack;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * GTCEu 7.5.3's ME pattern buffer takes a batch of copies in one call ({@code CopyBatchPort},
 * {@code GtBufferBatch}), on its real internal slots (GTCEu's own maps and hash strategy).
 * <ol>
 *   <li>A batch of item and fluid inputs (a key in two slots included), of 1 and of hundreds of copies, leaves the
 *       slot as that many calls of the slot's own {@code pushPattern} with AE2's processing pattern do: the same
 *       entries, amounts and iteration order, the views dropped; it notifies once where they notify per copy.
 *       Near {@code Long.MAX_VALUE} the batch stops where an amount would pass it, every stored amount at most
 *       {@code Long.MAX_VALUE}, and the rest pushed one by one ends equal to the push per copy; with no room for
 *       one copy it changes nothing, so no entry is ever left at 0.</li>
 *   <li>Fallbacks: a subclass or a stand-in, a foreign mixin on the buffer or on its internal slot, not formed,
 *       busy, node inactive, a pattern not listed or not AE2's processing pattern, a missing slot, a key that is
 *       neither item nor fluid: nothing is batched and nothing changes. {@code PushStep} books a batch, pushes the
 *       rest per copy, strands exactly the keys a throwing batch began, and never asks a port that is not ready.</li>
 *   <li>Fingerprints match the production GTCEu jar and fail on a changed, absent or deobfuscated one; one line
 *       of the settings turns the batch off.</li>
 * </ol>
 */
public final class GtBufferBatchFixture {
    private static final String BATCH = "GtBufferBatchMixin";
    private static final String[] MIXINS = {BATCH, "GtBufferAccessor", "GtBufferSlotAccessor"};
    private static final String SLOT_CLASS =
            "com/gregtechceu/gtceu/integration/ae2/machine/MEPatternBufferPartMachine$InternalSlot.class";

    private GtBufferBatchFixture() {
    }

    public static void main(String[] args) throws IOException {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        Inputs mixed = Inputs.mixed();
        equivalence(mixed, 1L);
        equivalence(mixed, 300L);
        equivalence(mixed, 4_096L);
        clampNearMax(mixed);
        noRoom(mixed);
        gates();
        pushFallbacks(mixed);
        pushStep();
        fingerprints();
        toggles();
        System.out.println("GT buffer batch fixture passed (1/300/4096 copies equal the push per copy, one notice; "
                + "clamped below Long.MAX_VALUE, no zero entry; fallbacks; PushStep receipts; production fingerprints; "
                + "one-line switch)");
    }

    // ---- 1. Equivalence -------------------------------------------------------------------------------------

    private static void equivalence(Inputs inputs, long copies) {
        Slot vanilla = new Slot();
        Slot batched = new Slot();
        vanilla.views();
        batched.views();
        for (long i = 0; i < copies; i++) {
            vanilla.push(inputs);
        }
        Recorder progress = new Recorder();
        long taken = batch(batched, inputs, copies, progress);
        check(taken == copies, "the whole batch is taken: " + copies);
        check(progress.copies == copies && progress.keys == inputs.merged.size(), "progress ends on the last key");
        same(vanilla, batched, "batch of " + copies);
        check(vanilla.notified == copies && batched.notified == 1, "one notice for the batch, one per copy in AE2");
        check(vanilla.viewsDropped() && batched.viewsDropped(), "both drop the slot's views");
    }

    private static void clampNearMax(Inputs inputs) {
        long start = Long.MAX_VALUE - 1_000L;
        Slot vanilla = new Slot().storeItem(inputs.paper, start);
        Slot batched = new Slot().storeItem(inputs.paper, start);
        long copies = 500L;
        for (long i = 0; i < copies; i++) {
            vanilla.push(inputs);
        }
        long safe = batch(batched, inputs, copies, new Recorder());
        check(safe == 333L, "1,000 of room for 3 a copy: 333 copies, got " + safe);
        check(batched.item(inputs.paper) == Long.MAX_VALUE - 1L, "no stored amount passes Long.MAX_VALUE");
        check(batched.notified == 1, "the clamped batch notifies once");
        for (long i = safe; i < copies; i++) {
            batched.push(inputs);
        }
        same(vanilla, batched, "the rest per copy, past Long.MAX_VALUE as GTCEu does");
        check(batched.notified == 1 + (copies - safe), "one notice per copy of the rest");
        check(GtBufferProbe.headroom(-5L, 7L, 9L) == 9L && GtBufferProbe.headroom(Long.MAX_VALUE, 1L, 9L) == 0L,
                "a negative amount (already past the top) leaves all the room; a full one none");
    }

    private static void noRoom(Inputs inputs) {
        Slot batched = new Slot().storeItem(inputs.paper, Long.MAX_VALUE - 2L);
        Slot before = new Slot().storeItem(inputs.paper, Long.MAX_VALUE - 2L);
        Recorder progress = new Recorder();
        check(batch(batched, inputs, 64L, progress) == 0L, "no room for one copy: none taken");
        same(before, batched, "nothing changed");
        check(batched.items.size() == 1 && batched.fluids.isEmpty() && !batched.hasItem(inputs.iron),
                "the keys never stored are not entered, not even at 0");
        check(batched.notified == 0 && progress.copies == -1L, "no notice, nothing handed over");
        batched.push(inputs);
        before.push(inputs);
        same(before, batched, "the copy that follows goes on as GTCEu's own push");
    }

    // ---- 2. Fallbacks ---------------------------------------------------------------------------------------

    private static void gates() {
        if (com.gregtechceu.gtceu.config.ConfigHolder.INSTANCE == null) {
            // GTCEu's config, defaults only, for the buffer class to initialize without a mod loader.
            com.gregtechceu.gtceu.config.ConfigHolder.INSTANCE = new com.gregtechceu.gtceu.config.ConfigHolder();
        }
        MEPatternBufferPartMachine real = allocate(MEPatternBufferPartMachine.class);
        check(GtBufferProbe.exact(real), "GTCEu's own buffer class");
        check(!GtBufferProbe.exact(allocate(SubBuffer.class)), "a subclass keeps its push");
        check(GtBufferProbe.keeps(type -> false), "no foreign mixin: the batch is kept");
        check(!GtBufferProbe.keeps(type -> type == MEPatternBufferPartMachine.class), "a foreign mixin on the buffer");
        check(!GtBufferProbe.keeps(type -> type == MEPatternBufferPartMachine.InternalSlot.class),
                "a foreign mixin on its internal slot");
        AEProcessingPattern plain = Inputs.pattern(AEItemKey.of(Items.PAPER), 1);
        StandIn open = new StandIn(plain);
        check(GtBufferProbe.admits(open, plain), "formed, idle, active, listed, AE2's processing pattern");
        check(!com.syaru.ae2craftingoptimizer.compat.GtBufferPorts.ready(open, plain), "a stand-in is not the buffer");
        check(!GtBufferProbe.admits(open.formed(false), plain), "not formed");
        check(!GtBufferProbe.admits(new StandIn(plain).busy(true), plain), "busy");
        check(!GtBufferProbe.admits(new StandIn(plain).active(false), plain), "grid node inactive");
        AEProcessingPattern other = Inputs.pattern(AEItemKey.of(Items.BOOK), 1);
        check(!GtBufferProbe.admits(new StandIn(plain), other), "a pattern the buffer does not list");
        IPatternDetails foreign = foreignPattern();
        check(!GtBufferProbe.admits(new StandIn(foreign), foreign), "not AE2's processing pattern");
    }

    private static void pushFallbacks(Inputs inputs) {
        Slot slot = new Slot();
        check(new GtBufferBatch(new StandIn(inputs.pattern)).push(inputs.pattern, inputs.merged, 8L, new Recorder())
                == 0L, "a slot that is not GTCEu's internal slot");
        StandIn missing = new StandIn(Inputs.pattern(AEItemKey.of(Items.BOOK), 1));
        check(new GtBufferBatch(missing).push(inputs.pattern, inputs.merged, 8L, new Recorder()) == 0L,
                "the pattern has no slot");
        check(new GtBufferBatch(new Object()).push(inputs.pattern, inputs.merged, 8L, new Recorder()) == 0L,
                "a provider without the buffer's slots");
        CopyInputs odd = new CopyInputs();
        odd.add(AEItemKey.of(Items.PAPER), 1L);
        odd.add(new FixtureSupport.Key("odd", FixtureSupport.type("odd", 1)), 1L);
        check(batch(slot, odd, inputs.pattern, 8L) == 0L, "a key neither item nor fluid: nothing batched");
        check(slot.items.isEmpty() && slot.fluids.isEmpty() && slot.notified == 0, "and nothing stored or told");
    }

    /** PushStep: the batch is booked, the rest goes per copy, a throw strands the keys begun, a closed port is skipped. */
    private static void pushStep() {
        Job job = new Job("gt_batch_step", 6L);
        FakeBuffer partial = new FakeBuffer(true, 2L, -1);
        check(job.push(partial, 6L) == 6L, "2 copies batched, 4 per copy");
        check(partial.batches == 1 && partial.perCopy == 4, "one batch call, then AE2's push for the rest");
        check(job.held(0) == 0L && job.held(1) == 0L && job.awaited() == 6L, "every copy booked once");

        Job closed = new Job("gt_batch_closed", 3L);
        FakeBuffer notReady = new FakeBuffer(false, 3L, -1);
        check(closed.push(notReady, 3L) == 3L && notReady.batches == 0 && notReady.perCopy == 3,
                "a port that is not ready is never asked");

        Job failing = new Job("gt_batch_throw", 5L);
        FakeBuffer thrower = new FakeBuffer(true, 5L, 1);
        boolean threw = false;
        try {
            failing.push(thrower, 5L);
        } catch (IllegalStateException expected) {
            threw = true;
        }
        check(threw, "the batch throws through");
        check(failing.held(0) == 0L && failing.held(1) == 5L * 2L && failing.awaited() == 0L,
                "the first key it began stays out, the second comes back, nothing is awaited");
    }

    // ---- 3. Fingerprints and settings -----------------------------------------------------------------------

    private static void fingerprints() throws IOException {
        String jar = System.getProperty("aco.gtceuJar");
        check(jar != null, "the production GTCEu jar is given (aco.gtceuJar)");
        try (ZipFile zip = new ZipFile(jar)) {
            Function<String, InputStream> production = name -> open(zip, name);
            for (String mixin : MIXINS) {
                check(AcoCompatMixinPlugin.compatible(mixin, production), mixin + " matches GTCEu 7.5.3");
            }
            Function<String, InputStream> changed = name -> SLOT_CLASS.equals(name) ? altered(zip, name)
                    : open(zip, name);
            check(!AcoCompatMixinPlugin.compatible(BATCH, changed), "a changed internal slot turns it off");
            Function<String, InputStream> partial = name -> name.contains("NotifiableRecipeHandlerTrait") ? null
                    : open(zip, name);
            check(!AcoCompatMixinPlugin.compatible(BATCH, partial), "a missing listener class turns it off");
        }
        check(!AcoCompatMixinPlugin.compatible(BATCH, name -> null), "GTCEu absent: off");
        check(!AcoCompatMixinPlugin.compatible(BATCH, ClassLoader::getSystemResourceAsStream),
                "the deobfuscated jar differs: fingerprints are of the production jar");
    }

    private static void toggles() throws IOException {
        Path dir = Files.createTempDirectory("aco-gt-buffer");
        Path config = dir.resolve("compat.properties");
        Map<String, String> installed = Map.of("gtceu", "7.5.3");
        try {
            for (String mixin : MIXINS) {
                check(GtBufferProbe.disabled(config, installed, mixin).isEmpty(), mixin + " is on by default (auto)");
            }
            check("not installed".equals(GtBufferProbe.disabled(config, Map.of(), BATCH)), "no GTCEu: off");
            Files.writeString(config, BATCH + "=false\n");
            check("configuration".equals(GtBufferProbe.disabled(config, installed, BATCH)), "one line turns it off");
            check(GtBufferProbe.disabled(config, installed, "GtCapabilitiesMixin").isEmpty(),
                    "and only it: GTCEu's other features stay on");
            Files.writeString(config, "gtceu.buffer=false\n");
            for (String mixin : MIXINS) {
                check("configuration".equals(GtBufferProbe.disabled(config, installed, mixin)),
                        "the feature switch turns all of it off: " + mixin);
            }
            Files.writeString(config, "gtceu=false\n");
            check("configuration".equals(GtBufferProbe.disabled(config, installed, BATCH)), "the mod switch too");
        } finally {
            Files.deleteIfExists(config);
            Files.deleteIfExists(dir);
        }
    }

    // ---- Helpers --------------------------------------------------------------------------------------------

    private static long batch(Slot slot, Inputs inputs, long copies, Recorder progress) {
        return new GtBufferBatch(new StandIn(inputs.pattern, slot)).push(inputs.pattern, inputs.merged, copies, progress);
    }

    private static long batch(Slot slot, CopyInputs inputs, IPatternDetails pattern, long copies) {
        return new GtBufferBatch(new StandIn(pattern, slot)).push(pattern, inputs, copies, new Recorder());
    }

    /** Same entries, same amounts, same iteration order, no entry at 0. */
    private static void same(Slot expected, Slot actual, String what) {
        check(expected.items.size() == actual.items.size() && expected.fluids.size() == actual.fluids.size(),
                what + ": entry counts");
        ObjectIterator<Object2LongMap.Entry<ItemStack>> items = actual.items.object2LongEntrySet().iterator();
        for (Object2LongMap.Entry<ItemStack> entry : expected.items.object2LongEntrySet()) {
            Object2LongMap.Entry<ItemStack> other = items.next();
            check(ItemStackHashStrategy.comparingAllButCount().equals(entry.getKey(), other.getKey())
                    && entry.getLongValue() == other.getLongValue(), what + ": item " + entry.getKey());
        }
        ObjectIterator<Object2LongMap.Entry<FluidStack>> fluids = actual.fluids.object2LongEntrySet().iterator();
        for (Object2LongMap.Entry<FluidStack> entry : expected.fluids.object2LongEntrySet()) {
            Object2LongMap.Entry<FluidStack> other = fluids.next();
            check(entry.getKey().isFluidEqual(other.getKey()) && entry.getLongValue() == other.getLongValue(),
                    what + ": fluid " + entry.getKey().getFluid());
        }
        check(actual.noZero() && expected.noZero(), what + ": no entry at 0");
    }

    private static IPatternDetails foreignPattern() {
        return new BigWorld.Pattern("gt_foreign", new GenericStack[] {new GenericStack(AEItemKey.of(Items.BOOK), 1)},
                new BigWorld.Input[] {new BigWorld.Input(new GenericStack[] {
                    new GenericStack(AEItemKey.of(Items.PAPER), 1)}, 1, null, false)});
    }

    private static InputStream open(ZipFile zip, String name) {
        try {
            ZipEntry entry = zip.getEntry(name);
            return entry == null ? null : zip.getInputStream(entry);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The class with one more instruction in its slot's {@code add}. */
    private static InputStream altered(ZipFile zip, String name) {
        try (InputStream raw = open(zip, name)) {
            ClassNode node = new ClassNode();
            new ClassReader(raw).accept(node, 0);
            for (MethodNode method : node.methods) {
                if ("add".equals(method.name)) {
                    method.instructions.insert(new InsnNode(Opcodes.NOP));
                }
            }
            ClassWriter out = new ClassWriter(0);
            node.accept(out);
            return new java.io.ByteArrayInputStream(out.toByteArray());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void check(boolean condition, String message) {
        FixtureSupport.check(condition, message);
    }

    /** A pattern of paper (slots 0 and 2), iron and water, as AE2 hands it over: per-slot counters, merged copy. */
    private static final class Inputs {
        private final AEItemKey paper = AEItemKey.of(Items.PAPER);
        private final AEItemKey iron = AEItemKey.of(Items.IRON_INGOT);
        private final AEFluidKey water = AEFluidKey.of(Fluids.WATER);
        private final AEProcessingPattern pattern;
        private final KeyCounter[] perSlot;
        private final CopyInputs merged = new CopyInputs();

        private Inputs() {
            GenericStack[] sparse = {new GenericStack(paper, 1), new GenericStack(iron, 5),
                new GenericStack(paper, 2), new GenericStack(water, 250)};
            pattern = pattern(AEItemKey.of(Items.PAPER), 3);
            set(pattern, "sparseInputs", sparse);
            perSlot = new KeyCounter[] {counter(paper, 3), counter(iron, 5), counter(water, 250)};
            merged.add(paper, 3L);
            merged.add(iron, 5L);
            merged.add(water, 250L);
        }

        static Inputs mixed() {
            return new Inputs();
        }

        /** AE2's processing pattern with {@code condensed} inputs, for gates and push alike. */
        static AEProcessingPattern pattern(AEItemKey definition, int condensed) {
            AEProcessingPattern pattern = allocate(AEProcessingPattern.class);
            set(pattern, "definition", definition);
            set(pattern, "sparseInputs", new GenericStack[0]);
            Object inputs = java.lang.reflect.Array.newInstance(inputClass(), condensed);
            set(pattern, "inputs", inputs);
            return pattern;
        }

        private static Class<?> inputClass() {
            try {
                return Class.forName("appeng.crafting.pattern.AEProcessingPattern$Input");
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(e);
            }
        }

        private static KeyCounter counter(AEKey key, long amount) {
            KeyCounter counter = new KeyCounter();
            counter.add(key, amount);
            return counter;
        }
    }

    /** One real internal slot of GTCEu's buffer, its notices counted. */
    private static final class Slot implements GtSlotAccess {
        private final MEPatternBufferPartMachine.InternalSlot slot;
        private final Object2LongOpenCustomHashMap<ItemStack> items;
        private final Object2LongOpenHashMap<FluidStack> fluids;
        private int notified;

        Slot() {
            try {
                var constructor = MEPatternBufferPartMachine.InternalSlot.class
                        .getDeclaredConstructor(MEPatternBufferPartMachine.class);
                constructor.setAccessible(true);
                slot = constructor.newInstance((Object) null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            slot.setOnContentsChanged(() -> notified++);
            items = cast(get(slot, "itemInventory"));
            fluids = cast(get(slot, "fluidInventory"));
        }

        Slot storeItem(AEItemKey key, long amount) {
            items.put(key.toStack(), amount);
            return this;
        }

        long item(AEItemKey key) {
            return items.getLong(key.toStack());
        }

        boolean hasItem(AEItemKey key) {
            return items.containsKey(key.toStack());
        }

        void push(Inputs inputs) {
            slot.pushPattern(inputs.pattern, inputs.perSlot);
        }

        /** Builds the slot's cached views, as GTCEu's recipe side does. */
        void views() {
            slot.getItems();
            slot.getFluids();
        }

        boolean viewsDropped() {
            return get(slot, "itemStacks") == null && get(slot, "fluidStacks") == null;
        }

        boolean noZero() {
            return !items.values().contains(0L) && !fluids.values().contains(0L);
        }

        @Override
        public Object2LongOpenCustomHashMap<ItemStack> aco$gtItems() {
            return items;
        }

        @Override
        public Object2LongOpenHashMap<FluidStack> aco$gtFluids() {
            return fluids;
        }

        @Override
        public void aco$gtChanged() {
            slot.onContentsChanged();
        }
    }

    /** A buffer stand-in: its gates as flags, its patterns' slots. */
    private static final class StandIn implements GtBufferHost, GtBufferAccess {
        private final BiMap<IPatternDetails, Object> slots = HashBiMap.create();
        private boolean formed = true;
        private boolean busy;
        private boolean active = true;

        StandIn(IPatternDetails pattern) {
            slots.put(pattern, new Object());
        }

        StandIn(IPatternDetails pattern, Slot slot) {
            slots.put(pattern, slot);
        }

        StandIn formed(boolean value) {
            formed = value;
            return this;
        }

        StandIn busy(boolean value) {
            busy = value;
            return this;
        }

        StandIn active(boolean value) {
            active = value;
            return this;
        }

        @Override
        public boolean isFormed() {
            return formed;
        }

        @Override
        public IManagedGridNode getMainNode() {
            return BigWorld.proxy(IManagedGridNode.class, (m, a) -> {
                if ("isActive".equals(m.getName())) {
                    return active;
                }
                throw new AssertionError(m.getName());
            });
        }

        @Override
        public boolean isBusy() {
            return busy;
        }

        @Override
        public BiMap<IPatternDetails, ?> aco$gtSlots() {
            return slots;
        }
    }

    /** What a batch last reported handing over. */
    private static final class Recorder implements CopyBatchPort.Progress {
        private long copies = -1L;
        private int keys = -1;

        @Override
        public void handing(long handed, int begun) {
            copies = handed;
            keys = begun;
        }
    }

    /** A provider with a batch port: takes {@code batch} copies at once, or throws after {@code throwAfter} keys. */
    private static final class FakeBuffer implements ICraftingProvider, CopyBatchPort {
        private final boolean ready;
        private final long batch;
        private final int throwAfter;
        private int batches;
        private int perCopy;

        FakeBuffer(boolean ready, long batch, int throwAfter) {
            this.ready = ready;
            this.batch = batch;
            this.throwAfter = throwAfter;
        }

        @Override
        public boolean aco$batchReady(IPatternDetails details) {
            return ready;
        }

        @Override
        public long aco$batchPush(IPatternDetails details, CopyInputs inputs, long copies, Progress progress) {
            batches++;
            long taken = Math.min(batch, copies);
            if (throwAfter >= 0) {
                progress.handing(taken, throwAfter);
                throw new IllegalStateException("batch failed");
            }
            for (int i = 0; i < inputs.size(); i++) {
                progress.handing(taken, i + 1);
            }
            return taken;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of();
        }

        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            perCopy++;
            return true;
        }

        @Override
        public boolean isBusy() {
            return false;
        }
    }

    /** A job of {@code copies} copies of two inputs (1 and 2 a copy) to one output, holding every input. */
    private static final class Job {
        private final int[] in;
        private final int out;
        private final FlatPattern flat;
        private final int patternId;
        private final UnifiedJob job;

        Job(String name, long copies) {
            AEKey first = new BigWorld.Key(name + "_a", BigWorld.ITEMS, null, 0, 0);
            AEKey second = new BigWorld.Key(name + "_b", BigWorld.ITEMS, null, 0, 0);
            AEKey output = new BigWorld.Key(name + "_out", BigWorld.ITEMS, null, 0, 0);
            in = new int[] {KeyIndex.GLOBAL.idOf(first), KeyIndex.GLOBAL.idOf(second)};
            out = KeyIndex.GLOBAL.idOf(output);
            IPatternDetails pattern = new BigWorld.Pattern(name, new GenericStack[] {new GenericStack(output, 1)},
                    new BigWorld.Input[] {
                        new BigWorld.Input(new GenericStack[] {new GenericStack(first, 1)}, 1, null, false),
                        new BigWorld.Input(new GenericStack[] {new GenericStack(second, 1)}, 2, null, false)});
            patternId = PatternIds.id(pattern);
            flat = PatternIds.flat(patternId);
            job = new UnifiedJob(UUID.randomUUID(), 1, new UnifiedPlanBuilder(out, BigInteger.valueOf(copies))
                    .addTask(patternId, BigInteger.valueOf(copies)).build(BigInteger.ONE, false), 0L);
            job.cpuInventory().addLong(in[0], copies);
            job.cpuInventory().addLong(in[1], copies * 2L);
        }

        long push(ICraftingProvider provider, long copies) {
            IEnergyService energy = BigWorld.proxy(IEnergyService.class,
                    (m, a) -> a[1] == Actionable.MODULATE ? a[0] : a[0]);
            IGrid grid = BigWorld.proxy(IGrid.class, (m, a) -> switch (m.getName()) {
                case "getEnergyService" -> energy;
                case "getCraftingService", "getStorageService" -> null;
                default -> throw new AssertionError(m.getName());
            });
            JobSink sink = SlowLaneProbe.sink(job, grid, List.of(provider), new WaitingBitMask());
            ProviderBinding binding = sink.providersFor(patternId).get(0);
            check(sink.slowInputsCover(flat, copies) == copies, "every copy is covered");
            return sink.pushSlowBatch(binding, flat, copies);
        }

        long held(int input) {
            return job.cpuInventory().getLongClamped(in[input]);
        }

        long awaited() {
            return job.waitingFor().getLongClamped(out);
        }
    }

    /** A subclass of GTCEu's buffer, never constructed. */
    private static final class SubBuffer extends MEPatternBufferPartMachine {
        private SubBuffer() {
            super(null);
        }
    }

    private static Object get(Object owner, String name) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void set(Object owner, String name, Object value) {
        try {
            Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(owner, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> T allocate(Class<T> type) {
        try {
            return UnsafeAllocator.INSTANCE.newInstance(type);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static <T> T cast(Object value) {
        return (T) value;
    }
}
