package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;

/**
 * What a pattern provider found on its sides when it looked at them last: which it pushes into ({@link KeptSides}), which of
 * them are air, and the key the target of each took none of.
 */
final class SidesSeen {
    private static final int SIDES = 6;
    private final KeptSides active = new KeptSides();
    /** Whether every side pushed into was either air (a bit each in {@link #airs}) or a target that stands from tick to tick. */
    private boolean whole;
    private int airs;
    /** The tick the sides were last seen to stand in. */
    private long stood = Long.MIN_VALUE;
    /** Per side, the key its target took none of when it was asked last; a bit for each that had no room for it. */
    private final AEKey[] refused = new AEKey[SIDES];
    private int brims;

    /** The sides are looked at anew. */
    void begin() {
        whole = false;
        airs = 0;
        stood = Long.MIN_VALUE;
    }

    /** Every side was looked at: {@code all} of them air, a bit each in {@code airSides}, or kept. */
    void resolved(boolean all, int airSides) {
        whole = all;
        airs = airSides;
    }

    boolean whole() {
        return whole;
    }

    /** The sides {@code access} pushes into. */
    Set<Direction> of(ProviderAccess access) {
        return active.of(access);
    }

    /**
     * Whether {@code access} still pushes into the sides looked at last, those of them that were air being air; looked at once
     * in tick {@code tick}, as the targets are.
     */
    boolean standIn(long tick, ProviderAccess access, Level level, BlockPos host) {
        if (stood != tick) {
            stood = whole && active.stand(access) && air(level, host) ? tick : Long.MIN_VALUE;
        }
        return stood == tick;
    }

    private boolean air(Level level, BlockPos host) {
        for (int left = airs; left != 0; left &= left - 1) {
            if (!level.getBlockState(host.relative(Direction.from3DDataValue(Integer.numberOfTrailingZeros(left)))).isAir()) {
                return false;
            }
        }
        return true;
    }

    AEKey refused(Direction side) {
        return refused[side.ordinal()];
    }

    /** The target on {@code side} took none of {@code key}, for want of room alone if {@code brimful}; null where it took some. */
    void refused(Direction side, AEKey key, boolean brimful) {
        refused[side.ordinal()] = key;
        brims = brimful ? brims | 1 << side.ordinal() : brims & ~(1 << side.ordinal());
    }

    boolean brimful(Direction side) {
        return (brims & 1 << side.ordinal()) != 0;
    }
}
