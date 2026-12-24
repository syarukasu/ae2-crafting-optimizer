package com.syaru.ae2craftingoptimizer.runtime.waiting;

import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Iterator;
import java.util.NoSuchElementException;
import java.util.function.Supplier;

/**
 * Server-thread traversal of AE2's committed grid membership. A level callback still visits every
 * grid in the source iterator's order. Additions and removals become visible at updateNetworks,
 * never at enqueue time. The public grid list keeps the live collection and its original iterator.
 */
public final class GridOrder<T> implements Iterable<T> {
    private final Supplier<Collection<T>> live;
    private ObjectArrayList<T> order = new ObjectArrayList<>();
    private int readers;
    private boolean valid;

    public GridOrder(Supplier<Collection<T>> live) {
        this.live = live;
    }

    @Override
    public Iterator<T> iterator() {
        Collection<T> current = live.get();
        if (!valid || order.size() != current.size()) {
            rebuild(current);
        }
        if (order.isEmpty()) {
            return Collections.emptyIterator();
        }
        readers++;
        return new Cursor();
    }

    private void rebuild(Collection<T> current) {
        invalidate();
        order.ensureCapacity(current.size());
        for (T grid : current) {
            order.add(grid);
        }
        valid = true;
    }

    /** Reuse space after a complete pass. A nested commit leaves an unfinished pass intact. */
    public void invalidate() {
        valid = false;
        if (readers == 0) {
            order.clear();
        } else {
            order = new ObjectArrayList<>();
            readers = 0;
        }
    }

    public static <T> Iterable<T> published(Iterable<T> result) {
        if (result instanceof GridOrder<T> traversal) {
            traversal.invalidate();
            return traversal.live.get();
        }
        return result;
    }

    private final class Cursor implements Iterator<T> {
        private final ObjectArrayList<T> captured = order;
        private final int limit = captured.size();
        private int position;

        @Override
        public boolean hasNext() {
            return position < limit;
        }

        @Override
        public T next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            T grid = captured.get(position++);
            if (position == limit && captured == order) {
                readers--;
            }
            return grid;
        }
    }
}
