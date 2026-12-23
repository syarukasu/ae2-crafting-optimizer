package com.syaru.ae2craftingoptimizer.v3.core;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.Objects;

/**
 * Bidirectional mapping between external keys and dense {@code int} ids, the one key index of ACO.
 * {@link #GLOBAL} serves the server-wide waiting mask, the v3 jobs and their tables, which stay valid across
 * grids; each network ledger owns a private index so that its arrays stay proportional to its own keys.
 * Lookups neither box nor allocate. Server thread only. {@link #GLOBAL} is cleared when the server stops, so a world
 * entered again starts from id 0 and the keys of the world left are not kept.
 *
 * @param <K> key type ({@code appeng.api.stacks.AEKey} for every live index)
 */
public final class KeyIndex<K> {
    /** The server-wide index of AE keys. */
    public static final KeyIndex<AEKey> GLOBAL = new KeyIndex<>();

    /** Sentinel returned by {@link #lookup(Object)} when a key has never been registered. */
    public static final int ABSENT = -1;

    private static final int INITIAL_CAPACITY = 64;

    private final Object2IntOpenHashMap<K> keyToId;
    private final ObjectArrayList<K> idToKey;
    /** How many times this index was cleared: an id read under another generation names another key, or none. */
    private int generation;

    /** Creates an empty key index. */
    public KeyIndex() {
        this.keyToId = new Object2IntOpenHashMap<>(INITIAL_CAPACITY);
        this.keyToId.defaultReturnValue(ABSENT);
        this.idToKey = new ObjectArrayList<>(INITIAL_CAPACITY);
    }

    /**
     * Returns the dense integer ID for {@code key}, assigning the next free id on first sight.
     *
     * @param key non-null key
     * @return non-negative dense ID
     */
    public int idOf(final K key) {
        Objects.requireNonNull(key, "key");
        final int existing = this.keyToId.getInt(key);
        if (existing != ABSENT) {
            return existing;
        }
        final int nextId = this.idToKey.size();
        this.idToKey.add(key);
        this.keyToId.put(key, nextId);
        return nextId;
    }

    /**
     * Looks up the dense ID for {@code key} without registering it.
     *
     * @param key key to query (may be {@code null})
     * @return dense ID, or {@link #ABSENT} if never indexed
     */
    public int lookup(final K key) {
        return key == null ? ABSENT : this.keyToId.getInt(key);
    }

    /**
     * Resolves a previously assigned dense ID back to its key.
     *
     * @param id valid dense ID in {@code [0, size())}
     * @return the original key
     */
    public K keyOf(final int id) {
        return this.idToKey.get(id);
    }

    /** One past the largest id handed out. */
    public int size() {
        return this.idToKey.size();
    }

    /**
     * Forgets every key: the next id handed out is 0 again. Only once nothing holds an id of this index any more
     * (for {@link #GLOBAL}: the server stopped, its jobs, CPUs and grids gone, {@code ServerIds#release}).
     */
    public void clear() {
        this.keyToId.clear();
        this.idToKey.clear();
        this.generation++;
    }

    /**
     * The index's generation: 0 at first, one more after each {@link #clear}. Whatever keeps ids beyond a server's
     * life (a form cached on a pattern object AE2 may reuse) keeps the generation they were read under and reads them
     * again when it differs.
     */
    public int generation() {
        return this.generation;
    }
}
