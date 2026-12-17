package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;

/**
 * The static qualification of one pattern and one consuming slot for the DAG planner. Every check
 * mirrors a branch of AE2's tree planner that the DAG planner does not model: a failing check keeps the
 * tree with {@link BigCalculation}'s own planner.
 */
final class DagChecks {
    private DagChecks() {
    }

    /**
     * How many of {@code key} one craft of {@code details} makes, or 0 when the pattern does not qualify:
     * an output that is also an input or a container item ({@code updateLimitQty}), an input without a
     * whole primary template, or another possible input of the primary input's own family.
     */
    static long pattern(IPatternDetails details, AEKey key) {
        for (IPatternDetails.IInput input : details.getInputs()) {
            if (!slot(details, input)) {
                return 0;
            }
        }
        long total = 0;
        for (GenericStack output : details.getOutputs()) {
            if (key.matches(output)) {
                total = Exact.add(total, output.amount());
            }
        }
        return Math.max(total, 0);
    }

    private static boolean slot(IPatternDetails details, IPatternDetails.IInput input) {
        GenericStack[] possible = input.getPossibleInputs();
        if (possible.length == 0 || possible[0].amount() < 1 || input.getMultiplier() < 1) {
            return false;
        }
        AEKey primary = possible[0].what();
        return !isOutput(details, primary) && input.getRemainingKey(primary) == null && ownFamilyOnce(possible);
    }

    private static boolean isOutput(IPatternDetails details, AEKey primary) {
        for (GenericStack output : details.getOutputs()) {
            if (output.what().equals(primary)) {
                return true;
            }
        }
        return false;
    }

    /** No later possible input shares the primary input's family (its templates would meet the same key). */
    private static boolean ownFamilyOnce(GenericStack[] possible) {
        Object family = possible[0].what().getPrimaryKey();
        for (int i = 1; i < possible.length; i++) {
            if (possible[i].what().getPrimaryKey().equals(family)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether the slot's node is its primary input as AE2 builds it ({@code findCraftedStack}): the primary
     * input must be valid for the slot, and when nothing makes or emits it no fuzzy substitute may be
     * craftable either.
     */
    static boolean edge(DagSource source, IPatternDetails.IInput input) {
        GenericStack[] possible = input.getPossibleInputs();
        AEKey primary = possible[0].what();
        if (!input.isValid(primary, source.level())) {
            return false;
        }
        ICraftingService service = source.service();
        return service.canEmitFor(primary) || !service.getCraftingFor(primary).isEmpty() || noFuzzyCraft(source, input);
    }

    private static boolean noFuzzyCraft(DagSource source, IPatternDetails.IInput input) {
        GenericStack[] possible = input.getPossibleInputs();
        ICraftingService service = source.service();
        for (GenericStack stack : possible) {
            if (stack.amount() == possible[0].amount()
                    && service.getFuzzyCraftable(stack.what(), key -> input.isValid(key, source.level())) != null) {
                return false;
            }
        }
        return true;
    }
}
