package com.syaru.ae2craftingoptimizer.compat;

import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.Arrays;
import net.minecraft.core.Direction;

/**
 * An AdvancedAE provider's push targets in one server tick, as its {@code pushPattern} lists them: for each
 * active side in side order, the block's default face ({@code findAdapter(side)}) when not null, after the
 * crafting machine check; and, on demand, the faces a directional pattern names
 * ({@code findAdapter(side, face)}), each looked up once. A side facing a crafting machine that accepts plans
 * is pushed by the provider itself first, so the whole provider then keeps its own push.
 */
public final class AdvTargets {
    private static final int FACES = 7;
    private static final int DEFAULT = 6;
    private final Direction[] sides = new Direction[6];
    private final PatternProviderTarget[] faces = new PatternProviderTarget[6 * FACES];
    private long looked;
    private long stamp = Long.MIN_VALUE;
    private int count;
    private boolean machine;

    /** These targets for server tick {@code tick}, resolved now if they are older. */
    public AdvTargets resolve(AdvDirectionalPort port, long tick) {
        if (stamp == tick) {
            return this;
        }
        stamp = tick;
        count = 0;
        machine = false;
        looked = 0L;
        Arrays.fill(faces, null);
        for (Direction side : port.aco$activeSides()) {
            if (port.aco$machineAt(side)) {
                machine = true;
            } else {
                add(side, port.aco$adapter(side, null));
            }
        }
        return this;
    }

    private void add(Direction side, PatternProviderTarget target) {
        if (target != null && count < sides.length) {
            sides[count] = side;
            remember(count * FACES + DEFAULT, target);
            count++;
        }
    }

    /** Whether a side faces a crafting machine that accepts plans. */
    public boolean machine() {
        return machine;
    }

    /** The sides with a default face, the provider's round robin list. */
    public int count() {
        return count;
    }

    public Direction side(int index) {
        return sides[index];
    }

    /** Face {@code face} (null: the default face) of target {@code index}, looked up once per tick. */
    public PatternProviderTarget face(AdvDirectionalPort port, int index, Direction face) {
        int slot = index * FACES + (face == null ? DEFAULT : face.ordinal());
        if ((looked & 1L << slot) == 0L) {
            remember(slot, port.aco$adapter(sides[index], face));
        }
        return faces[slot];
    }

    private void remember(int slot, PatternProviderTarget target) {
        faces[slot] = target;
        looked |= 1L << slot;
    }
}
