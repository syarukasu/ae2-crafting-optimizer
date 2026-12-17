package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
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
