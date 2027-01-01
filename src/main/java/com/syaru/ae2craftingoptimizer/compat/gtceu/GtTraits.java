package com.syaru.ae2craftingoptimizer.compat.gtceu;

import com.gregtechceu.gtceu.api.machine.MetaMachine;
import com.gregtechceu.gtceu.api.machine.trait.MachineTrait;
import java.util.List;
import net.minecraft.core.Direction;

/** Which traits of a GTCEu machine show themselves on one of its faces, a bit each. */
final class GtTraits {
    private final long[] shown;
    private final int count;

    GtTraits(MetaMachine machine, Direction face) {
        List<MachineTrait> all = machine.getTraits();
        this.count = all.size();
        this.shown = new long[(count >> 6) + 1];
        for (int i = 0; i < count; i++) {
            shown[i >> 6] |= all.get(i).hasCapability(face) ? 1L << i : 0L;
        }
    }

    /** Whether the same traits still show themselves. */
    boolean stand(MetaMachine machine, Direction face) {
        List<MachineTrait> all = machine.getTraits();
        boolean same = all.size() == count;
        for (int i = 0; i < count && same; i++) {
            same = all.get(i).hasCapability(face) == ((shown[i >> 6] & 1L << i) != 0L);
        }
        return same;
    }
}
