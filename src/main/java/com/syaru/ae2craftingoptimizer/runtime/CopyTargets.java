package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEItemKey;
import appeng.helpers.patternprovider.PatternProviderTarget;

/**
 * What one push of whole copies of {@link CopyInputs} learns of its targets, target by target: the space each declares
 * or whose tanks are read ({@link TankRooms}), and what a first copy into a target showed of keys sharing its space
 * ({@link TankSizes}). It belongs to the push (a provider's bulk push, an AdvancedAE batch), not to the copy: the copy
 * is the same for every target, and each push starts knowing nothing ({@link #reset}).
 */
public final class CopyTargets {
    private final CopyInputs inputs;
    private final TankSizes tanks = new TankSizes();
    private final TankRooms rooms = new TankRooms();

    /** What the pushes of copies of {@code inputs} learn of their targets. */
    public CopyTargets(CopyInputs inputs) {
        this.inputs = inputs;
    }

    /** The copy whose targets these are. */
    public CopyInputs inputs() {
        return inputs;
    }

    /** A push begins: no target measured or read yet. */
    public void reset() {
        tanks.reset(inputs.size());
        rooms.reset();
    }

    /**
     * Looks at target {@code target}'s space ({@link TargetCells}) before its next chunk, once: what it declares, or its
     * tanks read once for the copy's tank keys ({@link TankRooms}). {@link #jointCopies} and {@link #capped} of that
     * target then go by it.
     */
    public void space(int target, TargetCells cells) {
        rooms.look(target, cells, inputs);
    }

    /**
     * The chunk of target {@code target} of {@code joint} copies all keys fit: one copy where the target may not take
     * more at once exactly as AE2's push per copy (an ME storage and keys of several types, a target whose first copy
     * is still to be checked or that showed other than it read), else {@code joint}.
     */
    public long capped(int target, long joint) {
        return rooms.cap(target, joint, inputs);
    }

    /** Whether the next copy into target {@code target} is its first, checked by {@link #beforeCopy}/{@link #afterCopy}. */
    public boolean verifying(int target) {
        return rooms.pending(target);
    }

    /** Reads the target's tanks just before its first copy. */
    public void beforeCopy(TargetCells cells) {
        rooms.before(cells, inputs);
    }

    /** Checks target {@code target} after its first copy went in: trusted for batches, or one copy at a time. */
    public void afterCopy(int target, TargetCells cells, PatternProviderTarget sim) {
        rooms.after(target, cells, sim, inputs);
    }

    /**
     * The whole copies of key {@code index} sure to fit on target {@code target} beside the other keys of its
     * type, of {@code fit}, what the target takes of it alone (SIMULATE, which does not fill the target). A key
     * alone of its type has the target to itself. Items of one type share the target's free slots: each key is
     * sure of an equal share of the whole free stacks, none when there are fewer such stacks than keys (room left in a
     * key's own part-filled stack is not counted: AE2's insert fills a target's slots in slot order, so an empty slot
     * before that stack can take the key first and leave another key short). Other types share tanks or buffers whose
     * bounds a simulation does not show: until one whole copy went into the target ({@code seated}) at most one copy,
     * which a machine with one tank queues in part as AE2's push does. That copy shows the space ({@link #measured}): a
     * shared budget is divided among the keys of the type; anything else (tanks, whose room a fit does not tell apart
     * from the room another key may take): one copy at a time. A target's tanks are read instead where its handler
     * shows them ({@link #space}). A target that declares room of its own per key ({@link TargetCells#INDEPENDENT})
     * gives every key its whole fit; a target whose tanks were read gives a tank key the room no other key of the copy
     * can take.
     */
    public long jointCopies(int target, int index, long fit, boolean seated) {
        long amount = inputs.amount(index);
        int same = inputs.sameType(index);
        if (same == 1 || fit <= 0L || rooms.independent(target)) {
            return Math.max(fit, 0L) / amount;
        }
        if (inputs.key(index) instanceof AEItemKey item) {
            long stack = CopyInputs.stackSize(item);
            return fit / stack / same * stack / amount;
        }
        return shareOfType(target, index, fit, seated) / amount;
    }

    /**
     * What key {@code index} (not an item) surely takes of {@code fit} beside the other keys of its type: the room no
     * other key can take where the target's tanks were read ({@link TankRooms}), else as its first copy measured.
     */
    private long shareOfType(int target, int index, long fit, boolean seated) {
        if (rooms.reads(target, index, inputs)) {
            return Math.min(fit, rooms.room(index));
        }
        long tank = seated ? tanks.size(target, inputs.leader(index)) : TankSizes.UNKNOWN;
        return tank < 0L ? Math.min(inputs.amount(index), fit) : fit / inputs.sameType(index);
    }

    /**
     * One copy of key {@code index} went into target {@code target}; {@code before} was {@link CopyInputs#partnerFit}
     * just before. The partner's drop tells the space: the copy exactly (one shared budget, as an ME storage, or no
     * bound at all); anything else is tanks ({@link TankSizes#UNKNOWN}): a drop of a whole tank the partner could have
     * used does not tell how much of the partner's fit is room of its own tanks, so a fit cannot be shared out safely
     * (3.0.2: tanks of 27,000, oil in two of them, water and oil by 250: a share by tank size queued 12,759 of oil
     * where AE2's push per copy queues nothing).
     */
    public void measured(int target, int index, long before, PatternProviderTarget partner) {
        if (before < 0L) {
            return;
        }
        long delta = before - inputs.partnerFit(index, partner);
        long amount = inputs.amount(index);
        tanks.record(target, inputs.leader(index), delta == amount || before == Long.MAX_VALUE ? 0L
                : TankSizes.UNKNOWN);
    }

    /** Whether a copy into target {@code target} showed tanks of a size not seen for the type of {@code index}. */
    public boolean unseen(int target, int index) {
        return !rooms.overrides(target) && tanks.size(target, inputs.leader(index)) == TankSizes.UNKNOWN;
    }
}
