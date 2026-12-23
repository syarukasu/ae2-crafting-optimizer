package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.v3.core.KeyIndex;
import com.syaru.ae2craftingoptimizer.v3.mask.WaitingBitMask;

/**
 * The server-wide dense ids, released when the server stops. Key ids ({@link KeyIndex#GLOBAL}) and pattern ids
 * ({@link PatternIds}) live as long as the server: jobs, their tables and saved states, the waiting mask and every grid's
 * ledger read them. Once the server stopped, its CPUs, jobs, tickers and return store are gone, so nothing holds an
 * id any more; the ids are forgotten with the waits counted over them, and the keys and patterns of the world left
 * are no longer kept. A world entered again (single player) hands out ids from 0, as a fresh server does; a saved
 * job keeps its keys and patterns by name and value, not by id ({@link JobCodec}), so it reads back the same.
 */
public final class ServerIds {
    private ServerIds() {
    }

    /** Forgets every server-wide id; only after the server stopped ({@code ServerStoppedEvent}), jobs and tickers cleared. */
    public static void release() {
        WaitingBitMask.SHARED.clearAll();
        PatternIds.clear();
        KeyIndex.GLOBAL.clear();
    }
}
