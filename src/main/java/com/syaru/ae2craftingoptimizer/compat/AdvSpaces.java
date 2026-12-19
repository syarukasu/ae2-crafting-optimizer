package com.syaru.ae2craftingoptimizer.compat;

import com.syaru.ae2craftingoptimizer.runtime.TargetCells;
import net.minecraft.core.Direction;

/** The space of an AdvancedAE provider's target for one copy ({@link AdvDirectionalBatch}). */
final class AdvSpaces {
    private AdvSpaces() {
    }

    /**
     * The space of target {@code index} for a copy whose keys go into {@code faces} ({@link TargetCells}): its one
     * face's when every key goes into one face; with keys on several faces, an ME storage when one of them is (keys of
     * every type may share its budget), declared independent room when every one declares it, else nothing known.
     */
    static TargetCells of(AdvDirectionalPort port, AdvTargets targets, int index, Direction[] faces) {
        TargetCells first = targets.cells(port, index, faces[0]);
        boolean one = true;
        boolean storage = first.shape() == TargetCells.STORAGE;
        boolean declared = first.shape() == TargetCells.INDEPENDENT;
        for (int i = 1; i < faces.length; i++) {
            int shape = targets.cells(port, index, faces[i]).shape();
            one &= faces[i] == faces[0];
            storage |= shape == TargetCells.STORAGE;
            declared &= shape == TargetCells.INDEPENDENT;
        }
        if (one) {
            return first;
        }
        if (storage) {
            return TargetCells.ME;
        }
        return declared ? TargetCells.DECLARED : TargetCells.NONE;
    }
}
