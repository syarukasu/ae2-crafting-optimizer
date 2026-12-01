package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.diagnostics.LevelEmitterTrace;
import it.unimi.dsi.fastutil.objects.AbstractObject2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.function.Predicate;

/** A native watcher iterator that skips unchanged rows until the cached inventory is exposed. */
public final class SparseWatcherDelivery implements Iterator<Object2LongMap.Entry<AEKey>> {
    private final Thread owner = Thread.currentThread();
    private final KeyCounter counter;
    private final List<StorageBusNetworkTotals.Amount> changes;
    private final Predicate<StorageBusNetworkTotals.Amount> canContinue;
    private Iterator<Object2LongMap.Entry<AEKey>> nativeRemaining;
    private int nextChange;
    private int lastOrdinal = -1;

    private final boolean strictRecipients;

    public boolean strictRecipients() { return strictRecipients; }

    public SparseWatcherDelivery(KeyCounter counter, List<StorageBusNetworkTotals.Amount> changes,
            Predicate<StorageBusNetworkTotals.Amount> canContinue) {
        this(counter, changes, canContinue, false);
    }

    public SparseWatcherDelivery(KeyCounter counter, List<StorageBusNetworkTotals.Amount> changes,
            Predicate<StorageBusNetworkTotals.Amount> canContinue, boolean strictRecipients) {
        this.strictRecipients = strictRecipients;
        this.counter = counter;
        this.changes = changes;
        this.canContinue = canContinue;
    }

    public boolean isSparse() {
        return nativeRemaining == null;
    }

    public boolean isOnOwnerThread() {
        return Thread.currentThread() == owner;
    }

    /** Called before a callback obtains the live counter or starts a nested refresh. */
    public void retainNativePosition() {
        if (!isOnOwnerThread() || nativeRemaining != null) return;
        var rows = counter.iterator();
        // Retain AE2's real outer and inner iterators before the callback can mutate them.
        // The skipped prefix was normalized and has one positive row per primary group.
        for (int ordinal = 0; ordinal <= lastOrdinal; ordinal++) rows.next();
        nativeRemaining = rows;
        if (LevelEmitterTrace.ENABLED) LevelEmitterTrace.retainedPass();
    }

    @Override
    public boolean hasNext() {
        return isSparse() ? nextChange < changes.size() : nativeRemaining.hasNext();
    }

    @Override
    public Object2LongMap.Entry<AEKey> next() {
        if (!isSparse()) return nativeRemaining.next();
        if (nextChange == changes.size()) throw new NoSuchElementException();
        var change = changes.get(nextChange);
        // A neighbour callback can register a different receiver for a later key.
        if (!canContinue.test(change)) {
            retainNativePosition();
            return nativeRemaining.next();
        }
        nextChange++;
        lastOrdinal = change.index();
        if (LevelEmitterTrace.ENABLED) LevelEmitterTrace.sparseKey();
        return new AbstractObject2LongMap.BasicEntry<>(change.key(), change.amount());
    }

    public void copyChangedHistory(Object2LongMap<AEKey> previous) {
        for (var change : changes) previous.put(change.key(), change.amount());
    }
}
