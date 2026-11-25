package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.Iterator;
import java.util.NoSuchElementException;

/** Flat traversal of AE2's live primary groups, in their original order. */
public final class KeyCounterEntryIterator implements Iterator<Object2LongMap.Entry<AEKey>> {
    private Iterator<? extends Iterable<Object2LongMap.Entry<AEKey>>> groups;
    private Iterator<Object2LongMap.Entry<AEKey>> entries;
    private Iterator<Object2LongMap.Entry<AEKey>> lastReturnedFrom;
    private boolean ready;

    public KeyCounterEntryIterator(Iterator<? extends Iterable<Object2LongMap.Entry<AEKey>>> groups) {
        this.groups = groups;
    }

    @Override
    public boolean hasNext() {
        // AE2 15.4.10's child iterators read their own cursor in hasNext().
        // A successful check stays valid until this iterator advances or removes an entry.
        if (ready) return true;
        while (entries == null || !entries.hasNext()) {
            if (groups == null || !groups.hasNext()) {
                groups = null;
                return false;
            }
            entries = groups.next().iterator();
        }
        ready = true;
        return true;
    }

    @Override
    public Object2LongMap.Entry<AEKey> next() {
        if (!hasNext()) throw new NoSuchElementException();
        ready = false;
        lastReturnedFrom = entries;
        return entries.next();
    }

    @Override
    public void remove() {
        // hasNext() may already have opened a different primary group.
        if (lastReturnedFrom == null) {
            throw new IllegalStateException("no calls to next() since the last call to remove()");
        }
        lastReturnedFrom.remove();
        ready = false;
        lastReturnedFrom = null;
    }
}
