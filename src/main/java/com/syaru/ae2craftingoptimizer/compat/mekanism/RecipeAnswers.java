package com.syaru.ae2craftingoptimizer.compat.mekanism;

import mekanism.api.chemical.ChemicalStack;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.capabilities.CapabilityDispatcher;
import net.minecraftforge.fluids.FluidStack;

/**
 * What one of Mekanism's recipe caches answered of kinds of inputs: whether any recipe takes them together. A slot or tank
 * asks that of everything put into it, and Mekanism walks the recipes of the input each time. The answer goes by the kinds
 * alone ({@code InputIngredient.testType}: "ignoring any size data") and stands until the cache is cleared. Only plain
 * stacks are told of, without data of their own. Read and written by whichever thread works a machine: an answer is one
 * immutable object, and one lost to another is asked again.
 */
public final class RecipeAnswers {
    /** {@link #known}: not asked before. */
    public static final byte UNKNOWN = -1;
    public static final byte NO = 0;
    public static final byte YES = 1;
    /** In place of an input the question does not have. */
    public static final Object ABSENT = new Object();
    private static final Object EMPTY = new Object();
    private static final int SIZE = 1 << 10;
    private Answer[] answers = new Answer[SIZE];

    /** {@code table}: the cache's own table of the input asked about, which tells its questions apart. */
    private record Answer(Object table, Object first, Object second, Object third, boolean takes) {
        boolean to(Object asked, Object one, Object two, Object three) {
            return table == asked && first == one && second == two && third == three;
        }
    }

    /** A recipe cache that keeps its answers (a mixin). */
    public interface Keeper {
        RecipeAnswers aco$answers();
    }

    /** The answer kept for the kinds of these inputs, or {@link #UNKNOWN}. */
    public byte known(Object table, Object first, Object second, Object third) {
        Object one = kind(first);
        Object two = kind(second);
        Object three = kind(third);
        if (one == null || two == null || three == null) {
            return UNKNOWN;
        }
        Answer answer = answers[slot(table, one, two, three)];
        if (answer == null || !answer.to(table, one, two, three)) {
            return UNKNOWN;
        }
        return answer.takes ? YES : NO;
    }

    public void learn(Object table, Object first, Object second, Object third, boolean takes) {
        Object one = kind(first);
        Object two = kind(second);
        Object three = kind(third);
        if (one != null && two != null && three != null) {
            answers[slot(table, one, two, three)] = new Answer(table, one, two, three, takes);
        }
    }

    /** The recipes changed: nothing is known. */
    public void clear() {
        answers = new Answer[SIZE];
    }

    private static int slot(Object table, Object one, Object two, Object three) {
        int hash = System.identityHashCode(one) * 31 + System.identityHashCode(two);
        hash = hash * 31 + System.identityHashCode(three);
        hash = (hash * 31 + System.identityHashCode(table)) * 0x9E3779B9;
        return hash >>> 22;
    }

    private static Object item(ItemStack stack) {
        if (stack.isEmpty()) {
            return EMPTY;
        }
        return stack.hasTag() || !stack.areCapsCompatible((CapabilityDispatcher) null) ? null : stack.getItem();
    }

    private static Object fluid(FluidStack stack) {
        if (stack.isEmpty()) {
            return EMPTY;
        }
        return stack.hasTag() ? null : stack.getFluid();
    }

    /** What recipes tell {@code input} by; null where it has data of its own. */
    private static Object kind(Object input) {
        if (input instanceof ItemStack stack) {
            return item(stack);
        }
        if (input instanceof ChemicalStack<?> chemical) {
            return chemical.isEmpty() ? EMPTY : chemical.getType();
        }
        if (input instanceof FluidStack fluid) {
            return fluid(fluid);
        }
        return input == ABSENT ? ABSENT : null;
    }
}
