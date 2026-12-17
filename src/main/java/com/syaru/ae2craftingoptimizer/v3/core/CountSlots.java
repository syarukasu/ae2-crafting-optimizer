package com.syaru.ae2craftingoptimizer.v3.core;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.function.IntConsumer;

/**
 * Storage lanes of a {@link BigCountTable}: a primitive {@code long[]} for every value up to
 * {@link Long#MAX_VALUE} and a lazily allocated {@code BigInteger[]} of the same length for values
 * beyond it. A slot is in exactly one lane; the overflow lane is {@code null} until first needed.
 */
final class CountSlots {
    private long[] small;
    private BigInteger[] overflow;

    CountSlots(final int capacity) {
        this.small = new long[capacity];
        this.overflow = null;
    }

    int capacity() {
        return this.small.length;
    }

    boolean inRange(final int id) {
        return id >= 0 && id < this.small.length;
    }

    boolean isOverflow(final int id) {
        return this.overflow != null && inRange(id) && this.overflow[id] != null;
    }

    boolean isZero(final int id) {
        return !inRange(id) || this.small[id] == 0L && !isOverflow(id);
    }

    /** The small-lane value of an in-range slot that is not in the overflow lane. */
    long small(final int id) {
        return this.small[id];
    }

    void setSmall(final int id, final long value) {
        this.small[id] = value;
    }

    long clamped(final int id) {
        if (!inRange(id)) {
            return 0L;
        }
        return isOverflow(id) ? Long.MAX_VALUE : this.small[id];
    }

    BigInteger get(final int id) {
        if (!inRange(id)) {
            return BigInteger.ZERO;
        }
        if (isOverflow(id)) {
            return this.overflow[id];
        }
        final long value = this.small[id];
        return value == 0L ? BigInteger.ZERO : BigInteger.valueOf(value);
    }

    /** Stores {@code value} in the lane it belongs to; {@code value} is within {@code [0, 10^1024]}. */
    void store(final int id, final BigInteger value) {
        if (value.compareTo(AmountMath.MAX_LONG_BIG) <= 0) {
            this.small[id] = value.longValue();
            if (this.overflow != null) {
                this.overflow[id] = null;
            }
            return;
        }
        AmountMath.requireNonNegativeWithinLimit(value, "slot");
        if (this.overflow == null) {
            this.overflow = new BigInteger[this.small.length];
        }
        this.small[id] = 0L;
        this.overflow[id] = value;
    }

    /** A provider sees the reserved stock immediately. Returning it is neither a supply nor a net edit. */
    void reserve(final int id, final long delta, final KeyEvents events) {
        final boolean empty = isZero(id);
        final long next = this.small[id] + delta;
        if (isOverflow(id) || next < 0L) {
            final BigInteger value = get(id).add(BigInteger.valueOf(delta));
            AmountMath.requireNonNegativeWithinLimit(value, "reservation");
            store(id, value);
        } else {
            this.small[id] = next;
        }
        events.changed(id, empty, isZero(id), false);
    }

    void clearAll(final KeyEvents events, final DirtyBits dirty, final TableKeys keys, final long version) {
        for (int id = 0; id < this.small.length && events.nonZeroCount() > 0; id++) {
            if (!isZero(id)) {
                clear(id);
                events.clearedSlot();
                dirty.set(id);
                keys.changed(id, version);
            }
        }
    }

    void visit(final IntConsumer consumer, final KeyEvents events) {
        for (int id = 0; id < this.small.length && events.nonZeroCount() > 0; id++) {
            if (!isZero(id)) {
                consumer.accept(id);
            }
        }
    }

    void clear(final int id) {
        this.small[id] = 0L;
        if (this.overflow != null) {
            this.overflow[id] = null;
        }
    }

    /** Grows both lanes to at least {@code minCapacity} slots, doubling. */
    void grow(final int minCapacity) {
        if (minCapacity <= this.small.length) {
            return;
        }
        int next = this.small.length;
        while (next < minCapacity) {
            next <<= 1;
        }
        this.small = Arrays.copyOf(this.small, next);
        if (this.overflow != null) {
            this.overflow = Arrays.copyOf(this.overflow, next);
        }
    }
}
