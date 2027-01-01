package com.syaru.ae2craftingoptimizer.runtime.waiting;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;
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
            int id = KeyIndex.GLOBAL.idOf(key);
            if (ids.add(id)) {
                register(id);
            }
            return;
        }
        int id = KeyIndex.GLOBAL.lookup(key);
        if (id >= 0 && ids.remove(id)) {
            unregister(id);
        }
    }

    /** Compares every mirrored key with the live list. Not on the hot path. */
    public void resync(KeyCounter waiting) {
        IntIterator iterator = ids.iterator();
        while (iterator.hasNext()) {
            int id = iterator.nextInt();
            if (waiting == null || waiting.get(KeyIndex.GLOBAL.keyOf(id)) <= 0) {
                iterator.remove();
                unregister(id);
            }
        }
        if (waiting != null) {
            addPresent(waiting);
        }
    }

    private void addPresent(KeyCounter waiting) {
        for (Object2LongMap.Entry<AEKey> entry : waiting) {
            int id = entry.getLongValue() > 0 ? KeyIndex.GLOBAL.idOf(entry.getKey()) : -1;
            if (id >= 0 && ids.add(id)) {
                register(id);
            }
        }
    }

    private static void register(int id) {
        WaitingBitMask.SHARED.registerWait(id);
        WaitingBitMask.LOGICS.registerWait(id);
    }

    private static void unregister(int id) {
        WaitingBitMask.SHARED.unregisterWait(id);
        WaitingBitMask.LOGICS.unregisterWait(id);
    }

    /** Whether this CPU waits for the key of global id {@code id}. */
    public boolean waits(int id) {
        return ids.contains(id);
    }

    /** Number of keys this CPU waits for (fixtures). */
    public int size() {
        return ids.size();
    }

    /** The live {@code waitingFor} counter of {@code job}, an executing job of AE2 or Advanced AE, or null without one. */
    public static KeyCounter of(Object job) {
        return job instanceof JobAccess access ? access.aco$waitingFor().list : null;
    }

    /** A crafting CPU logic (AE2 or Advanced AE) whose {@code waitingFor} keys are mirrored exactly. */
    public interface Host {
        CpuWaiting aco$cpuWaiting();

        boolean aco$hasJob();

        /** Whether another mod's hooks on the logic may take keys no list of its job names: it is then offered every key. */
        default boolean aco$awaitsAside() {
            return false;
        }

        /** The executing job, or null. */
        Object aco$job();

        /** The logic's own {@code insert}, exactly as {@code CraftingService.insertIntoCpus} calls it. */
        long aco$insert(AEKey what, long amount, Actionable type);
    }
}
