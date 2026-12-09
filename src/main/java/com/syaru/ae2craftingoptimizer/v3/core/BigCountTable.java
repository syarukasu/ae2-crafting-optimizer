package com.syaru.ae2craftingoptimizer.v3.core;

import java.math.BigInteger;
import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Unified Small-Int + BigInteger count table shared across storage, CPU inventory, planning and tasks:
 * values in {@code [0, Long.MAX_VALUE]} live in a primitive {@code long[]} without allocation; larger
 * values (up to {@code 10^1024}) move to a lazily allocated {@code BigInteger[]} lane and move back once
 * they fit again ({@link CountSlots}). Every change sets the slot's dirty bit (drained in ascending id
 * order) and is told to {@link KeyEvents}. Counts never go below zero. See {@link BigCounts}.
 */
public final class BigCountTable {
    private static final int INITIAL_CAPACITY = 64;

    private final CountSlots slots;
    private final DirtyBits dirtyBits;
    private final TableKeys keys = new TableKeys();
    private final KeyEvents events = new KeyEvents();
    private long version;

    public BigCountTable() {
        this(INITIAL_CAPACITY);
    }

    public BigCountTable(final int initialCapacity) {
        this.slots = new CountSlots(Math.max(INITIAL_CAPACITY, initialCapacity));
        this.dirtyBits = new DirtyBits(this.slots.capacity());
    }

    /** Monotonic mutation counter for O(1) staleness checks. */
    public long version() {
        return this.version;
    }

    /** The {@link #version} at {@code id}'s last change (0 if never): moves with that key alone. */
    public long keyVersion(final int id) {
        return this.keys.version(id);
    }

    /** Number of slots holding a strictly positive count. */
    public int nonZeroCount() {
        return this.events.nonZeroCount();
    }

    /** Tells {@code watcher} (replacing any other) whenever a slot turns positive or zero, or all are cleared. */
    public void watch(final CountWatcher watcher) {
        this.events.watch(watcher);
    }
    /** Each key that grew since the last call, once, without a scan (journaled from the first call on). */
    public int drainRaised(final IntConsumer consumer) {
        return this.events.drainRaised(Objects.requireNonNull(consumer, "consumer"));
    }

    public int capacity() {
        return this.slots.capacity();
    }

    public boolean isZero(final int id) {
        return this.slots.isZero(id);
    }

    /** Whether the slot currently exceeds {@link Long#MAX_VALUE}. */
    public boolean isOverflow(final int id) {
        return this.slots.isOverflow(id);
    }

    /** The value clamped to {@code [0, Long.MAX_VALUE]}, without allocation. */
    public long getLongClamped(final int id) {
        return this.slots.clamped(id);
    }

    /** The exact value in {@code [0, 10^1024]}. */
    public BigInteger getBig(final int id) {
        return this.slots.get(id);
    }

    /** Whether the slot holds at least {@code required}, without allocation. */
    public boolean hasAtLeastLong(final int id, final long required) {
        return required <= 0L || this.slots.isOverflow(id) || this.slots.clamped(id) >= required;
    }

    public boolean hasAtLeastBig(final int id, final BigInteger required) {
        Objects.requireNonNull(required, "required");
        return required.signum() <= 0 || getBig(id).compareTo(required) >= 0;
    }

    /** Adds a non-negative {@code delta}, promoting to the overflow lane beyond 64 bits. */
    public void addLong(final int id, final long delta) {
        TableKeys.requireValidId(id);
        TableKeys.requireNonNegative(delta, "delta");
        if (delta == 0L) {
            return;
        }
        this.slots.grow(id + 1);
        final long current = this.slots.small(id);
        if (!this.slots.isOverflow(id) && Long.MAX_VALUE - current >= delta) {
            applySmall(id, current, current + delta);
            return;
        }
        applyBig(id, AmountMath.addExactWithinLimit(this.slots.get(id), BigInteger.valueOf(delta)), true);
    }

    /** Adds a non-negative {@code delta} up to {@code 10^1024}; the sum must stay within the limit. */
    public void addBig(final int id, final BigInteger delta) {
        TableKeys.requireValidId(id);
        AmountMath.requireNonNegativeWithinLimit(delta, "delta");
        if (delta.signum() == 0) {
            return;
        }
        this.slots.grow(id + 1);
        applyBig(id, AmountMath.addExactWithinLimit(this.slots.get(id), delta), true);
    }

    /** Subtracts {@code amount} if the slot holds that much; returns whether it did. */
    public boolean trySubLong(final int id, final long amount) {
        TableKeys.requireValidId(id);
        TableKeys.requireNonNegative(amount, "amount");
        if (amount == 0L) {
            return true;
        }
        if (this.slots.isOverflow(id)) {
            applyBig(id, this.slots.get(id).subtract(BigInteger.valueOf(amount)), false);
            return true;
        }
        final long current = this.slots.clamped(id);
        if (current < amount) {
            return false;
        }
        applySmall(id, current, current - amount);
        return true;
    }

