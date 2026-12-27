package com.syaru.ae2craftingoptimizer.runtime;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.google.common.collect.HashBiMap;
import com.google.gson.internal.UnsafeAllocator;
import com.gregtechceu.gtceu.config.ConfigHolder;
import com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine;
import com.syaru.ae2craftingoptimizer.runtime.bulk.RepeatPort;
import com.syaru.ae2craftingoptimizer.runtime.bulk.Repeats;
import com.syaru.ae2craftingoptimizer.unified.exec.AdvPushProbe;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.material.Fluids;

/**
 * GTCEu's own ME pattern buffer and internal slots, pushed as ACO's CPU pushes: many copies in one push leave what as many
 * pushes leave, entry by entry in the same order (the lines of the runs with ACO and without are compared, {@code
 * LiveFixture}); three billion take no time; none is lost past a long; and a buffer whose own push does more than hand on
 * keeps a push per copy.
 */
public final class LiveBuffer {
    static {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
    }

    private static final AEKey IRON = AEItemKey.of(Items.IRON_INGOT);
    private static final AEKey GOLD = AEItemKey.of(Items.GOLD_INGOT);
    private static final AEKey WATER = AEFluidKey.of(Fluids.WATER);
    private static final AEKey LAVA = AEFluidKey.of(Fluids.LAVA);
    private static final List<AEKey> KEYS = List.of(IRON, GOLD, WATER, LAVA);
    private static final long LOTS = 3_000_000_000L;

    private LiveBuffer() {
    }

    public static void main(String[] args) throws Exception {
        LiveSplit.fluids();
        ConfigHolder.INSTANCE = ConfigHolder.INSTANCE == null ? new ConfigHolder() : ConfigHolder.INSTANCE;
        for (int seed = 0; seed < 400; seed++) {
            random(new Random(seed), seed);
        }
        if (Arrays.asList(args).contains("aco")) {
            lots();
            full();
            refuses();
            addOns();
            within();
            throwing();
        }
    }

    /** A few copies, over whatever is in the slot. */
    private static void random(Random random, int number) throws Exception {
        LiveSplit.Recipe recipe = recipe(random);
        Buffer buffer = buffer(random.nextBoolean() ? Buffer.class : HandsOn.class, recipe);
        Buffer twin = buffer(buffer.getClass(), recipe);
        long before = random.nextInt(4);
        long copies = 1L + random.nextInt(200);
        for (long i = 0; i < before; i++) {
            check(buffer.pushPattern(recipe, recipe.counters()), "a push by anyone else");
        }
        long[] result = push(buffer, recipe, copies);
        for (long i = 0; i < before + copies; i++) {
            check(twin.pushPattern(recipe, recipe.counters()), "one copy");
        }
        check(holds(buffer).equals(holds(twin)), "in the slot's own order too: " + holds(buffer) + "as " + holds(twin));
        // The slot's order is by the fluids' identity: another in each run.
        String[] entries = holds(buffer).split(", ");
        Arrays.sort(entries);
        System.out.println("LIVE case " + number + ": " + before + " then " + Arrays.toString(result) + ": " + List.of(entries));
    }

