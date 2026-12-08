package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.DriveWatcher;
import appeng.me.storage.MEInventoryHandler;
import com.syaru.ae2craftingoptimizer.api.DelegateView;
import com.syaru.ae2craftingoptimizer.api.FilterView;
import com.syaru.ae2craftingoptimizer.api.TrackedCell;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/**
 * The link between one mounted inventory and the tracked cell it lists unchanged. A binding is
 * trusted only after a full listing of the mount matched the cell's per-key answer row by row, and
 * only while no other mounted binding shares the cell's backing store.
 */
final class CellBinding {
    static final int UNCHANGED = 0;
    static final int JOURNAL = 1;
    static final int FULL = 2;
    private static final ReferenceOpenHashSet<Object> BOUND_STORES = new ReferenceOpenHashSet<>();

    private final MEStorage mount;
    private final TrackedCell cell;
    private final Object store;
    private long seenVersion;
    private boolean trusted;

    private CellBinding(MEStorage mount, TrackedCell cell, Object store) {
        this.mount = mount;
        this.cell = cell;
        this.store = store;
    }

    /** A binding for {@code mount}, or null when the mount must be listed every update. */
    static CellBinding bind(MEStorage mount) {
        TrackedCell tracked = trackedCell(mount);
        if (tracked == null || ForeignMixins.ledgerVetoed(tracked.getClass())) {
            return null;
        }
        Object store = tracked.aco$storeIdentity();
        return store != null && BOUND_STORES.add(store) ? new CellBinding(mount, tracked, store) : null;
    }

    private static TrackedCell trackedCell(MEStorage mount) {
        MEStorage inner = isPlainHandler(mount) ? unfiltered(mount) : mount;
        return inner instanceof TrackedCell tracked ? tracked : null;
    }

    /** AE2's drive slot wrapper and plain handler list their delegate unless they filter. */
    private static boolean isPlainHandler(MEStorage mount) {
        return mount.getClass() == DriveWatcher.class || mount.getClass() == MEInventoryHandler.class;
    }

    private static MEStorage unfiltered(MEStorage handler) {
        boolean filters = !(handler instanceof FilterView filter) || filter.aco$filtersListing();
        return !filters && handler instanceof DelegateView view ? view.aco$delegate() : null;
    }

    /** How {@code reader} must bring its rows up to date. */
    int mode(Object reader) {
        TrackedCellState state = cell.aco$trackState();
        if (!trusted || cell.aco$storeIdentity() != store || trackedCell(mount) != cell
                || !state.journalUsableBy(reader)) {
            return FULL;
        }
        return state.version() == seenVersion ? UNCHANGED : JOURNAL;
    }

    /** Applies the journal of touched keys to {@code rows} and the totals. Returns the key count. */
    int drain(Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals) {
        TrackedCellState state = cell.aco$trackState();
        int count = state.dirtyKeys().size();
        for (AEKey key : state.dirtyKeys()) {
            long now = cell.aco$listedAmount(key);
            long before = now == 0 ? rows.removeLong(key) : rows.put(key, now);
            totals.add(key, now - before);
        }
        state.drained();
        seenVersion = state.version();
        return count;
    }

    /** After a full listing of the mount: trust the journal only if every row matches the cell. */
    void afterFullListing(Object reader, Object2LongMap<AEKey> rows) {
        TrackedCellState state = cell.aco$trackState();
        trusted = cell.aco$storeIdentity() == store;
        for (Object2LongMap.Entry<AEKey> row : rows.object2LongEntrySet()) {
            if (cell.aco$listedAmount(row.getKey()) != row.getLongValue()) {
                trusted = false;
                break;
            }
        }
        if (trusted) {
            state.claim(reader);
        }
        seenVersion = state.version();
    }

    void unbind(Object reader) {
        cell.aco$trackState().release(reader);
        BOUND_STORES.remove(store);
    }
}
