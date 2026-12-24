package com.syaru.ae2craftingoptimizer.runtime.target;

import appeng.api.stacks.AEKey;

/**
 * A target's tanks shown by two handlers (its fluid handler and the handler of another kind of tank,
 * {@link ExtraTanks}) as one {@link TargetCells#TANKS} view: the tanks of each part readied for the copy
 * ({@link #prepare}), the first part's first. A tank takes only its own part's keys. One tank of a target may be shown by
 * both handlers (a tank for fluids or chemicals, one kind at a time), so with both parts read every empty tank counts as
 * shared ({@link #emptiesShared}).
 */
public final class TankGroups implements TargetCells {
    private TargetCells first;
    private TargetCells second;
    /** The tanks of the first part read for the copy readied last, or 0. */
    private int split;
    /** Which parts the copy readied last reads: bit 0 the first, bit 1 the second. */
    private int parts;

    /** The view of {@code fluids} and {@code extra}, either of which may be null; {@link #NONE} when both are. */
    public static TargetCells of(TankGroups reuse, TargetCells fluids, TargetCells extra) {
        if (fluids == null) {
            return extra == null ? NONE : extra;
        }
        if (extra == null) {
            return fluids;
        }
        reuse.first = fluids;
        reuse.second = extra;
        reuse.parts = 0;
        reuse.split = 0;
        return reuse;
    }

    @Override
    public int shape() {
        return TANKS;
    }

    @Override
    public int prepare(CopyInputs inputs) {
        int keys = first.prepare(inputs);
        int more = second.prepare(inputs);
        parts = (keys > 1 ? 1 : 0) | (more > 1 ? 2 : 0);
        split = (parts & 1) != 0 ? first.tanks() : 0;
        return keys + more;
    }

    @Override
    public boolean tankKey(AEKey key) {
        return first.tankKey(key) || second.tankKey(key);
    }

    @Override
    public boolean emptiesShared() {
        return parts == 3 || first.emptiesShared() || second.emptiesShared();
    }

    @Override
    public int tanks() {
        return split + ((parts & 2) != 0 ? second.tanks() : 0);
    }

    @Override
    public long tankAmount(int tank) {
        return tank < split ? first.tankAmount(tank) : second.tankAmount(tank - split);
    }

    @Override
    public long tankCapacity(int tank) {
        return tank < split ? first.tankCapacity(tank) : second.tankCapacity(tank - split);
    }

    @Override
    public boolean tankHolds(int tank, AEKey key) {
        return tank < split ? first.tankKey(key) && first.tankHolds(tank, key)
                : second.tankKey(key) && second.tankHolds(tank - split, key);
    }

    @Override
    public boolean tankAccepts(int tank, AEKey key) {
        return tank < split ? first.tankKey(key) && first.tankAccepts(tank, key)
                : second.tankKey(key) && second.tankAccepts(tank - split, key);
    }
}
