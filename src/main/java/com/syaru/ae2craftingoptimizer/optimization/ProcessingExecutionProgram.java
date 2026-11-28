package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AEProcessingPattern;
import org.spongepowered.asm.mixin.Mixins;

/** Immutable instructions for a fixed processing pattern. No inventory or receiver state is retained. */
public final class ProcessingExecutionProgram {
    public interface Owner {
        ProcessingExecutionProgram aco$processingProgram(IPatternDetails.IInput[] inputs);
    }

    public record Slot(IPatternDetails.IInput input, GenericStack template, long copies) {
        public boolean stillDeclared(IPatternDetails.IInput live) {
            if (live != input) return false;
            var alternatives = live.getPossibleInputs();
            return alternatives.length == 1 && alternatives[0] == template;
        }
    }

    private final Slot[] slots;

    private ProcessingExecutionProgram(Slot[] slots) {
        this.slots = slots;
    }

    public static ProcessingExecutionProgram compile(IPatternDetails.IInput[] inputs) {
        if (!Ownership.VERIFIED || inputs.length == 0) return null;
        var slots = new Slot[inputs.length];
        for (int i = 0; i < inputs.length; i++) {
            var input = inputs[i];
            if (input == null || input.getClass() != Ownership.INPUT) return null;
            var options = input.getPossibleInputs();
            if (options.length != 1 || options[0] == null) return null;
            var stack = options[0];
            var key = stack.what();
            long copies = input.getMultiplier();
            if (!(key instanceof AEItemKey) && (!(key instanceof AEFluidKey fluid) || fluid.hasTag())
                    && !VerifiedChemicalKey.matches(key)) return null;
            if (stack.amount() <= 0 || copies <= 0 || copies > Long.MAX_VALUE / stack.amount()) return null;
            slots[i] = new Slot(input, stack, copies);
        }
        return new ProcessingExecutionProgram(slots);
    }

    public Slot liveSlot(int index, IPatternDetails.IInput input) {
        if (index >= slots.length) return null;
        var slot = slots[index];
        return slot.stillDeclared(input) ? slot : null;
    }

    public boolean stillHasNativeReturn(IPatternDetails.IInput input) {
        return input != null && input.getClass() == Ownership.INPUT;
    }

    private static final class Ownership {
        private static final Class<?> INPUT = findInput();
        private static final boolean VERIFIED = verified();

        private static Class<?> findInput() {
            try {
                return Class.forName(AEProcessingPattern.class.getName() + "$Input", false,
                        AEProcessingPattern.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError unavailable) {
                return null;
            }
        }

        private static boolean verified() {
            try {
                return INPUT != null && INPUT.getNestHost() == AEProcessingPattern.class
                        && Mixins.getMixinsForClass(INPUT.getName()).isEmpty();
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
