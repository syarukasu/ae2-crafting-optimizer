package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AEProcessingPattern;
import net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern;

/**
 * The patterns an AdvancedAE provider takes by batch ({@link AdvDirectionalBatch}), as its {@code pushPattern} pushes
 * them: a directional {@code AdvProcessingPattern} whose every possible input key names a face (each key into that
 * face, {@code pushInputsDirectionally}); an {@code AdvProcessingPattern} without directions, or AE2's
 * {@code AEProcessingPattern} (every key into the target's default face once it accepts some of each,
 * {@code adapterAcceptsAll}). Only those classes themselves, whose input push was audited.
 */
final class AdvBatchPatterns {
    private AdvBatchPatterns() {
    }

    static boolean batchable(IPatternDetails details) {
        if (details instanceof AdvProcessingPattern pattern && pattern.getClass() == AdvProcessingPattern.class) {
            return !pattern.directionalInputsSet() || mapped(pattern);
        }
        return details.getClass() == AEProcessingPattern.class;
    }

    /** The pattern when its keys go into the faces it names, else null (each key into the default face). */
    static AdvProcessingPattern directional(IPatternDetails details) {
        return details instanceof AdvProcessingPattern pattern && pattern.directionalInputsSet() ? pattern : null;
    }

    /** Every possible key of every input names a face. */
    private static boolean mapped(AdvProcessingPattern pattern) {
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            for (GenericStack possible : input.getPossibleInputs()) {
                if (pattern.getDirectionSideForInputKey(possible.what()) == null) {
                    return false;
                }
            }
        }
        return true;
    }
}
