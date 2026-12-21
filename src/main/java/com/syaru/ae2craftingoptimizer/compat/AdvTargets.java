package com.syaru.ae2craftingoptimizer.compat;

import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.TargetCells;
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
    private final AdvFaces faces = new AdvFaces(6 * FACES);
    private long stamp = Long.MIN_VALUE;
    private int count;
    private boolean machine;

    /** These targets for server tick {@code tick}, resolved now if they are older or one of their blocks was removed. */
    public AdvTargets resolve(AdvDirectionalPort port, long tick) {
        if (stamp == tick && !faces.anyRemoved()) {
            return this;
        }
        stamp = tick;
        count = 0;
        machine = false;
        faces.clear();
        for (Direction side : port.aco$activeSides()) {
            if (port.aco$machineAt(side)) {
                machine = true;
            } else {
                add(port, side, port.aco$adapter(side, null));
            }
        }
        return this;
    }

    private void add(AdvDirectionalPort port, Direction side, PatternProviderTarget target) {
        if (target != null && count < sides.length) {
            sides[count] = side;
            faces.remember(count * FACES + DEFAULT, target, port.aco$beside(side), side.getOpposite());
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
        return faces.target(slot(port, index, face));
    }

    /**
     * The space of face {@code face} (null: the default face) of target {@code index} ({@link TargetCells}), looked
     * up once per tick: what AdvancedAE's target cache inserts into on that face.
     */
    public TargetCells cells(AdvDirectionalPort port, int index, Direction face) {
        return faces.cells(slot(port, index, face));
    }

    /** The slot of face {@code face} of target {@code index}, its target looked up once per tick. */
    private int slot(AdvDirectionalPort port, int index, Direction face) {
        int slot = index * FACES + (face == null ? DEFAULT : face.ordinal());
        if (!faces.looked(slot)) {
            Direction side = sides[index];
            Direction named = face == null ? side.getOpposite() : face;
            faces.remember(slot, port.aco$adapter(side, face), port.aco$beside(side), named);
        }
        return slot;
    }
}
