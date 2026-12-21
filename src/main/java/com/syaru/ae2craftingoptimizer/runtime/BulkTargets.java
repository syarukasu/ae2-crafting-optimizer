package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.helpers.patternprovider.PatternProviderTarget;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * A pattern provider's push targets, resolved once per server tick: for each active side, in AE2's
 * side order, the adapter AE2's {@code pushPattern} would push into. A side facing a crafting machine
 * ({@code ICraftingMachine}) is one of the provider's {@link SideMachines}: AE2's assembler that accepts plans is passed
 * over, as AE2's push passes it over for a processing pattern; any other machine keeps the provider on AE2's push.
 */
public final class BulkTargets {
    private static final int SIDES = 6;
    private final PatternProviderTarget[] targets = new PatternProviderTarget[SIDES];
    private final Direction[] sides = new Direction[SIDES];
    private int count;
    private long stamp = Long.MIN_VALUE;
    private final SideMachines machines = new SideMachines();
    private final TargetSpaces spaces = new TargetSpaces(SIDES);

    /**
     * Whether these targets were resolved in server tick {@code tick} and still stand: none of their blocks was removed
     * since ({@link TargetSpaces#anyRemoved}) and every machine beside still answers as it did, else they are resolved
     * again.
     */
    public boolean resolvedAt(long tick) {
        return stamp == tick && !spaces.anyRemoved() && machines.unchanged();
    }

    /** Starts resolving the targets of server tick {@code tick}. */
    public void begin(long tick) {
        for (int i = 0; i < count; i++) {
            targets[i] = null;
        }
        count = 0;
        machines.clear();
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

    /**
     * A side faces crafting machine {@code machine}; whether AE2's push passes over the side for a processing pattern
     * (the machine accepts plans), else the side's adapter is a target.
     */
    public boolean machine(ICraftingMachine machine) {
        return machines.add(machine);
    }

    /** As {@link #machine(ICraftingMachine)}, for a machine known to refuse a processing pattern without a trace or not. */
    public boolean machine(ICraftingMachine machine, boolean refuses) {
        return machines.add(machine, refuses);
    }

    /** Whether a machine other than AE2's own assembler is beside: AE2's own push handles this provider. */
    public boolean hasForeignMachine() {
        return machines.foreign();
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
