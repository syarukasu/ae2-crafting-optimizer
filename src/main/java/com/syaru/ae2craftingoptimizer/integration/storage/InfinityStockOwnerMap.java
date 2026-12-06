package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.objects.AbstractObject2ObjectMap;
import it.unimi.dsi.fastutil.objects.AbstractObjectSet;
import it.unimi.dsi.fastutil.objects.Object2ObjectFunction;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiFunction;
import java.util.function.Function;

/** The native InfinityDataStorage table with an optional, fail-closed stock publication. */
public final class InfinityStockOwnerMap<K, V> extends Object2ObjectOpenHashMap<K, V> {
    private static final long serialVersionUID = 1L;
    private static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    private static final int MAX_RETAINED_EXACT_CHANGES = 256;
    private final transient Thread owner = Thread.currentThread();
    private transient volatile boolean unavailable;
    private transient String publicationDecline;
    private transient volatile State state;
    private transient boolean writing;
    private transient Map<Object, AEKey> chemicalRows;
    private transient ReadEntries<K, V> readEntries;
    private transient Collection<V> readAmounts;
    private transient volatile Thread sourceReader;
    private transient volatile InfinitySourceRows sourceRows;
    private transient volatile boolean sourceDisabled;
    private final transient AtomicBoolean sourceWriting = InfinitySourceRows.ENABLED ? new AtomicBoolean() : null;

    /** A consumer must seed from the original listing on its first observation or after a gap. */
    public Observation observe() {
        if (unavailable || owner != Thread.currentThread() || writing) {
            if (InfinityRefreshTrace.TICKS > 0) {
                String reason = unavailable ? publicationDecline : owner != Thread.currentThread() ? "readerThread" : "activeWrite";
                InfinityRefreshTrace.count("journal.unavailable." + reason, 1);
            }
            return null;
        }
        if (chemicalRows != null) {
            for (var row : chemicalRows.entrySet()) {
                // AppMek exposes the wrapped stack. An alias can change its primary key
                // (e.g. emptying the stack) without calling an owner map writer.
                if (row.getValue().getPrimaryKey() != row.getKey()) {
                    revokePublication("chemicalAlias");
                    return null;
                }
            }
        }
        if (state == null) state = new State();
        var current = state;
        if (unavailable) {
            current.longSource.revoke();
            return null;
        }
        var observation = current.observe();
        if (observation == null) reset();
        return observation;
    }

    /** Reads only the requested keys, while they are still owned by this table. */
    Map<AEKey, BigInteger> readSelected(List<AEKey> keys) {
        if (unavailable || owner != Thread.currentThread() || writing) return null;
        Observation chemicalProof = null;
        for (var key : keys) {
            if (!stableKey(key)) return null;
            if (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class && chemicalProof == null) {
                chemicalProof = observe();
                if (chemicalProof == null) return null;
            }
        }
        var result = new LinkedHashMap<AEKey, BigInteger>();
        for (var key : keys) {
            Object value = super.get(key);
            if (value == null) continue;
            if (!(value instanceof BigInteger amount) || amount.getClass() != BigInteger.class || amount.signum() <= 0) {
                return null;
            }
            result.put(key, amount);
        }
        return unavailable || writing || chemicalProof != null && !residentStillPublished(chemicalProof) ? null : result;
    }

    @Override
    public V put(K key, V value) {
        if (!InfinitySourceRows.ENABLED || sourceDisabled) return putPublished(key, value);
        if (sourceWriting == null || !sourceWriting.compareAndSet(false, true)) {
            disableSourceRows();
            return putPublished(key, value);
        }
        if (sourceReader != null && sourceReader != Thread.currentThread()) disableSourceRows();
        var rows = sourceRows;
        int previousSize = size;
        boolean complete = false;
        try {
            V before = putPublished(key, value);
            if (rows != null && rows == sourceRows && (size != previousSize
                    || !rows.updated(key, before, value, this.key, this.value))) sourceRows = null;
            complete = true;
            return before;
        } finally {
            if (!complete) sourceRows = null;
            sourceWriting.set(false);
        }
    }

    private V putPublished(K key, V value) {
        if (InfinitySourceRows.ENABLED && !InfinityStorageReadSet.enabled() && !InfinityFilteredStock.enabled()) {
            return super.put(key, value);
        }
        if (unavailable) return super.put(key, value);
        if (!(key instanceof AEKey aeKey) || !stableKey(aeKey)
                || !(value instanceof BigInteger amount) || value.getClass() != BigInteger.class || amount.signum() <= 0
                || owner != Thread.currentThread() || writing) {
            revokeRejectedWrite(key, value);
            return super.put(key, value);
        }
        var current = beginWrite();
        boolean success = false;
        try {
            V before = super.put(key, value);
            finishWrite(current, aeKey, (BigInteger) before, amount);
            success = true;
            return before;
        } finally {
            finishMutation(success);
        }
    }

