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
import it.unimi.dsi.fastutil.objects.ObjectSet;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;

/**
 * The link between one mounted inventory and the tracked cell it lists unchanged. A binding is
 * trusted only after a full listing of the mount matched the cell's per-key answer row by row, and
 * only while it owns the cell's backing store: a store listed by two mounts (duplicate mounts, copied
 * cells) is listed in full by every mount but the owner. A store replaced under the cell (an infinity
 * cell emptied or created) is claimed again and listed in full once.
 */
final class CellBinding {
    static final int UNCHANGED = 0;
    static final int JOURNAL = 1;
    static final int FULL = 2;
    private static final ReferenceOpenHashSet<Object> BOUND_STORES = new ReferenceOpenHashSet<>();
    private static final String TRACKING_STORAGE = "net.oktawia.crazyae2addons.tracking.TrackingMEStorage";
    private static final String STORAGE_BUS_HANDLER = "appeng.parts.storagebus.StorageBusPart$StorageBusInventory";
    static final int MAX_UNWRAP_DEPTH = 6;

    private final TrackedCell cell;
    private final ExcessRows excess = new ExcessRows();
    private Object store;
    private boolean owner;
    private long seenVersion;
    private boolean trusted;

    private CellBinding(TrackedCell cell) {
        this.cell = cell;
    }

    /** A binding for {@code mount}, or null when the mount must be listed every update. */
    static CellBinding bind(MEStorage mount) {
        TrackedCell tracked = trackedCell(mount);
        if (tracked == null || ForeignMixins.ledgerVetoed(tracked.getClass())) {
            return null;
        }
        CellBinding binding = new CellBinding(tracked);
        binding.claim(tracked.aco$storeIdentity());
        return binding;
    }

    /** The tracked cell that {@code mount} lists unchanged, or null. */
    static TrackedCell trackedCell(MEStorage mount) {
        return unwrap(mount) instanceof TrackedCell tracked ? tracked : null;
    }

    /**
     * The storage {@code mount} lists unchanged, behind every wrapper that only passes its delegate's listing
     * through: AE2's drive slot wrapper, plain handler and storage bus handler while they do not filter, and
     * Crazy AE2 Addons' tracking wrapper of an ME interface. Stops at the first other storage.
     */
    static MEStorage unwrap(MEStorage mount) {
        MEStorage current = mount;
        for (int depth = 0; depth < MAX_UNWRAP_DEPTH; depth++) {
            MEStorage inner = current == null ? null : step(current);
            if (inner == null || inner == current) {
                return current;
            }
            current = inner;
        }
        return current;
    }

    static MEStorage step(MEStorage current) {
        if (isPlainHandler(current)) {
            return unfiltered(current);
        }
        boolean tracking = TRACKING_STORAGE.equals(current.getClass().getName());
        return tracking && current instanceof DelegateView view ? view.aco$delegate() : null;
    }

    /** AE2's drive slot wrapper, plain handler and storage bus handler list their delegate unless they filter. */
    private static boolean isPlainHandler(MEStorage mount) {
        Class<?> type = mount.getClass();
        return type == DriveWatcher.class || type == MEInventoryHandler.class
                || STORAGE_BUS_HANDLER.equals(type.getName());
    }

    private static MEStorage unfiltered(MEStorage handler) {
        boolean filters = !(handler instanceof FilterView filter) || filter.aco$filtersListing();
        return !filters && handler instanceof DelegateView view ? view.aco$delegate() : null;
    }

    private void claim(Object now) {
        if (owner) {
            BOUND_STORES.remove(store);
        }
        store = now;
        owner = now != null && BOUND_STORES.add(now);
        trusted = false;
    }

    /** The cell this binding reads, when {@code mount} still lists it. */
    TrackedCell cell(MEStorage mount) {
        return trackedCell(mount) == cell ? cell : null;
    }

    /** How {@code reader}, the ledger of {@code mount}, must bring its rows up to date. */
    int mode(Object reader, MEStorage mount) {
        if (!ownsStore()) {
            return FULL;
        }
        TrackedCellState state = cell.aco$trackState();
        if (!trusted || trackedCell(mount) != cell || !state.journalUsableBy(reader)) {
            return FULL;
        }
        return state.version() == seenVersion ? UNCHANGED : JOURNAL;
    }

    /** Whether this binding owns the cell's current store; claims it otherwise (a full listing follows). */
    private boolean ownsStore() {
        Object now = cell.aco$storeIdentity();
        if (now != store) {
            claim(now);
            return false;
        }
        if (!owner) {
            owner = BOUND_STORES.add(store);
            return false;
        }
        return true;
    }

    /** Applies {@code reader}'s journal of touched keys to {@code rows} and the totals. Returns the key count. */
    int drain(Object reader, Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals) {
        TrackedCellState state = cell.aco$trackState();
        ObjectSet<AEKey> keys = state.dirtyKeys(reader);
        int count = keys.size();
        for (AEKey key : keys) {
            long now = cell.aco$listedAmount(key);
            long before = now == 0 ? rows.removeLong(key) : rows.put(key, now);
            totals.add(key, now - before);
            excess.settle(key, now, cell, totals);
        }
        state.drained(reader);
        seenVersion = state.version();
        return count;
    }

    /** After a full listing of {@code mount}: the saturated rows get their excess again. */
    void relisted(Object2LongMap<AEKey> rows, MEStorage mount, LedgerTotals totals) {
        excess.relisted(rows, cell(mount), totals);
    }

    /** After a full listing of the mount: trust the journal only if every row matches the cell. */
    void afterFullListing(Object reader, Object2LongMap<AEKey> rows) {
        TrackedCellState state = cell.aco$trackState();
        trusted = owner && cell.aco$storeIdentity() == store;
        for (Object2LongMap.Entry<AEKey> row : rows.object2LongEntrySet()) {
            if (!trusted || cell.aco$listedAmount(row.getKey()) != row.getLongValue()) {
                trusted = false;
                break;
            }
        }
        if (trusted) {
            state.claim(reader);
        }
        seenVersion = state.version();
    }

    /** The mount left: the excess leaves the totals and the journal is released. */
    void unbind(Object reader, LedgerTotals totals) {
        excess.withdraw(totals);
        cell.aco$trackState().release(reader);
        if (owner) {
            BOUND_STORES.remove(store);
            owner = false;
        }
    }
}
