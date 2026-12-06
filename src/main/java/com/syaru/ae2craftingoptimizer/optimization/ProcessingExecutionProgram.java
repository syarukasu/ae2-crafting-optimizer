package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Set;

/** Fixed processing declarations with hints checked against the live stock on every debit. */
public final class ProcessingExecutionProgram {
    private static final String ADVANCED = "net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern";
    private static final ClassValue<Boolean> ADVANCED_DECLARATION = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            return type.getSuperclass() == AEProcessingPattern.class && ADVANCED.equals(type.getName())
                    && ScopedTransformOwners.matchesPhysical(ADVANCED, Set.of(), Set.of());
        }
    };

    public static boolean supportsPattern(IPatternDetails pattern) {
        return pattern != null && (pattern.getClass() == AEProcessingPattern.class
                || CraftingMaterialFlowOwnership.hasPinnedAdvancedPattern() && ADVANCED_DECLARATION.get(pattern.getClass()));
    }

    public static boolean supportsOrderedPattern(IPatternDetails pattern) {
        if (pattern == null) return false;
        var type = pattern.getClass();
        return type == AEProcessingPattern.class || CraftingMaterialFlowOwnership.hasPinnedAdvancedPattern()
                && type.getSuperclass() == AEProcessingPattern.class && ADVANCED.equals(type.getName())
                && OrderedAdvancedOwner.VERIFIED;
    }

    private static final class OrderedAdvancedOwner {
        private static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical(ADVANCED, Set.of(), Set.of());
    }

    static boolean ownsFixedInput(IPatternDetails.IInput input) {
        return input != null && input.getClass() == Ownership.INPUT && PhysicalInput.VERIFIED;
    }

    private static final class PhysicalInput {
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("ae2",
                "appeng/crafting/pattern/AEProcessingPattern$Input.class",
                "f56ae4827a6aadc7edc4241ce4ea8f1a18b96f61199465f992fdc9d52a461b11")
                && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/api/stacks/AEKey.class",
                        "d92a48b5d62fc5edf3fba3593e32bb86b8a653aa5d404375d622518e5de727f6")
                && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/api/stacks/GenericStack.class",
                        "e0e320d9b046c67fa7582c60b27ab6b99738ba82f0f5974dd3068e9eb20f9145")
                && ScopedTransformOwners.matchesPhysical(Ownership.INPUT.getName(), Set.of(), Set.of())
                && ScopedTransformOwners.matchesPhysical("appeng.api.stacks.AEKey", Set.of(), Set.of())
                && ScopedTransformOwners.matchesPhysical(GenericStack.class.getName(), Set.of(), Set.of());
    }
    public interface Owner {
        ProcessingExecutionProgram aco$processingProgram(IPatternDetails.IInput[] inputs);
    }

    public static boolean hasFixedInputs(IPatternDetails pattern) {
        if (!supportsPattern(pattern) || !(pattern instanceof Owner owner)) return false;
        var inputs = pattern.getInputs();
        var program = owner.aco$processingProgram(inputs);
        return program != null && program.stillDeclared(inputs);
    }

    public static final class Slot {
        private final IPatternDetails.IInput input;
        private final GenericStack[] alternatives;
        private final GenericStack template;
        private final long copies;
        private volatile RowHint rowHint;

        private Slot(IPatternDetails.IInput input, GenericStack[] alternatives, GenericStack template, long copies) {
            this.input = input;
            this.alternatives = alternatives;
            this.template = template;
            this.copies = copies;
        }

        public IPatternDetails.IInput input() { return input; }
        public GenericStack template() { return template; }
        public long copies() { return copies; }

        public boolean stillDeclared(IPatternDetails.IInput live) {
            // The physical AE2 Input getter returns its final array. Its entry can still
            // be edited by callers, so check the live value each time.
            return live == input && alternatives[0] == template;
        }

        RowHint rowHint() { return rowHint; }

        void rememberRow(AEKey representative, int slot) {
            var old = rowHint;
            if (old == null || old.position() != slot || old.representative() != representative) {
                rowHint = new RowHint(representative, slot);
            }
        }
    }

    record RowHint(AEKey representative, int position) {}

    private final IPatternDetails.IInput[] declarationArray;
    private final Slot[] slots;

    private ProcessingExecutionProgram(IPatternDetails.IInput[] declarationArray, Slot[] slots) {
        this.declarationArray = declarationArray;
        this.slots = slots;
    }

    public static ProcessingExecutionProgram compile(IPatternDetails.IInput[] inputs) {
        if (inputs.length == 0 || !ownsFixedInput(inputs[0])) return null;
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
            slots[i] = new Slot(input, options, stack, copies);
        }
        return new ProcessingExecutionProgram(inputs, slots);
    }

    boolean covers(IPatternDetails.IInput[] inputs) {
        return declarationArray == inputs;
    }

    boolean stillDeclared(IPatternDetails.IInput[] inputs) {
        if (!covers(inputs)) return false;
        for (int i = 0; i < slots.length; i++) {
            if (!slots[i].stillDeclared(inputs[i])) return false;
        }
        return true;
    }

    public Slot liveSlot(int index, IPatternDetails.IInput input) {
        if (index >= slots.length) return null;
        var slot = slots[index];
        return slot.stillDeclared(input) ? slot : null;
    }

    private static final class Ownership {
        private static final Class<?> INPUT = findInput();

        private static Class<?> findInput() {
            try {
                var input = Class.forName(AEProcessingPattern.class.getName() + "$Input", false,
                        AEProcessingPattern.class.getClassLoader());
                return input.getNestHost() == AEProcessingPattern.class ? input : null;
            } catch (ClassNotFoundException | LinkageError unavailable) {
                return null;
            }
        }

    }
}
