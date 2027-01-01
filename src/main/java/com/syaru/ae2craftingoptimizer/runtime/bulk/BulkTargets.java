package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.Changes;
import com.syaru.ae2craftingoptimizer.runtime.target.ItemSlots;
import com.syaru.ae2craftingoptimizer.runtime.target.KeptTargets;
import com.syaru.ae2craftingoptimizer.runtime.target.SideState;
import com.syaru.ae2craftingoptimizer.runtime.target.SlotRooms;
import com.syaru.ae2craftingoptimizer.runtime.target.SplitTarget;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetCells;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetPlace;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetSpaces;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * A pattern provider's push targets, resolved once per server tick: for each active side, in AE2's
 * side order, the adapter AE2's {@code pushPattern} would push into. A side facing a crafting machine
 * ({@code ICraftingMachine}) is one of the provider's {@link SideMachines}: AE2's assembler that accepts plans is passed
 * over, as AE2's push passes it over for a processing pattern; any other machine keeps the provider on AE2's push.
 */
public final class BulkTargets {
    private static final int SIDES = 6;
    private final ObjectArrayList<Target> targets = new ObjectArrayList<>(SIDES);
    private long stamp = Long.MIN_VALUE;
    private final SideMachines machines = new SideMachines();
    private final TargetSpaces spaces = new TargetSpaces(SIDES);
    /** Per side, the adapter of the machine beside. */
    private final KeptTargets kept = new KeptTargets(SIDES);
    private final SidesSeen seen = new SidesSeen();

    /**
     * One target as the provider finds it: one some crafts go into several tanks of is a {@link SplitTarget}.
     */
    private static final class Target {
        private final Direction side;
        private final PatternProviderTarget found;
        /** A machine that stands from tick to tick and answers alike for any amount, else null. */
        private final KeptTargets.Kept held;
        /** Whether its space was last read in an earlier tick. */
        private boolean unread;

        Target(Direction side, PatternProviderTarget found, KeptTargets.Kept held) {
            this.side = side;
            this.found = found;
            this.held = held;
        }