    @Override
    public V remove(Object key) {
        if (!InfinitySourceRows.ENABLED || sourceDisabled) return removePublished(key);
        if (sourceWriting == null || !sourceWriting.compareAndSet(false, true)) {
            disableSourceRows();
            return removePublished(key);
        }
        if (sourceReader != null && sourceReader != Thread.currentThread()) disableSourceRows();
        sourceRows = null;
        try {
            return removePublished(key);
        } finally {
            sourceWriting.set(false);
        }
    }

    private V removePublished(Object key) {
        if (InfinitySourceRows.ENABLED && !InfinityStorageReadSet.enabled() && !InfinityFilteredStock.enabled()) {
            return super.remove(key);
        }
        if (unavailable) return super.remove(key);
        if (!(key instanceof AEKey aeKey) || !stableKey(aeKey)
                || owner != Thread.currentThread() || writing) {
            revokeRejectedWrite(key, null);
            return super.remove(key);
        }
        var current = beginWrite();
        boolean success = false;
        try {
            V before = super.remove(key);
            finishWrite(current, aeKey, (BigInteger) before, null);
            success = true;
            return before;
        } finally {
            finishMutation(success);
        }
    }

    private State beginWrite() {
        writing = true;
        var current = state;
        if (current != null && !unavailable) current.beginWrite();
        return current;
    }

    private void finishWrite(State current, AEKey key, BigInteger before, BigInteger after) {
        if (unavailable || before == after) return;
        if (key.getClass() != AEItemKey.class && key.getClass() != AEFluidKey.class) {
            var primary = key.getPrimaryKey();
            if (before == null && after != null) {
                if (chemicalRows == null) chemicalRows = new IdentityHashMap<>();
                if (chemicalRows.put(primary, key) != null) revokePublication("duplicateChemicalPrimary");
            } else if (before != null) {
                var resident = chemicalRows == null ? null : chemicalRows.get(primary);
                if (resident == null || resident.getPrimaryKey() != primary || !key.equals(resident)) {
                    revokePublication("missingChemicalRepresentative");
                    return;
                }
                if (after == null) chemicalRows.remove(primary);
                // Retained journals must reference the key tracked by observe(), rather than
                // an independent caller's mutable chemical stack that the map never stored.
                key = resident;
            }
        }
        if (current == null || unavailable) return;
        // A membership change can move slots or replace the key representative
        // even if a later write restores the original quantity before publication.
        if (before == null || after == null) current.longSource.recordMembershipChange(key);
        if (!current.record(key, before == null ? BigInteger.ZERO : before,
                after == null ? BigInteger.ZERO : after)) reset();
    }

    private void finishMutation(boolean success) {
        if (!success) revoke();
        writing = false;
    }

    private static boolean stableKey(AEKey key) {
        return key != null && (key.getClass() == AEItemKey.class
                || key.getClass() == AEFluidKey.class && !((AEFluidKey) key).hasTag()
                || VerifiedChemicalKey.matchesStockKey(key));
    }

    private void reset() {
        var current = state;
        if (current != null) current.longSource.revoke();
        state = null;
    }

    private void revoke() {
        if (InfinitySourceRows.ENABLED) disableSourceRows();
        revokePublication("untrackedMapOperation");
    }

    private void disableSourceRows() {
        sourceDisabled = true;
        sourceRows = null;
    }

    private void revokeRejectedWrite(Object key, Object value) {
        String reason = "untrackedWrite";
        if (InfinityRefreshTrace.TICKS > 0) {
            if (owner != Thread.currentThread()) reason = "writerThread";
            else if (writing) reason = "reentrantWrite";
            else if (!(key instanceof AEKey aeKey) || !stableKey(aeKey)) {
                reason = "key." + (key == null ? "null" : key.getClass().getName());
            } else {
                reason = "quantity." + (value == null ? "null" : value.getClass().getName());
            }
        }
        revokePublication(reason);
    }

    private void revokePublication(String reason) {
        if (InfinityRefreshTrace.TICKS > 0 && !unavailable) publicationDecline = reason;
        unavailable = true;
        var current = state;
        if (current != null) current.longSource.revoke();
    }