    private static LiveSplit.Recipe recipe(Random random) {
        GenericStack[] inputs = new GenericStack[1 + random.nextInt(5)];
        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = new GenericStack(KEYS.get(random.nextInt(4)), 1L + random.nextInt(2_000));
        }
        return new LiveSplit.Recipe(inputs);
    }

    private static LiveSplit.Recipe steel() {
        return new LiveSplit.Recipe(new GenericStack(IRON, 3), new GenericStack(WATER, 1_000), new GenericStack(IRON, 2));
    }

    private static void lots() throws Exception {
        LiveSplit.Recipe recipe = steel();
        Buffer buffer = buffer(Buffer.class, recipe);
        check("REPEAT".equals(AdvPushProbe.port(buffer, recipe)), "GTCEu's buffer: " + AdvPushProbe.port(buffer, recipe));
        long start = System.nanoTime();
        long[] result = push(buffer, recipe, LOTS);
        long millis = (System.nanoTime() - start) / 1_000_000L;
        check(Arrays.equals(result, new long[] {LOTS, 0L, 0L}), "all of them: " + Arrays.toString(result));
        check(buffer.held(IRON) == 5 * LOTS && buffer.held(WATER) == 1_000 * LOTS, "exactly: " + holds(buffer));
        check(buffer.told == 1 && millis < 1_000L, "told once, in " + millis + " ms");
        check(buffer.pushPattern(recipe, recipe.counters()) && buffer.held(IRON) == 5 * LOTS + 5, "one more is one more");
    }

    /** No amount goes past a long: what does not fit stays with the CPU, and the slot as it is. */
    private static void full() throws Exception {
        LiveSplit.Recipe recipe = steel();
        Buffer buffer = buffer(Buffer.class, recipe);
        buffer.put(IRON, Long.MAX_VALUE - 1_000L);
        check(Arrays.equals(push(buffer, recipe, 500L), new long[] {200L, 300L * 5L, 300L * 1_000L}), "200 fit");
        check(buffer.held(IRON) == Long.MAX_VALUE && buffer.held(WATER) == 200_000L, "up to the last: " + holds(buffer));
        int told = buffer.told;
        check(Arrays.equals(push(buffer, recipe, 500L), new long[] {0L, 2_500L, 500_000L}), "no more fit");
        check(buffer.held(IRON) == Long.MAX_VALUE && buffer.held(WATER) == 200_000L && buffer.told == told, "as it was");
    }

    private static void refuses() throws Exception {
        LiveSplit.Recipe recipe = steel();
        Buffer buffer = buffer(Buffer.class, recipe);
        buffer.active = false;
        check(push(buffer, recipe, LOTS)[0] == 0L && holds(buffer).isEmpty(), "off the network");
        buffer.active = true;
        LiveSplit.Recipe other = new LiveSplit.Recipe(new GenericStack(GOLD, 1));
        check(push(buffer, other, LOTS)[0] == 0L && holds(buffer).isEmpty(), "not its pattern");
    }

    private static void addOns() throws Exception {
        LiveSplit.Recipe recipe = steel();
        Buffer hands = buffer(HandsOn.class, recipe);
        check("REPEAT".equals(AdvPushProbe.port(hands, recipe)), "an add-on's push that only hands on");
        check(push(hands, recipe, LOTS)[0] == LOTS && hands.held(IRON) == 5 * LOTS, "takes them at once");
        Buffer counts = buffer(Counts.class, recipe);
        check("AE2".equals(AdvPushProbe.port(counts, recipe)), "one that counts its pushes is pushed per copy");
        check(push(counts, recipe, 70L)[0] == 70L && ((Counts) counts).pushes == 70 && counts.told == 70, "70 pushes");
        Buffer limits = buffer(Limits.class, recipe);
        check("AE2".equals(AdvPushProbe.port(limits, recipe)), "one that is busy at times is pushed per copy");
        // Whatever hands the push elsewhere took the one copy it was given; the others follow one by one.
        Elsewhere keeps = new Elsewhere();
        check(push(keeps, recipe, 9L)[0] == 9L && keeps.kept == 9, "9 kept: " + keeps.kept);
    }

    /** The buffer tells of its change, and what it tells pushes into another buffer: that push is for one copy. */
    private static void within() throws Exception {
        LiveSplit.Recipe recipe = steel();
        Buffer outer = buffer(Buffer.class, recipe);
        Buffer inner = buffer(Buffer.class, recipe);
        outer.slot.setOnContentsChanged(() -> check(inner.pushPattern(recipe, recipe.counters()), "taken"));
        check(push(outer, recipe, LOTS)[0] == LOTS && outer.held(IRON) == 5 * LOTS, "the outer push");
        check(inner.held(IRON) == 5L && inner.held(WATER) == 1_000L, "one copy: " + holds(inner));
    }

    private static void throwing() throws Exception {
        LiveSplit.Recipe recipe = steel();
        Buffer buffer = buffer(Buffer.class, recipe);
        buffer.slot.setOnContentsChanged(() -> {
            throw new IllegalStateException("a machine that breaks");
        });
        try {
            Repeats.push(buffer, recipe, recipe.counters(), 40L);
            throw new AssertionError("goes on");
        } catch (IllegalStateException expected) {
            check(Repeats.stranded() == 40L && buffer.held(IRON) == 200L, "all 40 are in the buffer");
        }
        buffer.slot.setOnContentsChanged(() -> { });
        check(buffer.pushPattern(recipe, recipe.counters()) && buffer.held(IRON) == 205L, "the next push is for one");
        buffer.broken = true;
        try {
            Repeats.push(buffer, recipe, recipe.counters(), 40L);
            throw new AssertionError("goes on");
        } catch (IllegalStateException expected) {
            check(Repeats.stranded() == 1L && buffer.held(IRON) == 205L, "one copy, as any push that throws");
        }
    }

    /** ACO's push of {@code copies}: those taken, then what is left with the CPU of each key. */
    private static long[] push(ICraftingProvider buffer, LiveSplit.Recipe recipe, long copies) {
        Map<AEKey, Long> inputs = new LinkedHashMap<>();
        for (GenericStack input : recipe.inputs()) {
            inputs.merge(input.what(), input.amount(), Long::sum);
        }
        return AdvPushProbe.push(buffer, recipe, new ArrayList<>(inputs.keySet()),
                inputs.values().stream().mapToLong(Long::longValue).toArray(), copies);
    }

    private static Buffer buffer(Class<? extends Buffer> type, IPatternDetails details) throws Exception {
        Buffer buffer = UnsafeAllocator.INSTANCE.newInstance(type);
        buffer.active = true;
        buffer.slot = buffer.new InternalSlot();
        buffer.slot.setOnContentsChanged(() -> buffer.told++);
        HashBiMap<IPatternDetails, MEPatternBufferPartMachine.InternalSlot> slots = HashBiMap.create();
        slots.put(details, buffer.slot);
        buffer.mine = slots;
        field(MEPatternBufferPartMachine.class, "detailsSlotMap").set(buffer, slots);
        return buffer;
    }

    /** The slot's entries in its own order. */
    private static String holds(Buffer buffer) throws Exception {
        StringBuilder holds = new StringBuilder();
        for (String name : List.of("itemInventory", "fluidInventory")) {
            for (Object entry : ((Object2LongMap<?>) field(MEPatternBufferPartMachine.InternalSlot.class, name).get(buffer.slot))
                    .object2LongEntrySet()) {
                holds.append(entry instanceof Object2LongMap.Entry<?> held ? name(held.getKey()) + held.getLongValue() + ", " : "");
            }
        }
        return holds.toString();
    }

    private static String name(Object stack) {
        return stack instanceof net.minecraft.world.item.ItemStack item ? AEItemKey.of(item) + " "
                : AEFluidKey.of((net.minecraftforge.fluids.FluidStack) stack) + " ";
    }

    private static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    /** GTCEu's buffer, formed and on a network without either. */
    private static class Buffer extends MEPatternBufferPartMachine {
        Map<IPatternDetails, MEPatternBufferPartMachine.InternalSlot> mine;
        MEPatternBufferPartMachine.InternalSlot slot;
        boolean active;
        boolean broken;
        int told;

        private Buffer() {
            super(null);
        }

        @Override
        public boolean isFormed() {
            return true;
        }

        @Override
        public IManagedGridNode getMainNode() {
            if (broken) {
                throw new IllegalStateException("a network that breaks");
            }
            return BigWorld.proxy(IManagedGridNode.class, (method, args) -> active);
        }

        private Object2LongMap<Object> inventory(AEKey key) throws Exception {
            @SuppressWarnings("unchecked")
            Object2LongMap<Object> inventory = (Object2LongMap<Object>) field(MEPatternBufferPartMachine.InternalSlot.class,
                    key instanceof AEItemKey ? "itemInventory" : "fluidInventory").get(slot);
            return inventory;
        }

        private static Object stack(AEKey key) {
            return key instanceof AEItemKey item ? item.toStack() : ((AEFluidKey) key).toStack(1);
        }

        long held(AEKey key) throws Exception {
            return inventory(key).getLong(stack(key));
        }

        void put(AEKey key, long amount) throws Exception {
            inventory(key).put(stack(key), amount);
        }
    }

    /** As GT Extra's: a map and a push of its own, into GTCEu's slots. */
    private static final class HandsOn extends Buffer {
        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            if (!getMainNode().isActive() || !mine.containsKey(details)) {
                return false;
            }
            MEPatternBufferPartMachine.InternalSlot into = mine.get(details);
            if (into != null) {
                into.pushPattern(details, inputs);
                return true;
            }
            return false;
        }
    }

    /** Says that one push may stand for many, and never adds them that way. */
    private static final class Elsewhere implements ICraftingProvider, RepeatPort {
        private int kept;

        @Override
        public boolean aco$repeats() {
            return true;
        }

        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            kept++;
            return true;
        }

        @Override
        public boolean isBusy() {
            return false;
        }

        @Override
        public List<IPatternDetails> getAvailablePatterns() {
            return List.of();
        }
    }

    /** A push that keeps count. */
    private static final class Counts extends Buffer {
        private int pushes;

        @Override
        public boolean pushPattern(IPatternDetails details, KeyCounter[] inputs) {
            pushes++;
            mine.get(details).pushPattern(details, inputs);
            return true;
        }
    }

    /** A buffer with an end. */
    private static final class Limits extends Buffer {
        @Override
        public boolean isBusy() {
            return told > 5;
        }
    }
}