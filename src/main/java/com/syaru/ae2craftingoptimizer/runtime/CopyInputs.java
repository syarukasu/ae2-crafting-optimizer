package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;

/**
 * One copy of a push's inputs as a provider receives them: each key once, with its amount summed over
 * the input slots, in the order the keys first appear. A bulk push inserts {@code copies} times these
 * amounts at once ({@link ProviderBulk}); the content equals that of {@code copies} pushes of AE2's
 * per-slot inputs.
 */
public final class CopyInputs {
    private final ObjectArrayList<AEKey> keys = new ObjectArrayList<>();
    private final LongArrayList amounts = new LongArrayList();
    private final IntArrayList ids = new IntArrayList();
    private long largest;
    private final TankSizes tanks = new TankSizes();
    private final TankRooms rooms = new TankRooms();

    /** Forgets the keys of the copy before. */
    public void clear() {
        keys.clear();
        amounts.clear();
        ids.clear();
        largest = 0L;
        tanks.reset(0);
        rooms.reset();
    }

    /** A push begins: no tank of any target measured yet. */
    public void resetTanks() {
        tanks.reset(keys.size());
        rooms.reset();
    }

    /**
     * Looks at target {@code target}'s space ({@link TargetCells}) before its next chunk, once: what it declares, or its
     * tanks read once for the copy's fluid keys ({@link TankRooms}). {@link #jointCopies} and {@link #capped} of that
     * target then go by it.
     */
    public void space(int target, TargetCells cells) {
        rooms.look(target, cells, this);
    }

    /**
     * The chunk of target {@code target} of {@code joint} copies all keys fit: one copy where the target may not take
     * more at once exactly as AE2's push per copy (an ME storage and keys of several types, a target whose first copy
     * is still to be checked or that showed other than it read), else {@code joint}.
     */
    public long capped(int target, long joint) {
        return rooms.cap(target, joint, this);
    }

    /** Whether the next copy into target {@code target} is its first, checked by {@link #beforeCopy}/{@link #afterCopy}. */
    public boolean verifying(int target) {
        return rooms.pending(target);
    }

    /** Reads target {@code target}'s tanks just before its first copy. */
    public void beforeCopy(TargetCells cells) {
        rooms.before(cells, this);
    }

    /** Checks target {@code target} after its first copy went in: trusted for batches, or one copy at a time. */
    public void afterCopy(int target, TargetCells cells, PatternProviderTarget sim) {
        rooms.after(target, cells, sim, this);
    }

    /** Adds {@code amount} (positive) of {@code key} to the copy. */
    public void add(AEKey key, long amount) {
        add(key, amount, -1, keys.indexOf(key));
    }

    /** Earlier slots' row for this dense id, or -1 on its first appearance. */
    public int indexOfId(int id) {
        return ids.indexOf(id);
    }

    /** Reuse the lookup that checked the remaining stock for this input slot. */
    public void add(AEKey key, long amount, int id, int index) {
        if (index < 0) {
            keys.add(key);
            amounts.add(amount);
            ids.add(id);
            largest = Math.max(largest, amount);
            return;
        }
        long sum = amounts.getLong(index) + amount;
        amounts.set(index, sum);
        largest = Math.max(largest, sum);
    }

    public int size() {
        return keys.size();
    }

    public AEKey key(int index) {
        return keys.get(index);
    }

    public long amount(int index) {
        return amounts.getLong(index);
    }

    public int keyId(int index) {
        return ids.getInt(index);
    }

    /** The most copies whose every amount still fits a long: a push never asks for more. */
    public long maxCopies() {
        return largest <= 0L ? 0L : Long.MAX_VALUE / largest;
    }

    /**
     * What to ask a target to take of key {@code index} (SIMULATE) to learn whether {@code ask} copies fit
     * beside the other keys of its type: {@code ask} copies for each of them, and for items in whole stacks,
     * as {@link #jointCopies} counts whole free stacks.
     */
    public long request(int index, long ask) {
        int same = sameType(index);
        long need = AmountMath.saturatingMultiply(ask, amount(index));
        if (same > 1 && key(index) instanceof AEItemKey item) {
            long stack = stackSize(item);
            need = AmountMath.saturatingMultiply(need / stack + (need % stack == 0L ? 0L : 1L), stack);
        }
        return AmountMath.saturatingMultiply(need, same);
    }

