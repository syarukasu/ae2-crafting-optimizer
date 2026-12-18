package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.function.IntFunction;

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
    /** This probe's SIMULATE answer and request per key, pairwise ({@link #probed}). */
    private final LongArrayList probes = new LongArrayList();

    /** Forgets the keys of the copy before. */
    public void clear() {
        keys.clear();
        amounts.clear();
        ids.clear();
        probes.clear();
        largest = 0L;
        tanks.reset(0);
    }

    /** A push begins: no tank of any target measured yet. */
    public void resetTanks() {
        tanks.reset(keys.size());
    }

    /** Key {@code index} was asked for {@code request} (SIMULATE) and fits {@code fit}: the probe of a chunk. */
    public void probed(int index, long fit, long request) {
        while (probes.size() < 2 * keys.size()) {
            probes.add(0L);
        }
        probes.set(2 * index, fit);
        probes.set(2 * index + 1, request);
    }

    /** What key {@code index} fits in the current probe. */
    long fit(int index) {
        return probes.getLong(2 * index);
    }

    /** What key {@code index} was asked for in the current probe. */
    long requested(int index) {
        return probes.getLong(2 * index + 1);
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
     * The whole copies of key {@code index} sure to fit on target {@code target} beside the other keys of its type,
     * from this probe ({@link #probed}: each key alone, SIMULATE). A key alone of its type has the target to itself.
     * Items share the free slots: an equal share of the whole free stacks each, none with fewer stacks than keys.
     * Other types: when the target's tanks ({@code views}, by key) prove the keys keep to their own space
     * ({@link TankModel}), each key's whole fit; else, until a measured copy went in ({@code seated}), one copy, which
     * measures the space ({@link #measured}); a shared budget is divided among the keys; tanks of size {@code T}: an
     * empty tank adds {@code T} to every key's fit, so at most {@code E = fit / T} are empty, and each key keeps clear
     * of all but its {@code E / same} of them ({@code fit - (E - E / same) T}); tanks of a size no copy showed yet:
     * one copy at a time, each measured again. A key whose reported tanks agree may always fill the free space of the
     * tanks that hold it, where no other key goes ({@link TankModel#ownSpace}).
     */
    public long jointCopies(int target, int index, boolean seated, IntFunction<TankView> views) {
        int same = sameType(index);
        long fit = fit(index);
        long amount = amount(index);
        if (same == 1 || fit <= 0L) {
            return Math.max(fit, 0L) / amount;
        }
        if (key(index) instanceof AEItemKey item) {
            long stack = stackSize(item);
            return fit / stack / same * stack / amount;
        }
        return sharedCopies(target, index, seated, views);
    }

    private long sharedCopies(int target, int index, boolean seated, IntFunction<TankView> views) {
        long fit = fit(index);
        long amount = amount(index);
        if (TankModel.independent(this, index, views)) {
            return fit / amount;
        }
        long tank = seated ? tanks.size(target, leader(index)) : TankSizes.UNKNOWN;
        long measured = tank < 0L ? Math.min(1L, fit / amount) : share(fit, sameType(index), tank) / amount;
        return Math.max(measured, Math.max(0L, TankModel.ownSpace(this, index, views)) / amount);
    }

    /**
     * Of {@code fit}, what one of {@code same} keys sharing a target surely takes: an equal share of a shared
     * budget ({@code tank} 0); of tanks of size {@code tank}, also no more than keeps clear of all but its share of
     * the empty tanks there may be ({@code fit / tank} at most, as each adds a tank to every key's fit).
     */
    private static long share(long fit, int same, long tank) {
        long share = fit / same;
        if (tank == 0L) {
            return share;
        }
        long empty = fit / tank;
        return Math.min(share, Math.max(0L, fit - AmountMath.saturatingMultiply(empty - empty / same, tank)));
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
     * at all), more (the copy took a whole tank the partner could have used: the drop is the tank size), less (the
     * copy went into a tank of its own key: tanks of a size not seen).
     */
    public void measured(int target, int index, long before, PatternProviderTarget partner) {
        if (before < 0L) {
            return;
        }
        long delta = before - partnerFit(index, partner);
        long amount = amount(index);
        long space = delta > amount ? delta : TankSizes.UNKNOWN;
        tanks.record(target, leader(index), delta == amount || before == Long.MAX_VALUE ? 0L : space);
    }

    /** Whether a copy into target {@code target} showed tanks of a size not seen for the type of {@code index}. */
    public boolean unseen(int target, int index) {
        return tanks.size(target, leader(index)) == TankSizes.UNKNOWN;
    }

    /** Whether target {@code target} has tanks of a size not seen for any key type of the copy: measure again. */
    public boolean unseenAny(int target) {
        for (int i = 0; i < keys.size(); i++) {
            if (unseen(target, i)) {
                return true;
            }
        }
        return false;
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
