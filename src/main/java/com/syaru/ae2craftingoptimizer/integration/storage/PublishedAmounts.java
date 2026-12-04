package com.syaru.ae2craftingoptimizer.integration.storage;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * Quantity snapshots for a fixed set of key references. Keys and version tokens are
 * compared by identity. Not thread-safe: confine to one thread or synchronize externally,
 * including reads of retained rows.
 */
public final class PublishedAmounts<K> {
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);

    /** One journal entry. Both quantities must be positive. */
    public record Change<K>(K key, BigInteger before, BigInteger after) {}

    /** A live row; it changes only when an update containing its key commits. */
    public static final class Amount {
        private BigInteger exact;
        private long projected;
        private boolean wide;

        private Amount(BigInteger exact) {
            set(exact, project(exact), isWide(exact));
        }

        /** The exact value, saturated at Long.MAX_VALUE. */
        public long projected() {
            return projected;
        }

        /** True only when the exact value is strictly greater than Long.MAX_VALUE. */
        public boolean wide() {
            return wide;
        }

        private void set(BigInteger value, long shown, boolean over) {
            exact = value;
            projected = shown;
            wide = over;
        }
    }

    private record Pending(Amount row, BigInteger exact, long projected, boolean wide) {}

    private final IdentityHashMap<K, Amount> rows = new IdentityHashMap<>();
    private Object version;
    private boolean sealed;
    private boolean updating;

    public PublishedAmounts(Object version) {
        this.version = Objects.requireNonNull(version, "version");
    }

    /**
     * Seeds a key. Seeding ends at the first successful update. Returns null for a null
     * argument, a nonpositive value, a repeated key, or a call made after or during an update.
     */
    public Amount add(K key, BigInteger exact) {
        if (sealed || updating || key == null || exact == null
                || exact.signum() <= 0 || rows.containsKey(key)) {
            return null;
        }
        Amount row = new Amount(exact);
        rows.put(key, row);
        return row;
    }

    /**
     * Applies a journal atomically, in journal order. A key may appear only once.
     * Returns false, committing nothing, if the journal is rejected or the call is reentrant.
     * Exceptions from iteration propagate, also committing nothing.
     */
    public boolean update(Object previous, Object next,
            Iterable<? extends Change<K>> changes) {
        if (updating || previous != version || next == null || changes == null) {
            return false;
        }
        updating = true;
        try {
            Amount firstRow = null;
            BigInteger firstAfter = null;
            long firstProjected = 0L;
            boolean firstWide = false;
            List<Pending> staged = null;
            IdentityHashMap<Amount, Boolean> seen = null;
            for (Change<K> change : changes) {
                if (previous == next || change == null) {
                    return false;
                }
                Amount row = rows.get(change.key());
                BigInteger before = change.before();
                BigInteger after = change.after();
                if (row == null || before == null || after == null
                        || before.signum() <= 0 || after.signum() <= 0
                        || !row.exact.equals(before)) {
                    return false;
                }
                if (staged != null) {
                    if (seen.put(row, Boolean.TRUE) != null) {
                        return false;
                    }
                } else if (firstRow != null && row == firstRow) {
                    return false;
                }
                long projected;
                boolean wide;
                if (after.getClass() == BigInteger.class) {
                    wide = after.bitLength() > 63;
                    projected = wide ? Long.MAX_VALUE : after.longValue();
                } else {
                    projected = project(after);
                    wide = isWide(after);
                }
                if (firstRow == null) {
                    firstRow = row;
                    firstAfter = after;
                    firstProjected = projected;
                    firstWide = wide;
                } else {
                    if (staged == null) {
                        staged = new ArrayList<>();
                        seen = new IdentityHashMap<>();
                        seen.put(firstRow, Boolean.TRUE);
                        seen.put(row, Boolean.TRUE);
                        staged.add(new Pending(firstRow, firstAfter, firstProjected, firstWide));
                    }
                    staged.add(new Pending(row, after, projected, wide));
                }
            }
            // All fallible work is done; the commit consists of reads and field assignments.
            if (staged != null) {
                for (int i = 0, size = staged.size(); i < size; i++) {
                    Pending p = staged.get(i);
                    p.row().set(p.exact(), p.projected(), p.wide());
                }
            } else if (firstRow != null) {
                firstRow.set(firstAfter, firstProjected, firstWide);
            }
            version = next;
            sealed = true;
            return true;
        } finally {
            updating = false;
        }
    }

    private static boolean isWide(BigInteger value) {
        return value.compareTo(LONG_MAX) > 0;
    }

    private static long project(BigInteger value) {
        return isWide(value) ? Long.MAX_VALUE : value.longValue();
    }
}
