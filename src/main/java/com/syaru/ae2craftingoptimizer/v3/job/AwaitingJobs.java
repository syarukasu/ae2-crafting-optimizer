package com.syaru.ae2craftingoptimizer.v3.job;

import com.syaru.ae2craftingoptimizer.v3.core.CountWatcher;
import java.util.Arrays;

/**
 * Which jobs of one {@link JobRegistry} await each key, in registration order: an arrival goes straight to the jobs that
 * take it, however many others the grid runs. Each job's own table of awaited keys keeps its seats ({@link CountWatcher}),
 * so a key is listed for exactly as long as the job awaits any of it. A walk ({@link #next}) asks for the seat after the
 * last one, so jobs may come, go, or start and stop awaiting while it runs.
 */
public final class AwaitingJobs {
    private static final Seat[] NONE = new Seat[0];
    /** The seats of each key by its id, in registration order, from the front; the rest of a row is null. */
    private Seat[][] rows = new Seat[0][];
    private int[] sizes = new int[0];
    private long joined;

    AwaitingJobs() {
    }

    /** One job's place among the jobs of its registry. */
    public static final class Seat implements CountWatcher {
        private final AwaitingJobs owner;
        private final UnifiedJob job;
        private final long order;

        private Seat(final AwaitingJobs owner, final UnifiedJob job, final long order) {
            this.owner = owner;
            this.job = job;
            this.order = order;
        }

        public UnifiedJob job() {
            return this.job;
        }

        /** Smaller for a job registered earlier. */
        public long order() {
            return this.order;
        }

        @Override
        public void positive(final int id) {
            this.owner.add(id, this);
        }

        @Override
        public void zero(final int id) {
            this.owner.remove(id, this.job);
        }

        @Override
        public void cleared() {
            for (int id = 0; id < this.owner.sizes.length; id++) {
                this.owner.remove(id, this.job);
            }
        }
    }

    /** The order the next job to join gets: a walk that stops before it leaves out what joined while it ran. */
    public long end() {
        return this.joined;
    }

    /** The first seat of {@code keyId} behind {@code order}, or null: the next job in registration order that awaits it. */
    public Seat next(final int keyId, final long order) {
        if (keyId < 0 || keyId >= this.sizes.length) {
            return null;
        }
        final Seat[] row = this.rows[keyId];
        final int at = behind(row, this.sizes[keyId], order);
        return at < this.sizes[keyId] ? row[at] : null;
    }

    /** {@code job} was registered, with every key it awaits: last of all, or in the place of {@code before} if not null. */
    Seat join(final UnifiedJob job, final Seat before) {
        final Seat seat = new Seat(this, job, before == null ? this.joined++ : before.order);
        job.waitingFor().watch(seat);
        job.waitingFor().forEachNonZero(seat::positive);
        return seat;
    }

    /** The job of {@code seat} left the registry; what it awaits stays its own. */
    void leave(final Seat seat) {
        seat.job.waitingFor().watch(CountWatcher.NONE);
        seat.job.waitingFor().forEachNonZero(seat::zero);
    }

    private void add(final int id, final Seat seat) {
        if (id >= this.sizes.length) {
            final int room = Math.max(id + 1, this.sizes.length * 2);
            this.sizes = Arrays.copyOf(this.sizes, room);
            final int had = this.rows.length;
            this.rows = Arrays.copyOf(this.rows, room);
            Arrays.fill(this.rows, had, room, NONE);
        }
        final int size = this.sizes[id];
        Seat[] row = this.rows[id];
        if (size == row.length) {
            row = Arrays.copyOf(row, Math.max(2, size * 2));
            this.rows[id] = row;
        }
        final int at = behind(row, size, seat.order);
        System.arraycopy(row, at, row, at + 1, size - at);
        row[at] = seat;
        this.sizes[id] = size + 1;
    }

    private void remove(final int id, final UnifiedJob job) {
        final int size = id < this.sizes.length ? this.sizes[id] : 0;
        final Seat[] row = size == 0 ? NONE : this.rows[id];
        for (int at = 0; at < size; at++) {
            if (row[at].job == job) {
                System.arraycopy(row, at + 1, row, at, size - at - 1);
                row[size - 1] = null;
                this.sizes[id] = size - 1;
                return;
            }
        }
    }

    /** How many of the first {@code size} seats of {@code row} are of order {@code order} or before it. */
    private static int behind(final Seat[] row, final int size, final long order) {
        int low = 0;
        int high = size;
        while (low < high) {
            final int mid = (low + high) >>> 1;
            if (row[mid].order <= order) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }
}
