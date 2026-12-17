package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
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

    /** Forgets the keys of the copy before. */
    public void clear() {
        keys.clear();
        amounts.clear();
        ids.clear();
        largest = 0L;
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
     * The whole copies of key {@code index} sure to fit beside the other keys of its type, of {@code fit},
     * what the target takes of it alone (SIMULATE, which does not fill the target). A key alone of its type
     * has the target to itself. Items of one type share the target's free slots: each key is sure of an
     * equal share of the whole free stacks, none when there are fewer such stacks than keys (one empty
     * slot, two items). Other types share tanks or buffers whose bounds a simulation does not show: until
     * one whole copy went into this target ({@code seated}: each key then sits in a tank or storage of its
     * own) at most one copy, which a machine with one tank queues in part as AE2's push does; after it, the
     * fit divided among the keys of the type.
     */
    public long jointCopies(int index, long fit, boolean seated) {
        int same = sameType(index);
        long amount = amount(index);
        if (same == 1 || fit <= 0L) {
            return Math.max(fit, 0L) / amount;
        }
        if (key(index) instanceof AEItemKey item) {
            long stack = stackSize(item);
            return fit / stack / same * stack / amount;
        }
        return seated ? fit / same / amount : Math.min(1L, fit / amount);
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
