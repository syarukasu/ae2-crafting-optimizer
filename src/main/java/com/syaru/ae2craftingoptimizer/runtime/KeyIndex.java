package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;

/**
 * Dense integer ids for {@link AEKey}s over the v3 core's {@link com.syaru.ae2craftingoptimizer.v3.core.KeyIndex}
 * (M1). {@link #GLOBAL} serves the server-wide waiting mask and the v3 jobs, whose tables stay valid
 * across grids; each network ledger owns a private instance so that its arrays stay proportional to
 * its own keys. Server thread only.
 */
public final class KeyIndex {
    public static final KeyIndex GLOBAL = new KeyIndex();

    private final com.syaru.ae2craftingoptimizer.v3.core.KeyIndex<AEKey> ids =
            new com.syaru.ae2craftingoptimizer.v3.core.KeyIndex<>();

    /** The id of {@code key}, assigning the next free id on first sight. */
    public int id(AEKey key) {
        return ids.idOf(key);
    }

    /** The id of {@code key}, or -1 when it was never indexed. */
    public int peek(AEKey key) {
        return ids.lookup(key);
    }

    public AEKey key(int id) {
        return ids.keyOf(id);
    }

    /** One past the largest id handed out. */
    public int size() {
        return ids.size();
    }

    /** The v3 core index itself (v3 runtimes share {@link #GLOBAL}'s). */
    public com.syaru.ae2craftingoptimizer.v3.core.KeyIndex<AEKey> core() {
        return ids;
    }
}
