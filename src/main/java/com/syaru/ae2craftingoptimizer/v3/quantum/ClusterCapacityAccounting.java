package com.syaru.ae2craftingoptimizer.v3.quantum;

import it.unimi.dsi.fastutil.objects.Object2ObjectLinkedOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import java.math.BigInteger;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The exact storage reservations of the v3 jobs on one crafting CPU or quantum computer, by job id.
 *
 * <p>Each job reserves its plan's bytes as a {@link BigInteger}; a job id is reserved at most once, a
 * reservation that does not fit is refused, and a job's bytes are released when it ends. AQE reads the
 * reservations ({@link #exportReservationMap}) and merges them with the sub-CPUs of Advanced AE, so the
 * quantum computer's used and free storage count every job once.
 */
public final class ClusterCapacityAccounting {
    private final Object2ObjectLinkedOpenHashMap<UUID, JobReservation> reservations =
            new Object2ObjectLinkedOpenHashMap<>();
    private BigInteger physicalCapacity;
    private BigInteger reservedTotal = BigInteger.ZERO;
    private int standardJobCount;
    private int bigJobCount;
    private long revision = 1L;

    public ClusterCapacityAccounting(final BigInteger initialPhysicalCapacity) {
        this.physicalCapacity = requireNonNegative(initialPhysicalCapacity, "initialPhysicalCapacity");
    }

    /** Sets the storage the jobs can reserve from (their reservations plus what is free). */
    public void updatePhysicalCapacity(final BigInteger newPhysicalCapacity) {
        final BigInteger valid = requireNonNegative(newPhysicalCapacity, "newPhysicalCapacity");
        if (!this.physicalCapacity.equals(valid)) {
            this.physicalCapacity = valid;
            this.revision++;
        }
    }

    public BigInteger physicalCapacity() {
        return this.physicalCapacity;
    }

    public BigInteger reservedTotal() {
        return this.reservedTotal;
    }

    /** Exact free bytes: {@code max(0, physical - reserved)}. */
    public BigInteger availableCapacity() {
        final BigInteger free = this.physicalCapacity.subtract(this.reservedTotal);
        return free.signum() > 0 ? free : BigInteger.ZERO;
    }

    /** Whether a job of {@code requiredBytes} fits in the free bytes. */
    public boolean canFit(final BigInteger requiredBytes) {
        return availableCapacity().compareTo(requireNonNegative(requiredBytes, "requiredBytes")) >= 0;
    }

    /** Reserves {@code reservation} if it fits; a job id already reserved is an error. */
    public boolean tryReserve(final JobReservation reservation) {
        Objects.requireNonNull(reservation, "reservation");
        if (this.reservations.containsKey(reservation.jobId())) {
            throw new IllegalStateException("Duplicate job reservation UUID: " + reservation.jobId());
        }
        if (!canFit(reservation.reservedBytes())) {
            return false;
        }
        add(reservation);
        return true;
    }

    /**
     * Restores a saved reservation, even beyond the free bytes (a job is never dropped on reload; an
     * overbooked CPU shows in {@link CapacityView#isOverbooked}).
     */
    public void restoreReservation(final JobReservation reservation) {
        Objects.requireNonNull(reservation, "reservation");
        release(reservation.jobId());
        add(reservation);
    }

    /** The reservation of {@code jobId}, or null. */
    public JobReservation reservation(final UUID jobId) {
        return this.reservations.get(jobId);
    }

    /** Records how much of the job's target is left; its reserved bytes stay. */
    public void updateProgress(final UUID jobId, final BigInteger remainingTarget) {
        final JobReservation current = this.reservations.get(jobId);
        if (current == null || current.remainingTarget().equals(remainingTarget)) {
            return;
        }
        this.reservations.put(jobId, current.withRemaining(remainingTarget));
        this.revision++;
    }

    /** Releases the bytes of {@code jobId}; whether it had any. */
    public boolean release(final UUID jobId) {
        final JobReservation removed = this.reservations.remove(jobId);
        if (removed == null) {
            return false;
        }
        this.reservedTotal = this.reservedTotal.subtract(removed.reservedBytes());
        adjustOriginCount(removed.origin(), -1);
        this.revision++;
        return true;
    }

    /** Releases every reservation. */
    public void clearAll() {
        if (this.reservations.isEmpty()) {
            return;
        }
        this.reservations.clear();
        this.reservedTotal = BigInteger.ZERO;
        this.standardJobCount = 0;
        this.bigJobCount = 0;
        this.revision++;
    }

    public Collection<JobReservation> activeReservations() {
        return Collections.unmodifiableCollection(this.reservations.values());
    }

    /** The reserved bytes by job id, in submission order, for AQE's ledger. */
    public Map<UUID, BigInteger> exportReservationMap() {
        final Object2ObjectLinkedOpenHashMap<UUID, BigInteger> copy =
                new Object2ObjectLinkedOpenHashMap<>(this.reservations.size());
        for (final JobReservation reservation : this.reservations.values()) {
            copy.put(reservation.jobId(), reservation.reservedBytes());
        }
        return Object2ObjectMaps.unmodifiable(copy);
    }

    /**
     * The reservations of ACO orders alone, by job id: a standard craft's storage is its CPU's own
     * (Advanced AE's sub-CPU), so an add-on that merges both counts each job once.
     */
    public Map<UUID, BigInteger> exportOrderReservationMap() {
        final Object2ObjectLinkedOpenHashMap<UUID, BigInteger> copy = new Object2ObjectLinkedOpenHashMap<>();
        for (final JobReservation reservation : this.reservations.values()) {
            if (reservation.origin() == JobOrigin.BIG_ORDER) {
                copy.put(reservation.jobId(), reservation.reservedBytes());
            }
        }
        return Object2ObjectMaps.unmodifiable(copy);
    }

    /** One consistent view of the totals and counts. */
    public CapacityView snapshotView() {
        return new CapacityView(this.revision, this.physicalCapacity, this.reservedTotal, availableCapacity(),
                this.standardJobCount, this.bigJobCount);
    }

    private void add(final JobReservation reservation) {
        this.reservations.put(reservation.jobId(), reservation);
        this.reservedTotal = this.reservedTotal.add(reservation.reservedBytes());
        adjustOriginCount(reservation.origin(), 1);
        this.revision++;
    }

    private void adjustOriginCount(final JobOrigin origin, final int delta) {
        if (origin == JobOrigin.STANDARD_CRAFT) {
            this.standardJobCount += delta;
        } else {
            this.bigJobCount += delta;
        }
    }

    private static BigInteger requireNonNegative(final BigInteger value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.signum() < 0) {
            throw new IllegalArgumentException(name + " must be non-negative: " + value);
        }
        return value;
    }
}
