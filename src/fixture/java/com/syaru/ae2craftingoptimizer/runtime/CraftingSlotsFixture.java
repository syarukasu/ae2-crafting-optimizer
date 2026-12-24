package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.runtime.bulk.CraftingSlots;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.snapshot;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AECraftingPattern;
import com.google.gson.internal.UnsafeAllocator;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Runs the real AE2 fill method and the fast path on matching counters, without starting a server. */
public final class CraftingSlotsFixture {
    private CraftingSlotsFixture() {
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        AEItemKey stone = AEItemKey.of(Items.STONE);
        AEItemKey iron = AEItemKey.of(Items.IRON_INGOT);
        CompoundTag tag = new CompoundTag();
        tag.putString("fixture", "different variant");
        AEItemKey tagged = AEItemKey.of(Items.STONE, tag);
        com.syaru.ae2craftingoptimizer.unified.exec.MatrixRowsFixture.verify(stone, iron);
        com.syaru.ae2craftingoptimizer.unified.exec.MatrixRowsFixture.verify(stone, tagged);
        compare(stone, iron, tagged);
        refuse(stone, iron, tagged);
        orderAndThrow(stone, iron);
        System.out.println("Crafting slots fixture passed (1000 AE2 grids, tags, callbacks, fallback and exceptions)");
    }

    /** Populate just the decoded fields needed by the unmodified AE2 methods, avoiding a recipe manager and level. */
    static AECraftingPattern pattern(int[] layout, AEItemKey... types) throws Exception {
        var pattern = UnsafeAllocator.INSTANCE.newInstance(AECraftingPattern.class);
        var sparse = new GenericStack[9];
        Class<?> inputClass = Class.forName(AECraftingPattern.class.getName() + "$Input");
        Object inputs = Array.newInstance(inputClass, types.length);
        for (int i = 0; i < types.length; i++) {
            Object input = UnsafeAllocator.INSTANCE.newInstance(inputClass);
            set(input, "this$0", pattern);
            var preferred = new GenericStack(types[i], 1);
            set(input, "possibleInputs", new GenericStack[] {preferred});
            int copies = 0;
            for (int s = 0; s < layout.length; s++) {
                if (layout[s] == i) {
                    sparse[s] = preferred;
                    copies++;
                }
            }
            set(input, "multiplier", (long) copies);
            Array.set(inputs, i, input);
        }
        set(pattern, "sparseInputs", sparse);
        set(pattern, "sparseToCompressed", layout);
        set(pattern, "inputs", inputs);
        return pattern;
    }

    static void set(Object instance, String name, Object value) throws ReflectiveOperationException {
        var field = instance.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(instance, value);
    }

    private static KeyCounter counter(AEKey key, long amount) {
        var row = new KeyCounter();
        row.add(key, amount);
        return row;
    }

    private static void compare(AEItemKey stone, AEItemKey iron, AEItemKey tagged) throws Exception {
        var random = new Random(4317);
        for (int i = 0; i < 1000; i++) {
            int[] layout = {1, 0, -1, -1, -1, -1, -1, -1, -1};
            for (int c = 2; c < 9; c++) {
                layout[c] = random.nextInt(3) - 1;
            }
            AEItemKey actual = i % 2 == 0 ? tagged : stone;
            AECraftingPattern pattern = pattern(layout, actual, iron);
            long n = i % 3 == 0 ? Long.MAX_VALUE : 9;
            KeyCounter[] original = {counter(actual, n), counter(iron, 9)};
            KeyCounter[] fast = {counter(actual, n), counter(iron, 9)};
            List<String> expected = new ArrayList<>();
            List<String> got = new ArrayList<>();
            pattern.fillCraftingGrid(original, (slot, stack) -> expected.add(event(slot, stack, original, actual)));
            check(CraftingSlots.of(pattern, layout).fill(fast,
                    (slot, stack) -> got.add(event(slot, stack, fast, actual))), "fast fill");
            check(got.equals(expected), "AE2 order, tag and amount at each callback");
            check(same(original, fast), "same remaining amounts");
        }
    }

    private static String event(int slot, ItemStack stack, KeyCounter[] rows, AEItemKey key) {
        return slot + " " + stack.getItem() + " " + stack.getTag() + " " + stack.getCount() + " " + rows[0].get(key);
    }

    private static boolean same(KeyCounter[] a, KeyCounter[] b) {
        return snapshot(a[0]).equals(snapshot(b[0])) && snapshot(a[1]).equals(snapshot(b[1]));
    }

    private static void refuse(AEItemKey stone, AEItemKey iron, AEItemKey tagged) throws Exception {
        int[] layout = {0, -1, -1, 0, -1, -1, -1, 1, 1};
        AECraftingPattern pattern = pattern(layout, stone, iron);
        KeyCounter split = counter(iron, 2);
        split.add(stone, 1);
        KeyCounter variants = counter(stone, 2);
        variants.add(tagged, 1);
        AEKey other = new FixtureSupport.Key("other");
        for (KeyCounter second : List.of(split, new KeyCounter(), counter(iron, 1), counter(iron, 0),
                counter(iron, Long.MIN_VALUE), counter(other, 100))) {
            declined(pattern, layout, new KeyCounter[] {counter(stone, 2), second});
        }
        declined(pattern, layout, new KeyCounter[] {variants, counter(iron, 2)});
        declined(pattern, layout, new KeyCounter[] {counter(tagged, 2), counter(iron, 2)});
        AEItemKey tool = AEItemKey.of(Items.IRON_PICKAXE);
        declined(pattern(layout, tool, iron), layout, new KeyCounter[] {counter(tool, 2), counter(iron, 2)});
        KeyCounter aliased = counter(stone, 2);
        declined(pattern(layout, stone, stone), layout, new KeyCounter[] {aliased, aliased});
    }

    private static void declined(AECraftingPattern pattern, int[] layout, KeyCounter[] rows) {
        var before = List.of(snapshot(rows[0]), snapshot(rows[1]));
        check(!CraftingSlots.of(pattern, layout).fill(rows, (slot, stack) -> {
            throw new AssertionError("partial write before fallback");
        }), "decline unsupported row");
        check(before.equals(List.of(snapshot(rows[0]), snapshot(rows[1]))), "decline without consuming");
    }

    private static void orderAndThrow(AEItemKey stone, AEItemKey iron) throws Exception {
        int[] layout = {0, 1, -1, -1, -1, -1, -1, -1, -1};
        var pattern = pattern(layout, stone, iron);
        var decoded = CraftingSlots.of(pattern, layout);
        KeyCounter[] inputs = {counter(stone, 1), counter(iron, 1)};
        try {
            decoded.fill(inputs, (s, stack) -> {
                if (s == 1) {
                    throw new IllegalStateException("grid refused");
                }
                KeyCounter[] other = {counter(stone, 1), counter(iron, 1)};
                check(decoded.fill(other, (i, v) -> { }), "independent nested fill");
                check(other[0].get(stone) == 0 && other[1].get(iron) == 0, "nested fill consumed only its inputs");
            });
            throw new AssertionError("exception lost");
        } catch (IllegalStateException ex) {
            check("grid refused".equals(ex.getMessage()), "same exception");
        }
        check(inputs[0].get(stone) == 0 && inputs[1].get(iron) == 1, "only earlier slot consumed");
        inputs[0].add(stone, 1);
        check(decoded.fill(inputs, (i, value) -> { }), "next fill succeeds");
    }
}
