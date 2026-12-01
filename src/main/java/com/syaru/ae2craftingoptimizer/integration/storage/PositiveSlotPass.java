package com.syaru.ae2craftingoptimizer.integration.storage;

import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectIterators;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

/*
 * Reuses one primitive slot stamp array for this service on its owner thread.
 * A physical slot and the exact key reference must both match before suppressing its second lookup.
 * Caller contract:
 *  - Call end() only after begin() returned true.
 *  - While armed, no foreign thread mutates the collections. Otherwise do not begin, or call invalidate().
 *  - remaining() receives a fresh key iterator of the same map passed to begin().
 *  - opaqueRemoval is true if the host's lookup OR removal for that key may run unknown code
 *    (including hashCode of neighbouring keys moved by fastutil's removal).
 *  - On the wrapper, call remove() right after next(), before another hasNext().
 */
public final class PositiveSlotPass<K> {
    private final Thread owner = Thread.currentThread();
    private final PositiveSlots<K> slots = new PositiveSlots<>();
    private final AtomicLong revocations = new AtomicLong();
    private Frame<K> frame;

    private static final class Frame<K> {
        Object2LongOpenHashMap<K> map;
        Object[] table;
        Predicate<K> pure, record, opaque;
        int size;
        long epoch;
        boolean live = true, passing;
    }

    public boolean begin(Object2LongOpenHashMap<K> original, Predicate<K> pureFlatKey,
                         Predicate<K> mayRecord, Predicate<K> opaqueRemoval) {
        if (Thread.currentThread() != owner) return false;
        if (frame != null) {
            stop();
            return false;
        }
        if (!OpenTablePort.available() || original == null
                || original.getClass() != Object2LongOpenHashMap.class
                || pureFlatKey == null || mayRecord == null || opaqueRemoval == null) return false;
        Frame<K> f = new Frame<>();
        f.epoch = revocations.get();
        f.map = original;
        f.table = OpenTablePort.keys(original);
        if (f.table == null) return false;
        f.size = original.size();
        f.pure = pureFlatKey;
        f.record = mayRecord;
        f.opaque = opaqueRemoval;
        slots.begin(f.table);
        frame = f;
        return true;
    }

    public long readPrevious(Object2LongMap<K> old, K key, long current) {
        if (Thread.currentThread() == owner) {
            Frame<K> f = frame;
            if (valid(f) && !f.passing && old == f.map && f.map.size() == f.size
                    && f.pure.test(key) && valid(f)) {
                int slot = OpenTablePort.slot(f.map, key);
                if (slot < 0) return f.map.defaultReturnValue();
                long previous = OpenTablePort.number(f.map, slot);
                if (f.table[slot] == key && f.record.test(key) && valid(f)) {
                    slots.note(f.table, slot, key, current);
                }
                return previous;
            }
        }
        invalidate();
        return old.getLong(key);
    }

    public ObjectIterator<K> remaining(ObjectIterator<K> oldIterator, int size) {
        Frame<K> f = frame;
        if (!valid(f) || f.passing || oldIterator == null || size != f.size || f.map.size() != size
                || !OpenTablePort.isNativeIterator(oldIterator)) {
            invalidate();
            return oldIterator;
        }
        f.passing = true;
        // Relies on the caller's exclusivity contract for the whole native pass.
        if (slots.coversEveryOldKey(f.table, size) && valid(f)) return ObjectIterators.emptyIterator();
        return new Remaining(f, oldIterator);
    }

    public void invalidate() {
        if (Thread.currentThread() != owner) {
            revocations.incrementAndGet();
        } else if (frame != null && frame.live) {
            frame.live = false;
            slots.invalidate();
        }
    }

    /* Disarms only; the operation stays open until its owner calls end(). */
    public void stop() {
        if (Thread.currentThread() != owner) {
            revocations.incrementAndGet();
        } else if (frame != null) {
            frame.live = false;
            slots.stop();
        }
    }

    public void end() {
        if (Thread.currentThread() != owner) {
            revocations.incrementAndGet();
            return;
        }
        Frame<K> f = frame;
        if (f == null) return;
        frame = null;
        f.live = false;
        f.map = null;
        f.table = null;
        f.pure = null;
        f.record = null;
        f.opaque = null;
        slots.end();
    }

    private boolean valid(Frame<K> f) {
        return Thread.currentThread() == owner && f != null && frame == f && f.live
                && f.epoch == revocations.get() && OpenTablePort.stillBound(f.map, f.table);
    }

    private final class Remaining implements ObjectIterator<K> {
        private final Frame<K> view;
        private final ObjectIterator<K> source;
        private K pending;
        private boolean hasPending, removable;

        Remaining(Frame<K> view, ObjectIterator<K> source) {
            this.view = view;
            this.source = source;
        }

        @Override
        public boolean hasNext() {
            if (hasPending) return true;
            while (valid(view)) {
                if (!source.hasNext()) return false;
                K key = source.next();
                removable = false;
                int slot = OpenTablePort.lastSlot(source);
                if (slot >= 0 && valid(view) && slots.skip(view.table, slot, key)) continue;
                // Held here and always delivered, even if the view is stopped before next().
                pending = key;
                hasPending = true;
                return true;
            }
            return source.hasNext();
        }

        @Override
        public K next() {
            if (!hasPending && !hasNext()) throw new NoSuchElementException();
            if (!hasPending) {
                K key = source.next();
                removable = true;
                return key;
            }
            K key = pending;
            if (valid(view)) {
                boolean keep = false;
                try {
                    keep = !view.opaque.test(key);
                } finally {
                    if (!keep && valid(view)) invalidate();
                }
            }
            pending = null;
            hasPending = false;
            removable = true;
            return key;
        }

        @Override
        public void remove() {
            // After a look-ahead the native cursor no longer points at the returned key.
            if (!removable) throw new IllegalStateException();
            removable = false;
            source.remove();
        }
    }
}