    /** Subtracts {@code amount} if the slot holds that much; returns whether it did. */
    public boolean trySubBig(final int id, final BigInteger amount) {
        TableKeys.requireValidId(id);
        AmountMath.requireNonNegativeWithinLimit(amount, "amount");
        if (amount.signum() == 0) {
            return true;
        }
        final BigInteger current = this.slots.get(id);
        if (current.compareTo(amount) < 0) {
            return false;
        }
        applyBig(id, current.subtract(amount), false);
        return true;
    }

    /** Applies a signed delta: positive adds, negative subtracts clamped at zero; returns the magnitude applied. */
    public long applySignedLong(final int id, final long signedDelta) {
        if (signedDelta >= 0L) {
            addLong(id, signedDelta);
            return signedDelta;
        }
        if (signedDelta == Long.MIN_VALUE) {
            return AmountMath.clampToLong(subtractUpToBig(id, AmountMath.MAX_LONG_BIG.add(BigInteger.ONE)));
        }
        return subtractUpToLong(id, -signedDelta);
    }

    /** Subtracts up to {@code maxAmount}, never below zero; returns the amount taken. */
    public long subtractUpToLong(final int id, final long maxAmount) {
        TableKeys.requireValidId(id);
        if (maxAmount <= 0L || this.slots.isZero(id)) {
            return 0L;
        }
        if (this.slots.isOverflow(id)) {
            applyBig(id, this.slots.get(id).subtract(BigInteger.valueOf(maxAmount)), false);
            return maxAmount;
        }
        final long available = this.slots.small(id);
        final long taken = Math.min(available, maxAmount);
        applySmall(id, available, available - taken);
        return taken;
    }

    /** Subtracts up to {@code maxAmount}, never below zero; returns the exact amount taken. */
    public BigInteger subtractUpToBig(final int id, final BigInteger maxAmount) {
        TableKeys.requireValidId(id);
        AmountMath.requireNonNegativeWithinLimit(maxAmount, "maxAmount");
        final BigInteger current = this.slots.get(id);
        final BigInteger taken = current.min(maxAmount);
        if (taken.signum() != 0) {
            applyBig(id, current.subtract(taken), false);
        }
        return taken;
    }

    /** Replaces the slot with an exact value within {@code [0, 10^1024]}. */
    public void setExact(final int id, final BigInteger exactValue) {
        TableKeys.requireValidId(id);
        AmountMath.requireNonNegativeWithinLimit(exactValue, "exactValue");
        final int order = exactValue.compareTo(this.slots.get(id));
        if (order != 0) {
            this.slots.grow(id + 1);
            applyBig(id, exactValue, order > 0);
        }
    }

    /** Marks {@code id} dirty without changing its value (for consumers that must recompare it). */
    public void markDirty(final int id) {
        TableKeys.requireValidId(id);
        this.dirtyBits.set(id);
        this.version++;
        this.keys.changed(id, this.version);
    }

    /** Drains every dirty id in ascending order (TZCNT); returns how many were drained. */
    public int drainDirty(final IntConsumer consumer) {
        return this.dirtyBits.drain(Objects.requireNonNull(consumer, "consumer"));
    }

    /** Visits every non-zero id in ascending order. */
    public void forEachNonZero(final IntConsumer consumer) {
        Objects.requireNonNull(consumer, "consumer");
        for (int id = 0; id < this.slots.capacity() && nonZeroCount() > 0; id++) {
            if (!this.slots.isZero(id)) {
                consumer.accept(id);
            }
        }
    }

    /** Resets every count to zero; changed slots become dirty. */
    public void clearAll() {
        for (int id = 0; id < this.slots.capacity() && nonZeroCount() > 0; id++) {
            if (!this.slots.isZero(id)) {
                this.slots.clear(id);
                this.events.clearedSlot();
                this.dirtyBits.set(id);
                this.keys.changed(id, this.version + 1);
            }
        }
        this.version++;
        this.events.cleared();
    }

    private void applySmall(final int id, final long before, final long after) {
        this.slots.setSmall(id, after);
        markDirty(id);
        this.events.changed(id, before == 0L, after == 0L, after > before);
    }

    private void applyBig(final int id, final BigInteger next, final boolean grew) {
        final boolean wasZero = this.slots.isZero(id);
        this.slots.store(id, next);
        markDirty(id);
        this.events.changed(id, wasZero, next.signum() == 0, grew);
    }
}
