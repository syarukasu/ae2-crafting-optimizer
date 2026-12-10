package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import com.syaru.ae2craftingoptimizer.api.TrackedCell;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectLinkedOpenHashSet;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import java.util.List;

/**
 * How a mount that shows another grid's network storage (a storage bus on the ME interface of a storage
 * subnet, also through Crazy AE2 Addons' tracking wrapper) brings its rows up to date without listing the
 * subnet, as long as that is exact.
 *
 * <p>Such a mount lists the subnet's network storage, which lists every subnet mount live, in mount table
 * order, into one listing. The watch serves an update without that listing only while the mount still
 * reaches the same subnet storage through wrappers that pass the listing through ({@link CellBinding#unwrap}),
 * the subnet's mount table did not change (its generation), and every subnet mount is a tracked cell on the
 * backing store seen right after the last listing. A tracked cell's contents change only through its own
 * MODULATE insert and extract, which move its version and enter the touched key into the journal of every
 * reader subscribed to the cell; the watch is one of those readers, independent of the subnet grid's own
 * ledger. If no cell moved, nothing changed. If some did, the keys their journals hold are the only keys
 * whose listing can differ, and for each the listing is rebuilt exactly as AE2 builds it: every subnet mount,
 * in table order, adds its row the way its own {@code getAvailableStacks} does ({@link TrackedCell#aco$listInto}).
 * The check reads the cells themselves, not the subnet's published storage version, so the rows equal what a
 * listing would give at every update. Anything else (first sight, a mount table change, a store replaced, a
 * journal that overflowed, a subnet storage bus, a filtering handler, an unknown wrapper, a listing in
 * progress) is listed, and periodic resyncs list as before.</p>
 */
final class SubnetWatch {
    /** The mount must be listed. */
    static final int RELIST = -1;
    /** No subnet cell moved: the rows are those of a listing now. A positive verdict counts journal keys. */
    static final int UNCHANGED = 0;

    private final MEStorage mount;
    /** Per subnet mount, in listing order: the tracked cell, then its backing store. */
    private final ReferenceArrayList<Object> seen = new ReferenceArrayList<>();
    private final LongArrayList versions = new LongArrayList();
    private final ObjectLinkedOpenHashSet<AEKey> touched = new ObjectLinkedOpenHashSet<>();
    /** The subnet's network storage seen at the last listing; null when the mount must be listed. */
    private MountTable table;
    private int generation;

    SubnetWatch(MEStorage mount) {
        this.mount = mount;
    }

    /**
     * Brings {@code rows} (this mount's contribution, as of the last update) and the totals up to date
     * without listing the subnet, if that is exact. Returns {@link #RELIST} when it is not, {@link #UNCHANGED}
     * when no subnet cell moved, and otherwise the number of keys rebuilt from the journals.
     */
    int update(Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals) {
        int changed = changedSinceListing();
        if (changed <= 0) {
            return changed == 0 ? UNCHANGED : RELIST;
        }
        collectTouched();
        for (AEKey key : touched) {
            apply(key, listing(key), rows, totals);
        }
        int keys = touched.size();
        touched.clear();
        drainAll();
        return keys;
    }

    /** The moved subnet cells, or -1 when the mount no longer shows the same subnet table as listed. */
    private int changedSinceListing() {
        MountTable now = table == null ? null : subnet();
        boolean same = now != null && now == table && now.aco$mountGeneration() == generation;
        return same ? changedCells(now) : -1;
    }

    private static void apply(AEKey key, long listed, Object2LongOpenHashMap<AEKey> rows, LedgerTotals totals) {
        long before = listed == 0 ? rows.removeLong(key) : rows.put(key, listed);
        totals.add(key, listed - before);
    }

    /** The mount has just been listed: remembers the subnet's state, if it is one of tracked cells only. */
    void listed() {
        forget();
        MountTable now = subnet();
        if (now == null || !record(now)) {
            forget();
            return;
        }
        table = now;
        generation = now.aco$mountGeneration();
        for (int index = 0, size = versions.size(); index < size; index++) {
            cellAt(index).aco$trackState().claim(this);
        }
    }

