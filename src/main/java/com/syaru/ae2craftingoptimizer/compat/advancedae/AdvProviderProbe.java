package com.syaru.ae2craftingoptimizer.compat.advancedae;

import appeng.api.config.Actionable;
import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderProbe;
import com.syaru.ae2craftingoptimizer.runtime.bulk.ProviderProbe.Answer;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import net.pedroksl.advanced_ae.common.patterns.AdvProcessingPattern;

/** {@link ProviderProbe} for an AdvancedAE provider, each input asked of the face its pattern names. */
public final class AdvProviderProbe {
    private AdvProviderProbe() {
    }

    public static Answer ask(AdvDirectionalPort port, IPatternDetails details, CopyInputs copy) {
        if (!(port instanceof AdvPatternProviderLogic logic)) {
            return Answer.UNKNOWN;
        }
        if (logic.isBusy() || logic.getCraftingLockedReason() != LockCraftingMode.NONE) {
            return Answer.BUSY;
        }
        if (!port.aco$open(details)) {
            return Answer.OFFLINE;
        }
        Answer found = Answer.FULL;
        for (Direction side : port.aco$activeSides()) {
            found = found.or(port.aco$machineAt(side) ? Answer.UNKNOWN : side(port, side, details, copy, logic.isBlocking()));
        }
        return found;
    }

    private static Answer side(AdvDirectionalPort port, Direction side, IPatternDetails details, CopyInputs copy,
            boolean blocking) {
        PatternProviderTarget target = port.aco$adapter(side, null);
        if (target == null) {
            return Answer.FULL;
        }
        if (blocking && target.containsPatternInput(keys(copy))) {
            return Answer.BUSY;
        }
        AdvProcessingPattern directional = AdvBatchPatterns.directional(details);
        boolean takes = directional == null ? ProviderProbe.takes(target, copy) : faces(port, side, directional, copy);
        return takes ? Answer.TAKES : Answer.FULL;
    }

    private static Set<AEKey> keys(CopyInputs copy) {
        Set<AEKey> keys = new HashSet<>();
        for (int i = 0; i < copy.size(); i++) {
            keys.add(copy.key(i));
        }
        return keys;
    }

    /** Whether every input finds room on the face its pattern names. */
    private static boolean faces(AdvDirectionalPort port, Direction side, AdvProcessingPattern pattern, CopyInputs copy) {
        for (int i = 0; i < copy.size(); i++) {
            PatternProviderTarget face = port.aco$adapter(side, pattern.getDirectionSideForInputKey(copy.key(i)));
            if (face == null || face.insert(copy.key(i), copy.amount(i), Actionable.SIMULATE) <= 0L) {
                return false;
            }
        }
        return true;
    }

    /** Whether the block on side {@code side} is one the provider pushes into. */
    public static boolean faces(AdvDirectionalPort port, Direction side) {
        return port.aco$machineAt(side) || port.aco$adapter(side, null) != null;
    }
}
