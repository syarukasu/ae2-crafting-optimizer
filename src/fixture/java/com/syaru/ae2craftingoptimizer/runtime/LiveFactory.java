package com.syaru.ae2craftingoptimizer.runtime;

import com.google.gson.internal.UnsafeAllocator;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.inventory.IInventorySlot;
import mekanism.api.recipes.SawmillRecipe;
import mekanism.common.CommonWorldTickHandler;
import mekanism.common.inventory.slot.FactoryInputInventorySlot;
import mekanism.common.inventory.slot.OutputInventorySlot;
import mekanism.common.recipe.impl.SawmillIRecipe;
import mekanism.common.tile.factory.TileEntityFactory;
import mekanism.common.tile.factory.TileEntitySawingFactory;
import net.example.addon.BigSlots;
import net.minecraft.DetectedVersion;
import net.minecraft.SharedConstants;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The auto-sort of Mekanism's own factory with slots a stack size mod enlarged. Without ACO Mekanism's sort loses items
 * where it cannot count them (the case is real); with ACO no item is lost, and the shares are Mekanism's. Where Mekanism
 * counts right, the sort is Mekanism's with ACO too.
 */
public final class LiveFactory {
    private static int needed = 1;

    private LiveFactory() {
    }

    /** Read once the registries are there. */
    private static final class Game {
        static final Item[] KINDS = {Items.IRON_INGOT, Items.STICK};
        static final SawmillRecipe RECIPE = make(SawmillIRecipe.class);
    }

    /** A factory whose every process takes anything, {@link #needed} items a recipe. */
    private static final class Saw extends TileEntitySawingFactory {
        private Saw() {
            super(null, null, null);
        }

        @Override
        public boolean isValidInputItem(ItemStack stack) {
            return true;
        }

        @Override
        protected SawmillRecipe getRecipeForInput(int process, ItemStack input, IInventorySlot output,
                IInventorySlot secondary, boolean updateCache) {
            return Game.RECIPE;
        }

        @Override
        protected int getNeededInput(SawmillRecipe recipe, ItemStack input) {
            return needed;
        }

        static TileEntityFactory.ProcessInfo[] processes(Saw saw, int count) {
            ProcessInfo[] infos = new ProcessInfo[count];
            for (int i = 0; i < count; i++) {
                OutputInventorySlot output = OutputInventorySlot.at(null, 0, 0);
                OutputInventorySlot secondary = OutputInventorySlot.at(null, 0, 0);
                infos[i] = new ProcessInfo(i, FactoryInputInventorySlot.create(saw, i, output, secondary, null, 0, 0), output,
                        secondary);
                saw.inputSlots.add(infos[i].inputSlot());
                saw.outputSlots.add(output);
                saw.outputSlots.add(secondary);
            }
            return infos;
        }
    }

    public static void main(String[] args) throws Exception {
        SharedConstants.setVersion(DetectedVersion.BUILT_IN);
        FixtureSupport.markBootstrapped();
        // The recipes come from the factory above, not from a process' cached one.
        CommonWorldTickHandler.flushTagAndRecipeCaches = true;
        boolean aco = Arrays.asList(args).contains("aco");
        long lost = one(9, 64, 1_000, 3, 9_000) + one(9, 300_000_000, 300_000_000, 1, 2_700_000_000L)
                + one(5, 64, 1_000, 2, 5_000) + one(256, 64, 1_000, 3, 200_000)
                + one(256, Integer.MAX_VALUE, Integer.MAX_VALUE, 1, 200L * Integer.MAX_VALUE) + one(9, Integer.MAX_VALUE, Integer.MAX_VALUE, 1, 9L * Integer.MAX_VALUE);
        check(aco == (lost == 0L), (aco ? "with ACO nothing is lost: " : "Mekanism alone loses what it cannot count: ") + lost);
        Random random = new Random(20_261_224L);
        for (int c = 0; c < 4_000; c++) {
            random(random, c, 3 + 2 * random.nextInt(4), aco);
        }
        // Factories of add-ons have up to 256 processes, more than a long has bits.
        for (int c = 0; c < 400; c++) {
            random(random, 4_000 + c, 65 + random.nextInt(192), aco);
        }
        random(random, 4_400, 256, aco);
    }

    /** {@code amount} of one item in from the first slot on, then sorted; how many went missing. */
    private static long one(int processes, int stack, int slot, int perRecipe, long amount) throws Exception {
        setup(stack, slot, perRecipe);
        Saw saw = factory(processes);
        long left = amount;
        for (IInventorySlot input : inputs(saw)) {
            int ask = (int) Math.min(left, Integer.MAX_VALUE);
            left -= ask - input.insertItem(new ItemStack(Game.KINDS[0], ask), Action.EXECUTE, AutomationType.EXTERNAL).getCount();
        }
        check(left == 0L, "the slots took it: " + left);
        sort(saw);
        return amount - total(saw, Game.KINDS[0]);
    }

