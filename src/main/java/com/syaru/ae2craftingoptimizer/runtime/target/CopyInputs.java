package com.syaru.ae2craftingoptimizer.runtime.target;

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
 * amounts at once ({@code ProviderBulk}); the content equals that of {@code copies} pushes of AE2's
 * per-slot inputs. The copy only holds its keys and their types ({@link KeyTypes}, each a lookup); what a push learns
 * of its targets is the push's own ({@link CopyTargets}).
 */
public final class CopyInputs {
    private final ObjectArrayList<AEKey> keys = new ObjectArrayList<>();
    private final LongArrayList amounts = new LongArrayList();
    private final IntArrayList ids = new IntArrayList();
    private final KeyTypes types = new KeyTypes();
    private long largest;
    /** A key's amount summed over its slots went past a long: no whole copy can be told, none is pushed in bulk. */
    private boolean overflow;

    /** Forgets the keys of the copy before. */
    public void clear() {
        keys.clear();
        amounts.clear();
        ids.clear();
        types.clear();
        largest = 0L;
        overflow = false;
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
            types.added(keys);
            largest = Math.max(largest, amount);
            return;
        }
        long before = amounts.getLong(index);
        long sum = before > Long.MAX_VALUE - amount ? Long.MAX_VALUE : before + amount;
        overflow |= sum == Long.MAX_VALUE;
        amounts.set(index, sum);
        largest = Math.max(largest, sum);
    }

    /** Where {@code key} is in the copy, or -1. */
    public int indexOf(AEKey key) {
        return key == null ? -1 : keys.indexOf(key);
    }

    /** Whether no two keys of the copy but items are of one type: none may find the other in the tank it could use. */
    public boolean onePerTank() {
        for (int i = 0; i < keys.size(); i++) {
            if (!(keys.get(i) instanceof AEItemKey) && types.sameType(i) > 1) {
                return false;
            }
        }
        return true;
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

    /** The most copies whose every amount still fits a long: a push never asks for more; none past a long. */
    public long maxCopies() {
        return largest <= 0L || overflow ? 0L : Long.MAX_VALUE / largest;
    }

    /**
     * What to ask a target to take of key {@code index} (SIMULATE) to learn whether {@code ask} copies fit
     * beside the other keys of its type: {@code ask} copies for each of them, and for items in whole slots
     * ({@code slots}), as {@link CopyTargets#jointCopies} counts whole free slots.
     */
    public long request(int index, long ask, SlotRooms slots) {
        int same = sameType(index);
        long need = AmountMath.saturatingMultiply(ask, amount(index));
        if (same > 1 && key(index) instanceof AEItemKey item) {
            long slot = slots.of(item);
            need = AmountMath.saturatingMultiply(need / slot + (need % slot == 0L ? 0L : 1L), slot);
        }
        return AmountMath.saturatingMultiply(need, same);
    }

    /**
     * The key of the type of {@code index} its probe copy is measured against, for a type other than items with
     * more than one key: the type's first other key; else -1.
     */
    public int partner(int index) {
        return key(index) instanceof AEItemKey ? -1 : types.firstOther(index);
    }

    /** What {@code partner} takes of the partner key of {@code index} now (SIMULATE); -1 when none is measured. */
    public long partnerFit(int index, PatternProviderTarget partner) {
        int other = partner == null ? -1 : partner(index);
        return other < 0 ? -1L : Math.max(0L, partner.insert(key(other), Long.MAX_VALUE, Actionable.SIMULATE));
    }

    /** The first key of the type of {@code index}. */
    int leader(int index) {
        return types.leader(index);
    }

    static long stackSize(AEItemKey item) {
        return Math.max(1, item.getMaxStackSize());
    }

    /** Whether no two keys of the copy are of one type. */
    public boolean onePerType() {
        return types.types() == keys.size();
    }

    /** How many key types the copy holds. */
    public int types() {
        return types.types();
    }

    /** How many keys of the copy share {@code index}'s key type (itself included). */
    public int sameType(int index) {
        return types.sameType(index);
    }
}