    // The native methods below can bypass put/remove. Preserve their exact behavior and
    // discard the proof before any remapping function or escaped mutable view can run.
    @Override public void putAll(Map<? extends K, ? extends V> source) {
        revoke();
        super.putAll(source);
    }

    @Override public V putIfAbsent(K key, V value) {
        revoke();
        return super.putIfAbsent(key, value);
    }

    @Override public boolean remove(Object key, Object value) {
        revoke();
        return super.remove(key, value);
    }

    @Override public boolean replace(K key, V oldValue, V newValue) {
        revoke();
        return super.replace(key, oldValue, newValue);
    }

    @Override public V replace(K key, V value) {
        revoke();
        return super.replace(key, value);
    }

    @Override public V computeIfAbsent(K key, Object2ObjectFunction<? super K, ? extends V> mapping) {
        revoke();
        return super.computeIfAbsent(key, mapping);
    }

    @Override public V computeIfAbsent(K key, Function<? super K, ? extends V> mapping) {
        revoke();
        return super.computeIfAbsent(key, mapping);
    }

    @Override public V computeObjectIfAbsentPartial(K key, Object2ObjectFunction<? super K, ? extends V> mapping) {
        revoke();
        return super.computeObjectIfAbsentPartial(key, mapping);
    }

    @Override public V computeIfPresent(K key, BiFunction<? super K, ? super V, ? extends V> remapping) {
        revoke();
        return super.computeIfPresent(key, remapping);
    }

    @Override public V compute(K key, BiFunction<? super K, ? super V, ? extends V> remapping) {
        revoke();
        return super.compute(key, remapping);
    }

    @Override public V merge(K key, V value, BiFunction<? super V, ? super V, ? extends V> remapping) {
        revoke();
        return super.merge(key, value, remapping);
    }

    @Override public void clear() {
        revoke();
        super.clear();
    }

    @Override public boolean trim(int expected) {
        revoke();
        return super.trim(expected);
    }

    @Override protected void rehash(int capacity) {
        // A capacity-only change also replaces the native iterator's slot order.
        sourceRows = null;
        var current = state;
        if (current != null && !unavailable) {
            if (writing) current.longSource.recordOrderChange();
            else reset();
        }
        super.rehash(capacity);
    }

    @Override public void defaultReturnValue(V value) {
        revoke();
        super.defaultReturnValue(value);
    }

    @Override public Object2ObjectMap.FastEntrySet<K, V> object2ObjectEntrySet() {
        revoke();
        return super.object2ObjectEntrySet();
    }

    @Override public ObjectSet<K> keySet() {
        revoke();
        return super.keySet();
    }

    @Override public ObjectCollection<V> values() {
        revoke();
        return super.values();
    }

    @Override public InfinityStockOwnerMap<K, V> clone() {
        var copy = (InfinityStockOwnerMap<K, V>) super.clone();
        copy.unavailable = true;
        copy.state = null;
        copy.chemicalRows = null;
        copy.readEntries = null;
        copy.readAmounts = null;
        copy.sourceRows = null;
        copy.sourceDisabled = true;
        return copy;
    }

    public static <K, V> ObjectSet<Object2ObjectMap.Entry<K, V>> orderedReadEntries(Object2ObjectMap<K, V> source) {
        return source instanceof InfinityStockOwnerMap<K, V> map
                ? map.orderedReadEntries() : source.object2ObjectEntrySet();
    }

    public ReadEntries<K, V> orderedReadEntries() {
        if (readEntries == null) readEntries = new ReadEntries<>(this, super.object2ObjectEntrySet());
        return readEntries;
    }

    InfinitySourceRows sourceRows() { return sourceDisabled ? null : sourceRows; }

    private ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> sourceListing(
            KeyCounter target, NativeStockCounterAccess access) {
        if (!InfinitySourceRows.ENABLED || sourceDisabled || sourceWriting == null || sourceWriting.get()
                || containsNullKey || size < 64) return null;
        Thread reader = Thread.currentThread();
        if (sourceReader == null) {
            synchronized (this) {
                if (sourceReader == null) sourceReader = reader;
            }
        }
        if (sourceReader != reader || sourceWriting.get()) return null;
        var current = sourceRows;
        if (current == null) {
            current = InfinitySourceRows.capture(key, value, n, size);
            if (current == null || sourceDisabled) return null;
            sourceRows = current;
        }
        return current.listing(this, target, access);
    }

    ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> nativeSourceSuffix(int before, int count) {
        // The original read-only fastutil cursor captures its count and initial slot, then
        // fetches the current backing array on every nextEntry. Never open a new full iterator.
        return new ObjectIterator<>() {
            private int remaining = count;
            private int position = before;
            private final InfinitySourceRows.Row row = new InfinitySourceRows.Row();
            @Override public boolean hasNext() { return remaining != 0; }
            @Override public Object2ObjectMap.Entry<AEKey, BigInteger> next() {
                if (!hasNext()) throw new NoSuchElementException();
                remaining--;
                Object[] current = key;
                do {
                    // No iterator.remove occurs: native MapIterator.wrapped is null on exhaustion.
                    if (--position < 0) throw new NullPointerException("Native key removed during listing");
                } while (current[position] == null);
                row.read(key[position], value[position]);
                return row;
            }
        };
    }

