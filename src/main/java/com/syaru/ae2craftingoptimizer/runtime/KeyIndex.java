package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.Arrays;

/**
 * Dense integer ids for {@link AEKey}s. {@link #GLOBAL} serves the server-wide waiting mask; each
 * network ledger owns a private instance so that its arrays stay proportional to its own keys.
 * Server thread only.
 */
public final class KeyIndex {
    public static final KeyIndex GLOBAL = new KeyIndex();

    private final Object2IntOpenHashMap<AEKey> ids = new Object2IntOpenHashMap<>();
    private AEKey[] keys = new AEKey[256];

    public KeyIndex() {
        ids.defaultReturnValue(-1);
    }

    /** The id of {@code key}, assigning the next free id on first sight. */
    public int id(AEKey key) {
        int id = ids.getInt(key);
        if (id >= 0) {
            return id;
        }
        id = ids.size();
        if (id == keys.length) {
            keys = Arrays.copyOf(keys, id * 2);
        }
        keys[id] = key;
        ids.put(key, id);
        return id;
    }

    /** The id of {@code key}, or -1 when it was never indexed. */
    public int peek(AEKey key) {
        return ids.getInt(key);
    }

    public AEKey key(int id) {
        return keys[id];
    }

    /** One past the largest id handed out. */
    public int size() {
        return ids.size();
    }
}
