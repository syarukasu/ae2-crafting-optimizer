package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import it.unimi.dsi.fastutil.ints.Int2LongOpenHashMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.ObjectIterator;

/**
 * The tasks of one job's tick that wait for materials ({@link ActiveTasks}), by what they wait on: one
 * key (an exact input the job's inventory lacks) or anything (slots with alternatives or fuzzy matches).
 * A pass wakes only the tasks a supply may have opened: the keys whose count grew in the job's inventory
 * since the pass before ({@link BigCountTable#drainRaised}, no scan) wake the tasks waiting on them, and
 * any growth wakes those waiting on anything; a push only takes from the inventory, so it wakes nobody.
 * Should the network storage change within the tick, the tasks whose key moved there wake too.
 */
final class ParkedTasks {
    private final Int2ObjectOpenHashMap<IntArrayList> byKey = new Int2ObjectOpenHashMap<>();
    /** The network version of each key when its first task parked. */
    private final Int2LongOpenHashMap keyAt = new Int2LongOpenHashMap();
    private final IntArrayList any = new IntArrayList();
    /** The network version at the start of the current pass. */
    private long networkAt;

    /** Task {@code index} waits for key {@code key} ({@code -1}: for anything). */
    void park(final int index, final int key, final BatchSink sink) {
        if (key < 0) {
            this.any.add(index);
            return;
        }
        IntArrayList tasks = this.byKey.get(key);
        if (tasks == null) {
            tasks = new IntArrayList();
            this.byKey.put(key, tasks);
            this.keyAt.put(key, sink.networkKeyVersion(key));
        }
        tasks.add(index);
    }

    /** Moves into {@code into} the tasks a supply since the pass before may have opened. */
    void wake(final BigCountTable inventory, final BatchSink sink, final IntArrayList into) {
        final boolean supplied = inventory.drainRaised(key -> wakeKey(key, into)) > 0;
        final long network = sink.networkVersion();
        final boolean networkMoved = network != this.networkAt;
        this.networkAt = network;
        if (networkMoved && !this.byKey.isEmpty()) {
            wakeMovedKeys(sink, into);
        }
        if (supplied || networkMoved) {
            into.addAll(this.any);
            this.any.clear();
        }
    }

    private void wakeKey(final int key, final IntArrayList into) {
        final IntArrayList tasks = this.byKey.remove(key);
        if (tasks != null) {
            this.keyAt.remove(key);
            into.addAll(tasks);
        }
    }

    private void wakeMovedKeys(final BatchSink sink, final IntArrayList into) {
        final ObjectIterator<Int2ObjectMap.Entry<IntArrayList>> entries = Int2ObjectMaps.fastIterator(this.byKey);
        while (entries.hasNext()) {
            final Int2ObjectMap.Entry<IntArrayList> entry = entries.next();
            final int key = entry.getIntKey();
            if (sink.networkKeyVersion(key) != this.keyAt.get(key)) {
                into.addAll(entry.getValue());
                this.keyAt.remove(key);
                entries.remove();
            }
        }
    }
}