    Object residentValueAt(int slot) { return value[slot]; }

    AEKey residentRepresentative(AEKey supplied, BigInteger expected) {
        // The caller has pinned this native map layout and the supplied key's equality.
        // Fastutil updates the value on an equal put and keeps the map's existing key.
        if (owner != Thread.currentThread() || writing || unavailable) return null;
        Object[] residents = key;
        Object[] quantities = value;
        int currentMask = mask;
        if (residents.length != quantities.length || residents.length != currentMask + 2) return null;
        int slot = HashCommon.mix(supplied.hashCode()) & currentMask;
        for (Object stored; (stored = residents[slot]) != null; slot = (slot + 1) & currentMask) {
            if (supplied.equals(stored)) {
                return stored.getClass() == supplied.getClass() && expected.equals(quantities[slot])
                        ? (AEKey) stored : null;
            }
        }
        return null;
    }

    boolean residentRevoked() {
        // A foreign writer or escaped mutable view sets this before it touches the native map.
        return unavailable;
    }

    boolean residentStillPublished(Observation expected) {
        State published = state;
        // Every supported owner write opens the publication, including an ordinary quantity replacement.
        // Unknown mutable views revoke it before escape. An alias-only change to a chemical never
        // rewrites any source slot. Its own row still reads the live chemical through native code.
        return owner == Thread.currentThread() && !unavailable && !writing && published != null && !published.pending
                && published.latest == expected && expected.longDelta().source().latest() == expected.longDelta();
    }

    ResidentInfinityRows seedResidentRows(KeyCounter target, Observation observed) {
        return containsNullKey || size < 64 ? null : ResidentInfinityRows.seed(this, target, observed, key, value, n, size);
    }

    public Collection<V> readAmounts() {
        if (readAmounts == null) readAmounts = Collections.unmodifiableCollection(super.values());
        return readAmounts;
    }

    public record ExactChange(AEKey key, BigInteger before, BigInteger after) {}

    public static final class Observation {
        private final State state;
        private final CompositeStoragePublication.Delta<AEKey> longDelta;
        private final List<ExactChange> exactChanges;

        private Observation(State state, CompositeStoragePublication.Delta<AEKey> longDelta, List<ExactChange> exactChanges) {
            this.state = state;
            this.longDelta = longDelta;
            this.exactChanges = exactChanges;
        }

        public CompositeStoragePublication.Delta<AEKey> longDelta() { return longDelta; }
        public List<ExactChange> exactChanges() { return exactChanges; }

        public boolean retainsLayout(Observation previous) {
            return previous != null && longDelta.retainsLayout(previous.longDelta);
        }

        /** Null means a new authoritative seed is needed. */
        public List<ExactChange> exactChangesSince(Observation previous) {
            if (previous == null || state.owner != Thread.currentThread() || longDelta.source() != previous.longDelta.source()
                    || longDelta.source().latest() != longDelta) return null;
            if (previous == this) return List.of();
            if (longDelta.previousGeneration() == previous.longDelta.generation()) return exactChanges;
            return retainsLayout(previous) ? state.exactChangesAfter(previous.longDelta.generation()) : null;
        }
    }

    private record ExactBatch(long generation, List<ExactChange> changes) {}

    private static final class State {
        private final Thread owner = Thread.currentThread();
        private final CompositeStoragePublication<AEKey> longSource = new CompositeStoragePublication<>();
        private final Map<AEKey, ExactChange> dirty = new LinkedHashMap<>();
        private Observation latest;
        private boolean pending;
        private ArrayDeque<ExactBatch> history;
        private long retainedFrom;
        private int retained;

        private void beginWrite() {
            if (!pending) {
                longSource.beginUpdate();
                pending = true;
            }
        }

