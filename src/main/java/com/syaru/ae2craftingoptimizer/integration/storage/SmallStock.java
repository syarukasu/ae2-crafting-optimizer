package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.Supplier;

public final class SmallStock {
    private final Object owner;
    private final Supplier<List<Row>> reader;
    private final Thread thread = Thread.currentThread();
    private final CompositeStoragePublication<AEKey> journal = new CompositeStoragePublication<>();
    private List<Row> previous; // null: no continuity, so the next success reseeds
    private long epoch;
    private boolean busy;
    private volatile boolean tainted;

    public SmallStock(Object owner, Supplier<List<Row>> reader) {
        this.owner = Objects.requireNonNull(owner);
        this.reader = Objects.requireNonNull(reader);
    }
    public record Row(AEKey key, Object primary, long amount) {
        public BigInteger exact() { return BigInteger.valueOf(amount); }
    }
    public static Row row(AEKey key, long amount) {
        if (key == null || amount <= 0 || !NativeKey.known(key)) return null;
        Object primary = key.getPrimaryKey();
        return primary == null ? null : new Row(key, primary, amount);
    }
    public CompositeStoragePublication<AEKey> journal() {
        if (Thread.currentThread() != thread) reject();
        return journal;
    }
    public Snapshot capture(Predicate<Object> verified) {
        if (Thread.currentThread() != thread || busy) reject();
        busy = true;
        boolean accepted = false;
        try {
            if (tainted) {
                tainted = false;
                previous = null;
                epoch++;
            }
            check();
            if (!verified.test(owner)) return null;
            var input = reader.get();
            if (input == null) return null;
            List<Row> now = List.copyOf(input);
            check();
            publish(now);
            check();
            previous = now;
            accepted = true;
            return new Snapshot(this, verified, now, epoch);
        } finally {
            try {
                if (!accepted) invalidate();
            } finally {
                busy = false;
            }
        }
    }
    private void reject() {
        tainted = true;
        throw new IllegalStateException("Wrong thread or reentrant stock access");
    }
    private void check() {
        if (tainted || Thread.currentThread().isInterrupted() || !OrderedExecutionFeatures.storage())
            throw new IllegalStateException("Stock capture disabled or interrupted");
    }
    private void publish(List<Row> now) {
        boolean layout = previous == null || previous.size() != now.size();
        for (int i = 0; !layout && i < now.size(); i++)
            layout = now.get(i).key() != previous.get(i).key() || now.get(i).primary() != previous.get(i).primary();
        boolean changed = layout;
        for (int i = 0; !changed && i < now.size(); i++) changed = now.get(i).amount() != previous.get(i).amount();
        if (!changed) return;
        if (!journal.beginUpdate()) throw new IllegalStateException("CompositeStoragePublication unavailable");
        boolean success = false;
        try {
            if (layout) journal.recordLayoutChange();
            else for (int i = 0; i < now.size(); i++) {
                long before = previous.get(i).amount(), after = now.get(i).amount();
                if (before != after) journal.record(now.get(i).key(), before, after);
            }
            success = true;
        } finally {
            journal.finishUpdate(success);
        }
        epoch++;
    }
    private void invalidate() {
        previous = null;
        epoch++;
        if (journal.beginUpdate()) {
            try { journal.recordLayoutChange(); }
            finally { journal.finishUpdate(false); }
        }
    }
    public static final class Snapshot {
        private final SmallStock source;
        private final Predicate<Object> verified;
        private final List<Row> rows;
        private final long epoch;
        private Snapshot(SmallStock source, Predicate<Object> verified, List<Row> rows, long epoch) {
            this.source = source;
            this.verified = verified;
            this.rows = rows;
            this.epoch = epoch;
        }
        public Object owner() { return source.owner; }
        public List<Row> rows() { return rows; }
        public BigInteger amount(AEKey key) {
            Objects.requireNonNull(key);
            for (Row row : rows) if (row.key().equals(key)) return row.exact();
            return BigInteger.ZERO;
        }
        public boolean validate() {
            try { var current = source.capture(verified); return current != null && current.epoch == epoch; }
            catch (RuntimeException failure) { return false; }
        }
    }
}
