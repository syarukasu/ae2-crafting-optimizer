package com.syaru.ae2craftingoptimizer.runtime;

import net.minecraft.core.Direction;

/** The tanks of the block a provider pushes into on one side, looked up only when a push needs them. */
public interface TankLookup {
    /** The tanks the target on {@code side} fills through face {@code face} (null: the side's own face), or null. */
    TankView tanks(Direction side, Direction face);
}
