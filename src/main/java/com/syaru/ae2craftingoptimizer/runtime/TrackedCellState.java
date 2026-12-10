package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import it.unimi.dsi.fastutil.objects.ObjectSets;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;

/**
 * Change journal of one tracked cell: a version bumped on every MODULATE mutation that moved
 * something, and per reader (a subscription) the keys it touched since that reader last drained them.
 * Several readers consume the same cell independently: the ledger of the grid the cell is mounted in and
 * the subnet watch of every grid that lists that grid's storage through a storage bus. Draining one
 * reader's keys never hides a change from another. A reader starts with a full listing and subscribes
 * right after it ({@link #claim}); everything a subscription cannot describe (overflowing journal, store
 * replaced, eviction of the oldest subscription beyond {@link #MAX_READERS}) sends that reader back to a
 * full listing.
 */
public final class TrackedCellState {
    private static final int DIRTY_LIMIT = 4096;
    /** Readers kept at once; a reader that never released (a dropped ledger) is evicted, oldest first. */
    private static final int MAX_READERS = 8;

    private final ReferenceArrayList<Subscription> readers = new ReferenceArrayList<>(2);
    private long version = 1;

    /** MODULATE insert or extract that moved more than 0 of {@code key}. */
    public void onMutation(AEKey key) {
        version++;
        for (int i = 0, size = readers.size(); i < size; i++) {
            readers.get(i).touch(key);
        }
    }

    /** The journal can no longer describe the change (storage replaced): every reader lists again. */
    public void requestFullSync() {
        version++;
        for (int i = 0, size = readers.size(); i < size; i++) {
            readers.get(i).overflow();
        }
    }

    public long version() {
        return version;
    }

    /** Whether {@code reader} may consume its journal instead of listing the whole cell. */
    public boolean journalUsableBy(Object reader) {
        Subscription subscription = find(reader);
        return subscription != null && !subscription.full;
    }

    /** {@code reader} has just listed the whole cell and consumes its own journal from now on. */
    public void claim(Object reader) {
        Subscription subscription = find(reader);
        if (subscription == null) {
            if (readers.size() >= MAX_READERS) {
                readers.remove(0);
            }
            subscription = new Subscription(reader);
            readers.add(subscription);
        }
        subscription.full = false;
        subscription.keys.clear();
    }

    /** {@code reader} stops consuming; it starts with a full listing if it reads the cell again. */
    public void release(Object reader) {
        for (int i = 0, size = readers.size(); i < size; i++) {
            if (readers.get(i).reader == reader) {
                readers.remove(i);
                return;
            }
        }
    }

    /** The keys touched since {@code reader} last drained, in first-touch order; cleared by {@link #drained}. */
    public ObjectSet<AEKey> dirtyKeys(Object reader) {
        Subscription subscription = find(reader);
        return subscription == null ? ObjectSets.emptySet() : subscription.keys;
    }

    /** {@code reader} applied its journal. */
    public void drained(Object reader) {
        Subscription subscription = find(reader);
        if (subscription != null) {
            subscription.keys.clear();
        }
    }

    /** Readers subscribed (fixtures). */
    public int readers() {
        return readers.size();
    }

    private Subscription find(Object reader) {
        for (int i = 0, size = readers.size(); i < size; i++) {
            Subscription subscription = readers.get(i);
            if (subscription.reader == reader) {
                return subscription;
            }
        }
        return null;
    }

    /** One reader's journal: the keys touched since its last drain, or full once it cannot describe them. */
    private static final class Subscription {
        final Object reader;
        final ObjectLinkedOpenHashSet<AEKey> keys = new ObjectLinkedOpenHashSet<>();
        boolean full;

        Subscription(Object reader) {
            this.reader = reader;
        }

        void touch(AEKey key) {
            if (full) {
                return;
            }
            if (keys.size() >= DIRTY_LIMIT) {
                overflow();
            } else {
                keys.add(key);
            }
        }

        void overflow() {
            full = true;
            keys.clear();
        }
    }
}
