package com.syaru.ae2craftingoptimizer.integration;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.ListIterator;
import java.util.NoSuchElementException;
import java.util.function.Predicate;

/** The exact native provider list shares one cycling cursor across all of its limited iterators. */
final class ThunderboltProviderCycle<T> implements Iterator<T> {
    private final ArrayList<T> providers;
    private final Predicate<Object> batchCandidate;
    private final Thread owner = Thread.currentThread();
    private ListIterator<T> cursor;
    private int classifiedSize = -1;
    private boolean containsBatchCandidate;

    ThunderboltProviderCycle(ArrayList<T> providers, Predicate<Object> batchCandidate) {
        this.providers = providers;
        this.batchCandidate = batchCandidate;
    }

    @Override
    public boolean hasNext() {
        return (cursor != null && cursor.hasNext()) || !providers.isEmpty();
    }

    @Override
    public T next() {
        if (cursor == null || !cursor.hasNext()) {
            cursor = providers.listIterator();
            if (!cursor.hasNext()) throw new NoSuchElementException();
        }
        return cursor.next();
    }

    @Override
    public void remove() {
        if (cursor == null) throw new IllegalStateException("no calls to next() since the last call to remove()");
        cursor.remove();
    }

    boolean finishNonBatchWave() {
        if (Thread.currentThread() != owner) return false;
        int size = providers.size();
        if (size == 0) return true;
        // Native registration replaces the entire cycle after adding or removing a provider.
        // Outstanding iterators can only remove from this list, which changes its size.
        if (classifiedSize != size) {
            containsBatchCandidate = false;
            for (int index = 0; index < size; index++) {
                if (batchCandidate.test(providers.get(index))) {
                    containsBatchCandidate = true;
                    break;
                }
            }
            classifiedSize = size;
        }
        if (containsBatchCandidate) return false;
        // Take the first native step before replacing the cursor. Its fail-fast check can
        // detect a mutation made by an outstanding iterator from an earlier list generation.
        next();
        if (size > 1) {
            int afterFirst = cursor.nextIndex();
            int last = afterFirst == 1 ? size - 1 : afterFirst - 2;
            var end = providers.listIterator(last);
            end.next();
            cursor = end;
        }
        return true;
    }
}
