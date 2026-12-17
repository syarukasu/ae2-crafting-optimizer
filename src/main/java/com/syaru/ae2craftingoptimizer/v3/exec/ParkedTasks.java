package com.syaru.ae2craftingoptimizer.v3.exec;

import com.syaru.ae2craftingoptimizer.v3.core.BigCountTable;
import it.unimi.dsi.fastutil.ints.Int2IntMap;
import it.unimi.dsi.fastutil.ints.Int2IntMaps;
import it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.function.IntConsumer;

/**
 * The tasks of one job's tick that wait for materials ({@link ActiveTasks}), by what they wait on: one
 * key (an exact input the job's inventory lacks) or anything (slots with alternatives or fuzzy matches).
 * A pass wakes only the tasks a supply may have opened: the keys whose count grew in the job's inventory
 * since the pass before ({@link BigCountTable#drainRaised}, no scan) wake the tasks waiting on them, and
 * any growth wakes those waiting on anything; a push only takes from the inventory, so it wakes nobody.
 * Should the network storage change within the tick, the tasks whose key moved there wake too.
 */
final class ParkedTasks implements IntConsumer {
    /** A waiting task is in one queue at a time. Each tail links to the first task for the same key. */
    private int[] next = new int[0];
    private long[] keyAt = new long[0];
    private Int2IntOpenHashMap byKey;
    private IntArrayList ready;
    private int any;
    private long networkAt;

    ParkedTasks(IntArrayList initial) {
        ready = initial;
    }

    /** Fresh key table preserves the original iteration order independently of the previous job's size. */
    void start(int count) {
        byKey = null;
        any = -1;
        networkAt = 0L;
        if (count > next.length) {
            next = new int[count];
            keyAt = new long[count];
        }
    }

    /** Task {@code index} waits for key {@code key} ({@code -1}: for anything). */
    void park(final int index, final int key, final BatchSink sink) {
        if (key < 0) {
            append(any, index);
            any = index;
            return;
        }
        if (byKey == null) {
            byKey = new Int2IntOpenHashMap();
            byKey.defaultReturnValue(-1);
        }
        int last = byKey.put(key, index);
        if (last < 0) {
            keyAt[index] = sink.networkKeyVersion(key);
        }
        append(last, index);
    }

    private void append(int last, int index) {
        next[index] = last < 0 ? index : next[last];
        if (last >= 0) {
            next[last] = index;
        }
    }

    /** Moves into {@code into} the tasks a supply since the pass before may have opened. */
    void wake(final BigCountTable inventory, final BatchSink sink, final IntArrayList into) {
        ready = into;
        final boolean supplied = inventory.drainRaised(this) > 0;
        final long network = sink.networkVersion();
        final boolean networkMoved = network != this.networkAt;
        this.networkAt = network;
        if (networkMoved && byKey != null) {
            wakeMovedKeys(sink);
        }
        if (supplied || networkMoved) {
            release(any);
            any = -1;
        }
    }

    @Override
    public void accept(int key) {
        if (byKey != null) {
            release(byKey.remove(key));
        }
    }

    /** Release every waiter in the original encounter order, starting at the head. */
    private void release(int last) {
        if (last < 0) {
            return;
        }
        int current = last;
        do {
            current = next[current];
            ready.add(current);
        } while (current != last);
    }

    private void wakeMovedKeys(final BatchSink sink) {
        var entries = Int2IntMaps.fastIterator(byKey);
        while (entries.hasNext()) {
            final Int2IntMap.Entry entry = entries.next();
            final int key = entry.getIntKey();
            int last = entry.getIntValue();
            if (sink.networkKeyVersion(key) != keyAt[next[last]]) {
                release(last);
                entries.remove();
            }
        }
    }
}