    /**
     * The whole copies of key {@code index} sure to fit on target {@code target} beside the other keys of its
     * type, of {@code fit}, what the target takes of it alone (SIMULATE, which does not fill the target). A key
     * alone of its type has the target to itself. Items of one type share the target's free slots: each key is
     * sure of an equal share of the whole free stacks, none when there are fewer such stacks than keys. Other
     * types share tanks or buffers whose bounds a simulation does not show: until one whole copy went into the
     * target ({@code seated}) at most one copy, which a machine with one tank queues in part as AE2's push does.
     * That copy shows the space ({@link #measured}): a shared budget is divided among the keys of the type; anything
     * else (tanks, whose room a fit does not tell apart from the room another key may take): one copy at a time. A
     * target's tanks are read instead where its fluid handler shows them ({@link #space}). A target that
     * declares room of its own per key ({@link TargetCells#INDEPENDENT}) gives every key its whole fit; a target
     * whose tanks were read ({@link #space}) gives a fluid key the room no other key of the copy can take.
     */
    public long jointCopies(int target, int index, long fit, boolean seated) {
        long amount = amount(index);
        if (sameType(index) == 1 || fit <= 0L || rooms.independent(target)) {
            return Math.max(fit, 0L) / amount;
        }
        if (key(index) instanceof AEItemKey item) {
            long stack = stackSize(item);
            return fit / stack / sameType(index) * stack / amount;
        }
        return shareOfType(target, index, fit, seated) / amount;
    }

    /**
     * What key {@code index} (not an item) surely takes of {@code fit} beside the other keys of its type: the room no
     * other key can take where the target's tanks were read ({@link TankRooms}), else as its first copy measured.
     */
    private long shareOfType(int target, int index, long fit, boolean seated) {
        if (rooms.reads(target, index, this)) {
            return Math.min(fit, rooms.room(index));
        }
        long tank = seated ? tanks.size(target, leader(index)) : TankSizes.UNKNOWN;
        return tank < 0L ? Math.min(amount(index), fit) : fit / sameType(index);
    }

    /**
     * The key of the type of {@code index} its probe copy is measured against, for a type other than items with
     * more than one key: the type's first other key; else -1.
     */
    public int partner(int index) {
        if (sameType(index) == 1 || key(index) instanceof AEItemKey) {
            return -1;
        }
        Object type = keys.get(index).getType();
        int other = 0;
        while (other == index || keys.get(other).getType() != type) {
            other++;
        }
        return other;
    }

    /** What {@code partner} takes of the partner key of {@code index} now (SIMULATE); -1 when none is measured. */
    public long partnerFit(int index, PatternProviderTarget partner) {
        int other = partner == null ? -1 : partner(index);
        return other < 0 ? -1L : Math.max(0L, partner.insert(key(other), Long.MAX_VALUE, Actionable.SIMULATE));
    }

    /**
     * One copy of key {@code index} went into target {@code target}; {@code before} was {@link #partnerFit} just
     * before. The partner's drop tells the space: the copy exactly (one shared budget, as an ME storage, or no bound
     * at all); anything else is tanks ({@link TankSizes#UNKNOWN}): a drop of a whole tank the partner could have used
     * does not tell how much of the partner's fit is room of its own tanks, so a fit cannot be shared out safely
     * (3.0.2: tanks of 27,000, oil in two of them, water and oil by 250: a share by tank size queued 12,759 of oil
     * where AE2's push per copy queues nothing).
     */
    public void measured(int target, int index, long before, PatternProviderTarget partner) {
        if (before < 0L) {
            return;
        }
        long delta = before - partnerFit(index, partner);
        long amount = amount(index);
        tanks.record(target, leader(index), delta == amount || before == Long.MAX_VALUE ? 0L : TankSizes.UNKNOWN);
    }

    /** Whether a copy into target {@code target} showed tanks of a size not seen for the type of {@code index}. */
    public boolean unseen(int target, int index) {
        return !rooms.overrides(target) && tanks.size(target, leader(index)) == TankSizes.UNKNOWN;
    }

    /** The first key of the type of {@code index}. */
    private int leader(int index) {
        Object type = keys.get(index).getType();
        int first = 0;
        while (keys.get(first).getType() != type) {
            first++;
        }
        return first;
    }

    private static long stackSize(AEItemKey item) {
        return Math.max(1, item.getMaxStackSize());
    }

    /** How many key types the copy holds. */
    public int types() {
        int types = 0;
        for (int i = 0; i < keys.size(); i++) {
            types += leader(i) == i ? 1 : 0;
        }
        return types;
    }

    /** How many keys of the copy share {@code index}'s key type (itself included). */
    public int sameType(int index) {
        int count = 0;
        Object type = keys.get(index).getType();
        for (int i = 0; i < keys.size(); i++) {
            count += keys.get(i).getType() == type ? 1 : 0;
        }
        return count;
    }
}