    private static void random(Random random, int number, int processes, boolean aco) throws Exception {
        int stack = random.nextBoolean() ? 64 : 1 << random.nextInt(4, 31);
        int slot = Math.max(64, random.nextBoolean() ? stack : 1 << random.nextInt(6, 31));
        setup(stack, slot, 1 + random.nextInt(random.nextBoolean() ? 1 : 8));
        Saw saw = factory(processes);
        boolean mixed = random.nextInt(3) == 0;
        long all = 0L;
        boolean counted = true;
        for (IInventorySlot input : inputs(saw)) {
            int ask = random.nextInt(3) == 0 ? 0 : 1 + random.nextInt(random.nextBoolean() ? slot : Math.min(slot, 100));
            if (ask > 0) {
                input.insertItem(new ItemStack(Game.KINDS[mixed ? random.nextInt(2) : 0], ask), Action.EXECUTE, AutomationType.EXTERNAL);
            }
            all += input.getCount();
            counted &= input.getCount() <= stack;
        }
        counted &= all <= Integer.MAX_VALUE;
        long[] before = {total(saw, Game.KINDS[0]), total(saw, Game.KINDS[1])};
        if (!counted && !aco) {
            return;
        }
        sort(saw);
        String after = counts(saw);
        String what = "case " + number + " stack " + stack + " slot " + slot + " needs " + needed + ": " + after;
        check(total(saw, Game.KINDS[0]) == before[0] && total(saw, Game.KINDS[1]) == before[1], "none lost or made, " + what);
        if (counted && !mixed) {
            System.out.println("LIVE " + what);
        }
        if (!counted) {
            shares(saw, what);
            boolean each = !mixed && before[0] / needed >= processes;
            check(!each || !(" " + after + " ").contains(" 0 "), "every process has some, " + what);
            sort(saw);
            check(counts(saw).equals(after), "sorted stays sorted, " + what + ", then " + counts(saw));
        }
    }

    /** No slot over its limit, and of one item no slot more than a recipe over another. */
    private static void shares(Saw saw, String what) throws Exception {
        for (Item kind : Game.KINDS) {
            long least = Long.MAX_VALUE;
            long most = 0L;
            for (IInventorySlot input : inputs(saw)) {
                if (input.getStack().is(kind)) {
                    check(input.getCount() <= input.getLimit(input.getStack()), "within the slot, " + what);
                    least = Math.min(least, input.getCount());
                    most = Math.max(most, input.getCount());
                }
            }
            check(most == 0L || most - least <= needed, "equal shares, " + what);
        }
    }

    private static void setup(int stack, int slot, int perRecipe) throws Exception {
        for (Item kind : Game.KINDS) {
            field(Item.class, "maxStackSize").setInt(kind, stack);
        }
        BigSlots.largest = slot;
        needed = perRecipe;
    }

    private static Saw factory(int processes) throws Exception {
        Saw saw = make(Saw.class);
        field(TileEntityFactory.class, "inputSlots").set(saw, new ArrayList<>());
        field(TileEntityFactory.class, "outputSlots").set(saw, new ArrayList<>());
        field(TileEntityFactory.class, "processInfoSlots").set(saw, Saw.processes(saw, processes));
        return saw;
    }

    @SuppressWarnings("unchecked")
    private static List<IInventorySlot> inputs(Saw saw) throws Exception {
        return (List<IInventorySlot>) field(TileEntityFactory.class, "inputSlots").get(saw);
    }

    private static void sort(Saw saw) throws Exception {
        Method sort = TileEntityFactory.class.getDeclaredMethod("sortInventory");
        sort.setAccessible(true);
        sort.invoke(saw);
    }

    private static long total(Saw saw, Item kind) throws Exception {
        long total = 0L;
        for (IInventorySlot input : inputs(saw)) {
            total += input.getStack().is(kind) ? input.getCount() : 0;
        }
        return total;
    }

    private static String counts(Saw saw) throws Exception {
        StringBuilder counts = new StringBuilder();
        for (IInventorySlot input : inputs(saw)) {
            counts.append(input.getCount()).append(input.getStack().is(Game.KINDS[1]) ? "b " : " ");
        }
        return counts.toString().trim();
    }

    private static Field field(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static <T> T make(Class<T> type) {
        try {
            return UnsafeAllocator.INSTANCE.newInstance(type);
        } catch (Exception failed) {
            throw new AssertionError(failed);
        }
    }

    private static void check(boolean holds, String what) {
        if (!holds) {
            throw new AssertionError(what);
        }
    }
}
