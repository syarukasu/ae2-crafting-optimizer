package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
import it.unimi.dsi.fastutil.objects.AbstractObject2ObjectMap;
import it.unimi.dsi.fastutil.objects.AbstractObjectSet;
import it.unimi.dsi.fastutil.objects.Object2ObjectFunction;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import java.math.BigInteger;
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
    private final transient Thread owner = Thread.currentThread();
    private transient volatile boolean unavailable;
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
        if (unavailable || owner != Thread.currentThread() || writing) return null;
        if (chemicalRows != null) {
            for (var row : chemicalRows.entrySet()) {
                // AppMek exposes the wrapped stack. An alias can change its primary key
                // (e.g. emptying the stack) without calling an owner map writer.
                if (row.getValue().getPrimaryKey() != row.getKey()) {
                    revokePublication();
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
            revokePublication();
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
            revokePublication();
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
        if ((before == null || after == null) && key.getClass() != AEItemKey.class
                && key.getClass() != AEFluidKey.class) {
            var primary = key.getPrimaryKey();
            if (after != null) {
                if (chemicalRows == null) chemicalRows = new IdentityHashMap<>();
                if (chemicalRows.put(primary, key) != null) revokePublication();
            } else if (chemicalRows == null || chemicalRows.remove(primary) == null) {
                revokePublication();
            }
        }
        if (current == null || unavailable) return;
        // A membership change can move slots or replace the key representative
        // even if a later write restores the original quantity before publication.
        if (before == null || after == null) current.longSource.recordLayoutChange();
        if (!current.record(key, before == null ? BigInteger.ZERO : before,
                after == null ? BigInteger.ZERO : after)) reset();
    }

    private void finishMutation(boolean success) {
        if (!success) revoke();
        writing = false;
    }

    private static boolean stableKey(AEKey key) {
        return key != null && (key.getClass() == AEItemKey.class
                || key.getClass() == AEFluidKey.class && !((AEFluidKey) key).hasTag() || VerifiedChemicalKey.matches(key));
    }

    private void reset() {
        var current = state;
        if (current != null) current.longSource.revoke();
        state = null;
    }

    private void revoke() {
        if (InfinitySourceRows.ENABLED) disableSourceRows();
        revokePublication();
    }

    private void disableSourceRows() {
        sourceDisabled = true;
        sourceRows = null;
    }

    private void revokePublication() {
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
            if (writing) current.longSource.recordLayoutChange();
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

    public record Observation(CompositeStoragePublication.Delta<AEKey> longDelta, List<ExactChange> exactChanges) {
        public boolean retainsLayout(Observation previous) {
            return previous != null && longDelta.retainsLayout(previous.longDelta);
        }

        /** Null means a new authoritative seed is needed. */
        public List<ExactChange> exactChangesSince(Observation previous) {
            if (previous == null || longDelta.source() != previous.longDelta.source()
                    || longDelta.source().latest() != longDelta) return null;
            if (previous == this) return List.of();
            return longDelta.previousGeneration() == previous.longDelta.generation() ? exactChanges : null;
        }
    }

    private static final class State {
        private final CompositeStoragePublication<AEKey> longSource = new CompositeStoragePublication<>();
        private final Map<AEKey, ExactChange> dirty = new LinkedHashMap<>();
        private Observation latest;
        private boolean pending;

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
                latest = new Observation(token, List.copyOf(dirty.values()));
                dirty.clear();
                pending = false;
            }
            return longSource.latest() == latest.longDelta() ? latest : null;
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
