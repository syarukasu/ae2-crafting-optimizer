package com.syaru.ae2craftingoptimizer.runtime;

import appeng.helpers.patternprovider.PatternProviderTarget;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * A pattern provider's push targets, resolved once per server tick: for each active side, in AE2's
 * side order, the adapter AE2's {@code pushPattern} would push into. A side facing a crafting machine
 * ({@code ICraftingMachine}) is pushed by AE2 itself, so the whole provider then keeps AE2's push.
 */
public final class BulkTargets {
    private static final int SIDES = 6;
    private final PatternProviderTarget[] targets = new PatternProviderTarget[SIDES];
    private final Direction[] sides = new Direction[SIDES];
    private int count;
    private long stamp = Long.MIN_VALUE;
    private boolean machine;
    private final TargetSpaces spaces = new TargetSpaces(SIDES);

    /**
     * Whether these targets were resolved in server tick {@code tick} and still stand: none of their blocks was removed
     * since ({@link TargetSpaces#anyRemoved}), else they are resolved again.
     */
    public boolean resolvedAt(long tick) {
        return stamp == tick && !spaces.anyRemoved();
    }

    /** Starts resolving the targets of server tick {@code tick}. */
    public void begin(long tick) {
        for (int i = 0; i < count; i++) {
            targets[i] = null;
        }
        count = 0;
        machine = false;
        spaces.clear();
        stamp = tick;
    }

    /** A target that is its own view of its space, or {@link TargetCells#NONE} ({@link TargetCells#of}). */
    public void add(Direction side, PatternProviderTarget target) {
        if (count < SIDES) {
            spaces.keep(count, TargetCells.of(target));
            sides[count] = side;
            targets[count++] = target;
        }
    }

    /** A target whose space is looked up on face {@code face} of {@code block} ({@link TargetSpaces}). */
    public void add(Direction side, PatternProviderTarget target, BlockEntity block, Direction face) {
        if (count < SIDES) {
            spaces.lookUp(count, block, face);
            sides[count] = side;
            targets[count++] = target;
        }
    }

    /** What is known of target {@code index}'s space. */
    public TargetCells cells(int index) {
        return spaces.cells(index);
    }

    /** A side faces a crafting machine: AE2's own push handles this provider. */
    public void markMachine() {
        machine = true;
    }

    public boolean hasMachine() {
        return machine;
    }

    public int count() {
        return count;
    }

    public PatternProviderTarget target(int index) {
        return targets[index];
    }

    public Direction side(int index) {
        return sides[index];
    }
}
