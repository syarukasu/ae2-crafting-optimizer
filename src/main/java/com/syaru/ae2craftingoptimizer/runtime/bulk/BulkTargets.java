package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.target.SlotRooms;
import com.syaru.ae2craftingoptimizer.runtime.target.SplitTarget;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetCells;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetSpaces;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * A pattern provider's push targets, resolved once per server tick: for each active side, in AE2's
 * side order, the adapter AE2's {@code pushPattern} would push into. A side facing a crafting machine
 * ({@code ICraftingMachine}) is one of the provider's {@link Machines}: AE2's assembler that accepts plans is passed
 * over, as AE2's push passes it over for a processing pattern; any other machine keeps the provider on AE2's push.
 */
public final class BulkTargets {
    private static final int SIDES = 6;
    /** As the provider finds them: one some crafts go into several tanks of is a {@link SplitTarget}. */
    private final PatternProviderTarget[] targets = new PatternProviderTarget[SIDES];
    private final Direction[] sides = new Direction[SIDES];
    private int count;
    private long stamp = Long.MIN_VALUE;
    private final Machines machines = new Machines();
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

    /** Whether a craft of {@code details} goes into several tanks of a target, which the provider's own push does. */
    public boolean splits(IPatternDetails details) {
        for (int i = 0; i < count; i++) {
            if (SplitTarget.splits(targets[i], details)) {
                return true;
            }
        }
        return false;
    }

    /** What is known of target {@code index}'s space. */
    public TargetCells cells(int index) {
        return spaces.cells(index);
    }

    /** How much one item slot of target {@code index} takes. */
    public SlotRooms rooms(int index) {
        return spaces.rooms(index);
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

    /** AE2's own adapter of target {@code index}. */
    public PatternProviderTarget target(int index) {
        return SplitTarget.plain(targets[index]);
    }

    public Direction side(int index) {
        return sides[index];
    }

    /**
     * The crafting machines ({@code ICraftingMachine}) beside a pattern provider, as its push of the tick found them. AE2's
     * {@code pushPattern} asks a machine first, on every copy: one that accepts plans takes the copy or is passed over, and
     * one that does not is pushed into as an inventory. AE2's own molecular assembler only takes its crafting patterns and
     * does nothing when it refuses ({@code MolecularAssemblerBlockEntity.pushPattern}), so for a processing pattern it
     * stands for no target while it accepts plans and for its inventory while it does not; its {@code acceptsPlans} reads
     * its pattern slot only, which no push touches. Any other machine may take the copy, or change its answer as copies go
     * into the provider's other targets ({@code ProviderModesFixture}): a bulk push cannot stand for it.
     */
    private static final class Machines {
        private static final int SIDES = 6;
        private static final String ASSEMBLER = "appeng.blockentity.crafting.MolecularAssemblerBlockEntity";
        private static final boolean ASSEMBLER_VETOED = ForeignMixins.classVetoed(ASSEMBLER);
        private final ICraftingMachine[] machines = new ICraftingMachine[SIDES];
        private int count;
        /** The machines (bit per index) that accepted plans when found. */
        private int accepting;
        private boolean foreign;

        void clear() {
            for (int i = 0; i < count; i++) {
                machines[i] = null;
            }
            count = 0;
            accepting = 0;
            foreign = false;
        }

        /** Records {@code machine}; whether AE2's push passes over its side for a processing pattern (it accepts plans). */
        boolean add(ICraftingMachine machine) {
            return add(machine, plainAssembler(machine));
        }

        /** Records {@code machine}, which refuses a processing pattern without a trace ({@code refuses}) or may not. */
        boolean add(ICraftingMachine machine, boolean refuses) {
            boolean accepts = machine.acceptsPlans();
            if (count < SIDES) {
                accepting |= accepts ? 1 << count : 0;
                machines[count++] = machine;
            }
            foreign |= !refuses;
            return accepts;
        }

        /** Whether every machine still gives the answer it gave when found. */
        boolean unchanged() {
            for (int i = 0; i < count; i++) {
                if (machines[i].acceptsPlans() != ((accepting & 1 << i) != 0)) {
                    return false;
                }
            }
            return true;
        }

        /** Whether a machine other than AE2's own assembler is beside the provider. */
        boolean foreign() {
            return foreign;
        }

        private static boolean plainAssembler(ICraftingMachine machine) {
            return ASSEMBLER.equals(machine.getClass().getName()) && !ASSEMBLER_VETOED;
        }
    }
}
