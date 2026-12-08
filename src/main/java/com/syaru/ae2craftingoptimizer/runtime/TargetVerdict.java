package com.syaru.ae2craftingoptimizer.runtime;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

/**
 * The classification of the block a pattern provider pushes into, cached per provider until the
 * generation of the target's chunk changes. Only the cheap verdict is cached; the AE2 adapter is
 * fetched again for every replay so that a rebuilt network or capability is never written stale.
 */
public final class TargetVerdict {
    private Direction direction;
    private int gen = AcoChunkGen.UNLOADED;
    private int kind = SinkTargets.REJECT;

    /** The {@link SinkTargets} kind of the block next to {@code providerPos} on {@code side}. */
    public int kind(Level level, BlockPos providerPos, Direction side) {
        long target = BlockPos.offset(providerPos.asLong(), side);
        int current = AcoChunkGen.gen(level, target);
        if (current == AcoChunkGen.UNLOADED) {
            return SinkTargets.REJECT;
        }
        if (stale(side, current)) {
            kind = SinkTargets.classify(level, target, side.getOpposite());
        }
        return kind;
    }

    /** Whether the cached kind was taken for another side or chunk generation; adopts the new ones. */
    boolean stale(Direction side, int current) {
        if (side == direction && current == gen) {
            return false;
        }
        direction = side;
        gen = current;
        return true;
    }
}