    /** The mount left the network, or must be listed: the cells' journals are released. */
    void forget() {
        for (int index = 0, size = versions.size(); index < size; index++) {
            cellAt(index).aco$trackState().release(this);
        }
        table = null;
        seen.clear();
        versions.clear();
    }

    /** The keys the moved cells touched since the last update, from this watch's own journals. */
    private void collectTouched() {
        touched.clear();
        for (int index = 0, size = versions.size(); index < size; index++) {
            TrackedCellState state = cellAt(index).aco$trackState();
            if (versions.getLong(index) != state.version()) {
                touched.addAll(state.dirtyKeys(this));
            }
        }
    }

    /** Every cell's journal was applied: the versions seen are the current ones. */
    private void drainAll() {
        for (int index = 0, size = versions.size(); index < size; index++) {
            TrackedCellState state = cellAt(index).aco$trackState();
            state.drained(this);
            versions.set(index, state.version());
        }
    }

    /** What the subnet's listing holds for {@code key}: every mount adds its row in table order. */
    private long listing(AEKey key) {
        long listed = 0;
        for (int index = 0, size = versions.size(); index < size; index++) {
            listed = cellAt(index).aco$listInto(listed, key);
        }
        return listed;
    }

    private TrackedCell cellAt(int index) {
        return (TrackedCell) seen.get(2 * index);
    }

    /** The network storage of another grid the mount shows, when no listing of it is in progress. */
    private MountTable subnet() {
        MEStorage inner = CellBinding.unwrap(mount);
        boolean usable = inner instanceof MountTable found && !found.aco$mountsInUse()
                && !ForeignMixins.ledgerVetoed(inner.getClass());
        return usable ? (MountTable) inner : null;
    }

    private boolean record(MountTable subnet) {
        for (List<MEStorage> priority : subnet.aco$mounts().values()) {
            for (MEStorage inner : priority) {
                TrackedCell cell = cell(inner);
                if (cell == null) {
                    return false;
                }
                seen.add(cell);
                seen.add(cell.aco$storeIdentity());
                versions.add(cell.aco$trackState().version());
            }
        }
        return true;
    }

    /**
     * The subnet mounts whose cell moved since the last update, or -1 when a mount is no longer the cell seen
     * there on the same store, or a moved cell's journal cannot describe the change.
     */
    private int changedCells(MountTable subnet) {
        int index = 0;
        int changed = 0;
        for (List<MEStorage> priority : subnet.aco$mounts().values()) {
            for (MEStorage inner : priority) {
                int moved = moved(index, inner);
                if (moved < 0) {
                    return -1;
                }
                changed += moved;
                index++;
            }
        }
        return index == versions.size() ? changed : -1;
    }

    /** 0 when subnet mount {@code index} is unchanged, 1 when its cell moved and the journal says how, else -1. */
    private int moved(int index, MEStorage inner) {
        TrackedCell cell = index < versions.size() ? cell(inner) : null;
        if (!seenAt(index, cell)) {
            return -1;
        }
        TrackedCellState state = cell.aco$trackState();
        if (versions.getLong(index) == state.version()) {
            return 0;
        }
        return state.journalUsableBy(this) ? 1 : -1;
    }

    /** Whether {@code cell} is the cell seen at subnet mount {@code index}, on the same store. */
    private boolean seenAt(int index, TrackedCell cell) {
        return cell != null && seen.get(2 * index) == cell && seen.get(2 * index + 1) == cell.aco$storeIdentity();
    }

    private static TrackedCell cell(MEStorage inner) {
        TrackedCell cell = CellBinding.trackedCell(inner);
        return cell == null || ForeignMixins.ledgerVetoed(cell.getClass()) ? null : cell;
    }
}
