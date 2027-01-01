package com.syaru.ae2craftingoptimizer.compat.mekanism;

import java.util.concurrent.atomic.AtomicReferenceArray;
import mekanism.api.chemical.ChemicalStack;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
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
    private static final Object EMPTY = new Object();
    private static final int SIZE = 1 << 10;
    /** Replaced whole by {@link #clear}, which another thread than those that ask may call. */
    private volatile AtomicReferenceArray<Answer> answers = new AtomicReferenceArray<>(SIZE);

    /**
     * What a cache is asked: whether a recipe takes an input of {@code kind}, looked up in {@code table}, {@code beside} others,
     * each in a table of its own: of two inputs of one type only the table says which is which.
     */
    public record Question(Object table, Object kind, Question beside) {
        /** No other input beside. */
        public static final Question ALONE = new Question(null, null, null);

        /**
         * The question about {@code input}; null where its answer is not to be kept: the input has data of its own, or there is
         * no level yet, without which a cache may have no recipes to answer by.
         */
        public static Question of(Level level, Object table, Object input, Question beside) {
            Object kind = level == null || beside == null ? null : RecipeAnswers.kind(input);
            return kind == null ? null : new Question(table, kind, beside);
        }

        private boolean same(Question other) {
            Question one = this;
            Question two = other;
            while (one != ALONE && two != ALONE && one.table == two.table && one.kind == two.kind) {
                one = one.beside;
                two = two.beside;
            }
            return one == ALONE && two == ALONE;
        }

        private int slot() {
            int hash = 0;
            for (Question at = this; at != ALONE; at = at.beside) {
                hash = (hash * 31 + System.identityHashCode(at.kind)) * 31 + System.identityHashCode(at.table);
            }
            return hash * 0x9E3779B9 >>> 22;
        }
    }

    private record Answer(Question question, boolean takes) {
    }

    /** A recipe cache that keeps its answers (a mixin). */
    public interface Keeper {
        RecipeAnswers aco$answers();
    }

    /** The answer kept for {@code question}, or {@link #UNKNOWN}. */
    public byte known(Question question) {
        Answer answer = question == null ? null : answers.get(question.slot());
        if (answer == null || !answer.question.same(question)) {
            return UNKNOWN;
        }
        return answer.takes ? YES : NO;
    }

    public void learn(Question question, boolean takes) {
        if (question != null) {
            answers.set(question.slot(), new Answer(question, takes));
        }
    }

    /** The recipes changed: nothing is known. */
    public void clear() {
        answers = new AtomicReferenceArray<>(SIZE);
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
        return null;
    }
}
