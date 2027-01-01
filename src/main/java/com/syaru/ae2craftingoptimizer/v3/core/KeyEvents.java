package com.syaru.ae2craftingoptimizer.v3.core;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * A {@link BigCountTable}'s key events: how many slots are positive, the {@link CountWatcher} told
 * when a slot turns positive or zero, and, once anyone drained it, the journal of keys whose count grew
 * since the last drain (each key once), so a consumer learns what was supplied without a scan.
 */
final class KeyEvents {
    private CountWatcher watcher = CountWatcher.NONE;
    private final PositiveSlots positive = new PositiveSlots();
    private boolean journaling;
    private int[] raised = new int[0];
    private int raisedSize;
    private long[] queued = new long[0];

    int nonZeroCount() {
        return this.positive.count();
    }

    void watch(final CountWatcher next) {
        this.watcher = Objects.requireNonNull(next, "watcher");
    }

    /** Slot {@code id} changed: from {@code wasZero} to {@code nowZero}, growing if {@code grew}. */
    void changed(final int id, final boolean wasZero, final boolean nowZero, final boolean grew) {
        if (wasZero != nowZero) {
            turned(id, nowZero);
        }
        if (grew && this.journaling) {
            journal(id);
        }
    }

    /** The first positive slot from {@code from} on, or -1. */
    int positiveFrom(final int from) {
        return this.positive.from(from);
    }

    /** One positive slot was reset by {@link BigCountTable#clearAll}; {@link #cleared} follows. */
    void clearedSlot(final int id) {
        this.positive.turned(id, false);
    }

    void cleared() {
        this.watcher.cleared();
    }

    /** Hands every key that grew since the last drain to {@code consumer}; journals from the first call on. */
    int drainRaised(final IntConsumer consumer) {
        this.journaling = true;
        final int count = this.raisedSize;
        for (int i = 0; i < count; i++) {
            final int id = this.raised[i];
            this.queued[id >>> 6] &= ~(1L << id);
            consumer.accept(id);
        }
        this.raisedSize = 0;
        return count;
    }

    private void turned(final int id, final boolean nowZero) {
        this.positive.turned(id, !nowZero);
        if (nowZero) {
            this.watcher.zero(id);
        } else {
            this.watcher.positive(id);
        }
    }

    private void journal(final int id) {
        final int word = id >>> 6;
        if (word >= this.queued.length) {
            this.queued = Arrays.copyOf(this.queued, Math.max(word + 1, this.queued.length * 2));
        }
        if ((this.queued[word] & 1L << id) != 0L) {
            return;
        }
        this.queued[word] |= 1L << id;
        if (this.raisedSize == this.raised.length) {
            this.raised = Arrays.copyOf(this.raised, Math.max(8, this.raised.length * 2));
        }
        this.raised[this.raisedSize++] = id;
    }
}
