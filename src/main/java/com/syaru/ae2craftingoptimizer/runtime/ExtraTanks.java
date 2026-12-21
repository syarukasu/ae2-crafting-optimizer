package com.syaru.ae2craftingoptimizer.runtime;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Tanks of a kind the platform's fluid handler does not show, read through the handlers an optional integration knows
 * ({@link TankSources}): one reusable view per provider side, bound to a target's face once per server tick by
 * {@link TargetSpaces}. The core never names the integration's types; the view only answers the {@link TargetCells}
 * questions of a {@link TargetCells#TANKS} target.
 */
public interface ExtraTanks extends TargetCells {
    /** Binds face {@code face} of {@code block}; whether it shows any tank of this kind there. */
    boolean bind(BlockEntity block, Direction face);

    @Override
    default int shape() {
        return TANKS;
    }
}
