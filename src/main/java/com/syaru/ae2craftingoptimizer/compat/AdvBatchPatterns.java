package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.GenericStack;
import appeng.crafting.pattern.AEProcessingPattern;
import com.syaru.ae2craftingoptimizer.runtime.TankLookup;
import com.syaru.ae2craftingoptimizer.runtime.TankView;
import java.util.function.IntFunction;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern;

/** Which patterns an AdvancedAE batch ({@link AdvDirectionalBatch}) takes, and the tanks behind its faces. */
final class AdvBatchPatterns {
    private AdvBatchPatterns() {
    }

    /**
     * Whether {@code details} may go by batch into {@code port}: a directional {@code AdvProcessingPattern} itself
     * whose every input key names a face, the provider open, unlocked and not blocking, no foreign mixin on the
     * classes whose push this reproduces. Resolves no target.
     */
    static boolean ready(AdvDirectionalPort port, IPatternDetails details) {
        boolean pattern = details instanceof AdvProcessingPattern adv && directional(adv) || plain(details);
        return pattern && port.aco$open(details) && port.aco$plain() && AdvDirectionalVetoes.CLEAR;
    }

    /**
     * A pattern the provider pushes as AE2's provider does (its branch for patterns without directions): AE2's own
     * processing pattern, or an AdvancedAE one with no direction set, every input into the side's default face.
     */
    static boolean plain(IPatternDetails details) {
        boolean undirected = details.getClass() == AdvProcessingPattern.class
                && !((AdvProcessingPattern) details).directionalInputsSet();
        return details.supportsPushInputsToExternalInventory()
                && (details.getClass() == AEProcessingPattern.class || undirected);
    }

    private static boolean directional(AdvProcessingPattern pattern) {
        return pattern.getClass() == AdvProcessingPattern.class && pattern.directionalInputsSet() && mapped(pattern);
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

    /** The tanks behind each key's face (the side's default face last), one view per face (keys of one face share it). */
    static IntFunction<TankView> faceViews(Direction[] faces, TankLookup tanks, Direction side) {
        TankView[] byFace = new TankView[Direction.values().length + 1];
        boolean[] looked = new boolean[byFace.length];
        return key -> {
            int face = faces[key] == null ? byFace.length - 1 : faces[key].ordinal();
            if (!looked[face] && tanks != null) {
                byFace[face] = tanks.tanks(side, faces[key]);
            }
            looked[face] = true;
            return byFace[face];
        };
    }
}
