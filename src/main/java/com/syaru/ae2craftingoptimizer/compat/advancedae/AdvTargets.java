package com.syaru.ae2craftingoptimizer.compat.advancedae;

import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.target.KeptTargets;
import com.syaru.ae2craftingoptimizer.runtime.target.SlotRooms;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetCells;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetPlace;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetSpaces;
import java.util.Arrays;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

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
    private final Faces faces = new Faces(6 * FACES);
    private final KeptTargets kept = new KeptTargets(6 * FACES);
    private long stamp = Long.MIN_VALUE;
    private int count;
    private boolean machine;

    /**
     * These targets for server tick {@code tick}, resolved now if they are older or one of their blocks was removed.
     */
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
                add(port, side);
            }
        }
        return this;
    }

    private void add(AdvDirectionalPort port, Direction side) {
        BlockEntity beside = port.aco$beside(side);
        PatternProviderTarget target = adapter(port, side, null, beside);
        if (target != null && count < sides.length) {
            sides[count] = side;
            faces.remember(count * FACES + DEFAULT, target, beside, side.getOpposite());
            count++;
        }
    }

    /** {@code findAdapter(side, face)}, or the adapter it gave before where it would find the same ({@link KeptTargets}). */
    private PatternProviderTarget adapter(AdvDirectionalPort port, Direction side, Direction face, BlockEntity beside) {
        if (beside == null || beside.getLevel() == null) {
            return port.aco$adapter(side, face);
        }
        int slot = side.ordinal() * FACES + (face == null ? DEFAULT : face.ordinal());
        KeptTargets.Kept last = kept.at(slot, beside.getLevel());
        if (last != null) {
            return last.target();
        }
        PatternProviderTarget target = port.aco$adapter(side, face);
        kept.keep(slot, new TargetPlace(beside.getLevel(), beside.getBlockPos(), face == null ? side.getOpposite() : face, beside),
                target, () -> port.aco$adapter(side, face));
        return target;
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

    /** How much one item slot of that face takes ({@link SlotRooms}). */
    public SlotRooms rooms(AdvDirectionalPort port, int index, Direction face) {
        return faces.spaces.rooms(slot(port, index, face));
    }

    /** The slot of face {@code face} of target {@code index}, its target looked up once per tick. */
    private int slot(AdvDirectionalPort port, int index, Direction face) {
        int slot = index * FACES + (face == null ? DEFAULT : face.ordinal());
        if (!faces.looked(slot)) {
            Direction side = sides[index];
            Direction named = face == null ? side.getOpposite() : face;
            BlockEntity beside = port.aco$beside(side);
            faces.remember(slot, adapter(port, side, face, beside), beside, named);
        }
        return slot;
    }

    /**
     * The faces of an AdvancedAE provider's targets in one tick ({@link AdvTargets}), each looked up once: the target
     * {@code findAdapter(side, face)} gives, and the space of that face ({@link TargetSpaces}: what AdvancedAE's target
     * cache inserts into, its block on the side, the named face or, for the default, the side facing the provider).
     */
    private static final class Faces {
        private final PatternProviderTarget[] targets;
        private final TargetSpaces spaces;
        private long looked;

        Faces(int slots) {
            this.targets = new PatternProviderTarget[slots];
            this.spaces = new TargetSpaces(slots);
        }

        void clear() {
            Arrays.fill(targets, null);
            spaces.clear();
            looked = 0L;
        }

        /** Whether a block a face was looked up on was removed since ({@link TargetSpaces#anyRemoved}). */
        boolean anyRemoved() {
            return spaces.anyRemoved();
        }

        boolean looked(int slot) {
            return (looked & 1L << slot) != 0L;
        }

        /**
         * Remembers slot {@code slot}: its target, and face {@code face} of {@code block} for its space (without a
         * block, the target's own view of it, {@link TargetCells#of}).
         */
        void remember(int slot, PatternProviderTarget target, BlockEntity block, Direction face) {
            targets[slot] = target;
            if (target != null && block != null) {
                spaces.lookUp(slot, block, face);
            } else {
                spaces.keep(slot, TargetCells.of(target));
            }
            looked |= 1L << slot;
        }

        PatternProviderTarget target(int slot) {
            return targets[slot];
        }

        TargetCells cells(int slot) {
            return spaces.cells(slot);
        }
    }
}
