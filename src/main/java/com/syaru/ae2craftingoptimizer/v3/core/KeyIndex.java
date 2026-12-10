package com.syaru.ae2craftingoptimizer.v3.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Network-scoped bidirectional mapping between external keys ({@code AEKey}) and dense {@code int} IDs.
 *
 * <p>Eliminates {@link HashMap} lookups and wrapper allocations inside inner crafting loops.
 *
 * @param <K> key type (bound to {@code appeng.api.stacks.AEKey} in the Forge integration layer)
 */
public final class KeyIndex<K> {

    /** Sentinel returned by {@link #lookup(Object)} when a key has never been registered. */
    public static final int ABSENT = -1;

    private static final int INITIAL_CAPACITY = 64;

    private final Map<K, Integer> keyToId;
    private final List<K> idToKey;

    /** Creates an empty key index. */
    public KeyIndex() {
        this.keyToId = new HashMap<>(INITIAL_CAPACITY);
        this.idToKey = new ArrayList<>(INITIAL_CAPACITY);
    }

    /**
     * Returns the dense integer ID for {@code key}, assigning a new ID if unseen.
     *
     * @param key non-null key
     * @return non-negative dense ID
     */
    public int idOf(final K key) {
        Objects.requireNonNull(key, "key");
        final Integer existing = this.keyToId.get(key);
        if (existing != null) {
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
     * @return dense ID, or {@link #ABSENT} if not present
     */
    public int lookup(final K key) {
        if (key == null) {
            return ABSENT;
        }
        final Integer existing = this.keyToId.get(key);
        return existing == null ? ABSENT : existing;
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

    /**
     * Returns the number of registered keys.
     *
     * @return key count
     */
    public int size() {
        return this.idToKey.size();
    }
}