        SideState state() {
            return held.state();
        }
    }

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
        targets.clear();
        seen.begin();
        machines.clear();
        spaces.clear();
        stamp = tick;
    }

    /** What the provider found on its sides last. */
    SidesSeen seen() {
        return seen;
    }

    /**
     * Whether the targets resolved last still stand, each the adapter kept for its side and no other side to push into: they
     * are then those of server tick {@code tick}, what was read of them in the tick before forgotten.
     */
    boolean again(ProviderAccess access, Level level, BlockPos host, long tick) {
        if (!seen.standIn(tick, access, level, host)) {
            return false;
        }
        for (int i = 0; i < targets.size(); i++) {
            Target target = targets.get(i);
            KeptTargets.Kept last = kept.at(target.side.ordinal(), level);
            if (last == null || last != target.held) {
                return false;
            }
            target.unread = true;
        }
        stamp = tick;
        return true;
    }

    /**
     * Whether no target takes any of a copy of {@code inputs}: each has no room left for one of its keys, the one it took none
     * of last asked about first.
     */
    boolean full(CopyInputs inputs) {
        boolean full = seen.whole();
        for (int i = 0; i < targets.size() && full; i++) {
            full = full(i, inputs);
        }
        return full;
    }

    private boolean full(int index, CopyInputs inputs) {
        int last = inputs.indexOf(refused(index));
        boolean none = last >= 0 && noRoom(index, inputs.key(last));
        for (int key = 0; key < inputs.size() && !none; key++) {
            none = key != last && noRoom(index, inputs.key(key));
        }
        return none;
    }

    /** Every target was full in tick {@code tick}. */
    void mark(FullMark mark, long tick) {
        mark.begin(targets.size());
        for (int i = 0; i < targets.size(); i++) {
            mark.note(i, targets.get(i).held, refused(i));
        }
        mark.from(tick);
    }

    /** A target that is its own view of its space, or {@link TargetCells#NONE} ({@link TargetCells#of}). */
    public void add(Direction side, PatternProviderTarget target) {
        if (targets.size() < SIDES) {
            spaces.keep(targets.size(), TargetCells.of(target));
            targets.add(new Target(side, target, null));
        }
    }

    /** A target whose space is looked up on face {@code face} of {@code block} ({@link TargetSpaces}). */
    public void add(Direction side, PatternProviderTarget target, BlockEntity block, Direction face) {
        if (targets.size() < SIDES) {
            spaces.lookUp(targets.size(), block, face);
            targets.add(new Target(side, target, null));
        }
    }

    /** Adds a target that stands from tick to tick. */
    void add(Direction side, KeptTargets.Kept target) {
        if (targets.size() < SIDES) {
            spaces.lookUp(targets.size(), target.block(), side.getOpposite(), target.state().slots());
            targets.add(new Target(side, target.target(), target));
        }
    }

    /** Adds the adapter kept for {@code side} where a look-up would find the same ({@link KeptTargets}); whether it does. */
    boolean addKept(Direction side, Level level) {
        KeptTargets.Kept last = kept.at(side.ordinal(), level);
        if (last != null) {
            add(side, last);
        }
        return last != null;
    }

    /** Adds the adapter just looked up on {@code side}, kept from now on if the machine there tells of its changes; whether it is. */
    boolean addFound(Direction side, TargetPlace place, PatternProviderTarget target, Supplier<PatternProviderTarget> look) {
        KeptTargets.Kept now = kept.keep(side.ordinal(), place, target, look);
        if (now == null) {
            add(side, target, place.block(), place.face());
        } else {
            add(side, now);
        }
        return now != null;
    }

    /** The adapter kept for {@code side} if it still stands and is good for any push, else null. */
    PatternProviderTarget kept(Direction side, Level level) {
        KeptTargets.Kept last = kept.at(side.ordinal(), level);
        return last == null || last.target() instanceof SplitTarget ? null : last.target();
    }

    /** Whether a craft of {@code details} goes into several tanks of a target, which the provider's own push does. */
    public boolean splits(IPatternDetails details) {
        for (int i = 0; i < targets.size(); i++) {
            if (SplitTarget.splits(targets.get(i).found, details)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The adapter found on {@code side} in this tick, for the provider's own push of the tick; null where it is to look
     * itself: without one, with its block gone since, or with one made for a single push ({@link SplitTarget}).
     */
    PatternProviderTarget found(Direction side) {
        for (int i = 0; i < targets.size(); i++) {
            Target target = targets.get(i);
            if (target.side == side) {
                return target.found instanceof SplitTarget || spaces.anyRemoved() ? null : target.found;
            }
        }
        return null;
    }

    /** Whether target {@code index} is a machine whose answer for some of a key tells whether it takes any. */
    boolean known(int index) {
        return targets.get(index).held != null;
    }

    /** The item slots of target {@code index}, or null. */
    ItemSlots slots(int index) {
        return known(index) ? targets.get(index).state().slots() : null;
    }

    /** Whether target {@code index} keeps items, fluids and chemicals in places of their own. */
    boolean typesApart(int index) {
        return known(index) && targets.get(index).state().typesApart();
    }

    /**
     * Whether what each target takes of a copy of {@code inputs} is told by what it holds alone: a machine known to keep each
     * type of keys in places of its own, none of which another target shows; keys of one type are items in known slots, or in
     * tanks of their own by now.
     */
    boolean own(CopyInputs inputs) {
        boolean types = !inputs.onePerType();
        for (int i = 0; i < targets.size(); i++) {
            if (!known(i) || !typesApart(i) && inputs.size() > 1 || sharesSpace(i) || types && !parted(i, inputs)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a target before target {@code index} may show its slots and tanks too. */
    private boolean sharesSpace(int index) {
        Changes changes = index == 0 ? null : targets.get(index).state().changes();
        for (int i = 0; i < index; i++) {
            Changes others = targets.get(i).state().changes();
            if (changes == null || others == null || changes == others) {
                return true;
            }
        }
        return false;
    }

    private boolean parted(int index, CopyInputs inputs) {
        boolean parted = slots(index) != null;
        for (int key = 0; key < inputs.size() && parted; key++) {
            boolean shares = !(inputs.key(key) instanceof AEItemKey) && inputs.sameType(key) > 1;
            parted = !shares || targets.get(index).state().seated(inputs.key(key));
        }
        return parted;
    }

    /** What target {@code index}, a {@link #known} one, holds leaves no more room than this for {@code key}. */
    long room(int index, AEKey key) {
        return targets.get(index).state().room(key);
    }

    /** Whether target {@code index} is known to have no room left for {@code key}, told from what it holds. */
    boolean noRoom(int index, AEKey key) {
        boolean none = known(index) && room(index, key) <= 0L;
        if (none) {
            refused(index, key, true);
        }
        return none;
    }

    /** The key target {@code index} took none of when it was asked last, or null: asked first, it mostly answers for all. */
    AEKey refused(int index) {
        return seen.refused(side(index));
    }

    /** Target {@code index} took none of {@code key} (null: some of every key), for want of room alone if {@code brimful}. */
    void refused(int index, AEKey key, boolean brimful) {
        seen.refused(side(index), key, brimful);
    }

    /** Whether target {@code index} took none of {@link #refused} for want of room alone. */
    boolean brimful(int index) {
        return seen.brimful(side(index));
    }

    /** What is known of target {@code index}'s space. */
    public TargetCells cells(int index) {
        read(index);
        return spaces.cells(index);
    }

    /** How much one item slot of target {@code index} takes. */
    public SlotRooms rooms(int index) {
        read(index);
        return spaces.rooms(index);
    }

    /** Something goes into target {@code index}: what was read of its slots is forgotten. */
    void filled(int index) {
        if (!targets.get(index).unread) {
            spaces.rooms(index).filled();
        }
    }

    /** Target {@code index}, kept from an earlier tick, is read anew where its space is asked about. */
    private void read(int index) {
        Target target = targets.get(index);
        if (target.unread) {
            target.unread = false;
            spaces.lookUp(index, target.held.block(), target.side.getOpposite(), target.state().slots());
        }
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
        return targets.size();
    }

    /** AE2's own adapter of target {@code index}. */
    public PatternProviderTarget target(int index) {
        return SplitTarget.plain(targets.get(index).found);
    }

    public Direction side(int index) {
        return targets.get(index).side;
    }
}
