package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.ints.IntIterator;
import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.objects.Object2LongMap;

/**
 * The global key ids one CPU currently waits for, mirrored into {@link WaitingBitMask}.
 *
 * <p>Every {@code waitingFor} insert, extract and clear reaches the CPU's {@code postChange} through
 * the list listener ({@link #onChange}, O(1)). Job submission, NBT load, finish and cancel replace
 * or clear the list and are reconciled by {@link #resync}.</p>
 */
public final class CpuWaiting {
    private final IntOpenHashSet ids = new IntOpenHashSet();

    /** One row of the CPU changed; {@code waiting} is the live {@code waitingFor} list or null. */
    public void onChange(AEKey key, KeyCounter waiting) {
        if (waiting != null && waiting.get(key) > 0) {
            int id = KeyIndex.GLOBAL.id(key);
            if (ids.add(id)) {
                WaitingBitMask.retain(id);
            }
            return;
        }
        int id = KeyIndex.GLOBAL.peek(key);
        if (id >= 0 && ids.remove(id)) {
            WaitingBitMask.release(id);
        }
    }

    /** Compares every mirrored key with the live list. Not on the hot path. */
    public void resync(KeyCounter waiting) {
        IntIterator iterator = ids.iterator();
        while (iterator.hasNext()) {
            int id = iterator.nextInt();
            if (waiting == null || waiting.get(KeyIndex.GLOBAL.key(id)) <= 0) {
                iterator.remove();
                WaitingBitMask.release(id);
            }
        }
        if (waiting != null) {
            addPresent(waiting);
        }
    }

    private void addPresent(KeyCounter waiting) {
        for (Object2LongMap.Entry<AEKey> entry : waiting) {
            int id = entry.getLongValue() > 0 ? KeyIndex.GLOBAL.id(entry.getKey()) : -1;
            if (id >= 0 && ids.add(id)) {
                WaitingBitMask.retain(id);
            }
        }
    }

    /** Whether this CPU waits for the key of global id {@code id}. */
    public boolean waits(int id) {
        return ids.contains(id);
    }

    /** Number of keys this CPU waits for (fixtures). */
    public int size() {
        return ids.size();
    }
}