        private boolean record(AEKey key, BigInteger before, BigInteger after) {
            var change = dirty.get(key);
            if (change != null && !change.after().equals(before)) return false;
            var original = change == null ? before : change.before();
            if (original.equals(after)) {
                dirty.remove(key);
            } else {
                dirty.put(key, new ExactChange(key, original, after));
            }
            // The next reader can consume this complete delta even when it is too
            // large to keep in the bounded history that bridges missed observations.
            return true;
        }

        private Observation observe() {
            if (latest == null) beginWrite();
            if (pending) {
                for (var change : dirty.values()) {
                    longSource.record(change.key(), clamp(change.before()), clamp(change.after()));
                }
                longSource.finishUpdate(true);
                var token = longSource.latest();
                if (token == null) return null;
                var previous = latest;
                latest = new Observation(this, token, List.copyOf(dirty.values()));
                retainExactChanges(previous);
                dirty.clear();
                pending = false;
            }
            return longSource.latest() == latest.longDelta() ? latest : null;
        }

        private void retainExactChanges(Observation previous) {
            int count = latest.exactChanges.size();
            if (!latest.retainsLayout(previous) || count > MAX_RETAINED_EXACT_CHANGES) {
                if (history != null) history.clear();
                retained = 0;
                retainedFrom = latest.longDelta.generation();
                return;
            }
            if (count == 0) return;
            if (history == null) history = new ArrayDeque<>();
            while (retained + count > MAX_RETAINED_EXACT_CHANGES) {
                var expired = history.removeFirst();
                retainedFrom = expired.generation();
                retained -= expired.changes().size();
            }
            history.addLast(new ExactBatch(latest.longDelta.generation(), latest.exactChanges));
            retained += count;
        }

        private List<ExactChange> exactChangesAfter(long generation) {
            if (generation < retainedFrom) return null;
            if (history == null || history.isEmpty()) return List.of();
            var combined = new LinkedHashMap<AEKey, ExactChange>();
            for (var batch : history) {
                if (batch.generation() <= generation) continue;
                for (var change : batch.changes()) {
                    var preceding = combined.get(change.key());
                    if (preceding == null) combined.put(change.key(), change);
                    else if (!preceding.after().equals(change.before())) return null;
                    else combined.put(change.key(), new ExactChange(preceding.key(), preceding.before(), change.after()));
                }
            }
            combined.values().removeIf(change -> change.before().equals(change.after()));
            return List.copyOf(combined.values());
        }

        private static long clamp(BigInteger amount) {
            return amount.compareTo(LONG_MAX) > 0 ? Long.MAX_VALUE : amount.longValue();
        }
    }

    public static final class ReadEntries<K, V> extends AbstractObjectSet<Object2ObjectMap.Entry<K, V>>
            implements Object2ObjectMap.FastEntrySet<K, V> {
        private final InfinityStockOwnerMap<K, V> owner;
        private final Object2ObjectMap.FastEntrySet<K, V> entries;

        private ReadEntries(InfinityStockOwnerMap<K, V> owner, Object2ObjectMap.FastEntrySet<K, V> entries) {
            this.owner = owner;
            this.entries = entries;
        }

        public ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> sourceListing(
                KeyCounter target, NativeStockCounterAccess access) {
            return owner.sourceListing(target, access);
        }

        public InfinityStockOwnerMap<?, ?> publishingOwner() { return owner; }

        @Override public int size() {
            return entries.size();
        }

        @Override public ObjectIterator<Object2ObjectMap.Entry<K, V>> iterator() {
            return readOnly(false);
        }

        @Override public ObjectIterator<Object2ObjectMap.Entry<K, V>> fastIterator() {
            return readOnly(true);
        }

        private ObjectIterator<Object2ObjectMap.Entry<K, V>> readOnly(boolean reuse) {
            var rows = entries.fastIterator();
            return new ObjectIterator<>() {
                private final ReadEntry<K, V> cursor = reuse ? new ReadEntry<>() : null;

                @Override public boolean hasNext() {
                    return rows.hasNext();
                }

                @Override public Object2ObjectMap.Entry<K, V> next() {
                    var row = rows.next();
                    if (cursor == null) return new AbstractObject2ObjectMap.BasicEntry<>(row.getKey(), row.getValue());
                    cursor.update(row);
                    return cursor;
                }
            };
        }
    }

    private static final class ReadEntry<K, V> extends AbstractObject2ObjectMap.BasicEntry<K, V> {
        private void update(Object2ObjectMap.Entry<K, V> row) {
            key = row.getKey();
            value = row.getValue();
        }
    }
}
