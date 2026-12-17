package com.syaru.ae2craftingoptimizer.runtime;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

/**
 * The classification of the block a pattern provider pushes into, cached per provider while its target
 * is unchanged ({@link TargetStamp}). Only the cheap verdict is cached; the AE2 adapter is fetched again
 * for every replay so that a rebuilt network or capability is never written stale.
 */
public final class TargetVerdict {
    private Direction direction;
    private TargetStamp stamp;
    private int kind = SinkTargets.REJECT;

    /** The {@link SinkTargets} kind of the block next to {@code providerPos} on {@code side}. */
    public int kind(Level level, BlockPos providerPos, Direction side) {
        if (side == direction && stamp != null && stamp.unchanged(level)) {
            return kind;
        }
        direction = side;
        stamp = TargetStamp.take(level, providerPos.relative(side));
        kind = stamp == null ? SinkTargets.REJECT
                : SinkTargets.classify(level, stamp.pos().asLong(), side.getOpposite());
        return kind;
    }
}
