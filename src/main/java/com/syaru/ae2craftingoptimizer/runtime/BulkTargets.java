package com.syaru.ae2craftingoptimizer.runtime;

import appeng.helpers.patternprovider.PatternProviderTarget;
import net.minecraft.core.Direction;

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
    private TankLookup tanks;

    /** Whether these targets were resolved in server tick {@code tick}. */
    public boolean resolvedAt(long tick) {
        return stamp == tick;
    }

    /** Starts resolving the targets of server tick {@code tick}. */
    public void begin(long tick) {
        for (int i = 0; i < count; i++) {
            targets[i] = null;
        }
        count = 0;
        machine = false;
        stamp = tick;
    }

    public void add(Direction side, PatternProviderTarget target) {
        if (count < SIDES) {
            sides[count] = side;
            targets[count++] = target;
        }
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

    /** Where the tanks of the targets are looked up from now on (null: they report none). */
    public void tanks(TankLookup lookup) {
        tanks = lookup;
    }

    /** The lookup of the targets' tanks, or null. */
    public TankLookup tanks() {
        return tanks;
    }

    /** The tanks target {@code index} fills, looked up now, or null. */
    public TankView view(int index) {
        return tanks == null ? null : tanks.tanks(sides[index], null);
    }
}
