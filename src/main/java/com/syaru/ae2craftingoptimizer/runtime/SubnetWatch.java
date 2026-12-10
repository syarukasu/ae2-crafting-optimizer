package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.api.MountTable;
import com.syaru.ae2craftingoptimizer.api.TrackedCell;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import it.unimi.dsi.fastutil.objects.ReferenceArrayList;
import java.util.List;

/**
 * Whether a mount that shows another grid's network storage (a storage bus on the ME interface of a storage
 * subnet, also through Crazy AE2 Addons' tracking wrapper) would list anything else than at its last listing.
 *
 * <p>Such a mount lists the subnet's network storage, which lists every subnet mount live. Its listing is
 * known unchanged only while the mount still reaches the same subnet storage through wrappers that pass the
 * listing through ({@link CellBinding#unwrap}), the subnet's mount table did not change (its generation), and
 * every subnet mount is a tracked cell whose journal version and backing store are those seen right after the
 * last listing: a tracked cell's contents change only through its own MODULATE insert and extract, which move
 * its version. The check reads the cells themselves, not the subnet's published storage version, which its
 * own ledger moves only at its next update (a tick later for one grid order), so the rows equal what a listing
 * would give at every update. Anything else (a subnet storage bus, a filtering handler, an unknown wrapper, a
 * listing in progress) is listed at every update as before.</p>
 */
final class SubnetWatch {
    private final MEStorage mount;
    /** Per subnet mount, in listing order: the tracked cell, then its backing store. */
    private final ReferenceArrayList<Object> seen = new ReferenceArrayList<>();
    private final LongArrayList versions = new LongArrayList();
    private MountTable table;
    private int generation;
    private boolean valid;

    SubnetWatch(MEStorage mount) {
        this.mount = mount;
    }

    /** Whether the mount would list exactly what it listed before the last {@link #listed()}. */
    boolean unchanged() {
        MountTable now = valid ? subnet() : null;
        return now != null && now == table && now.aco$mountGeneration() == generation && cellsUnchanged(now);
    }

    /** The mount has just been listed: remembers the subnet's state, if it is one of tracked cells only. */
    void listed() {
        seen.clear();
        versions.clear();
        table = subnet();
        valid = table != null && record(table);
        generation = valid ? table.aco$mountGeneration() : 0;
    }

    /** The mount left the network. */
    void forget() {
        valid = false;
        table = null;
        seen.clear();
        versions.clear();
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

    private boolean cellsUnchanged(MountTable subnet) {
        int index = 0;
        for (List<MEStorage> priority : subnet.aco$mounts().values()) {
            for (MEStorage inner : priority) {
                if (!same(index, inner)) {
                    return false;
                }
                index++;
            }
        }
        return index == versions.size();
    }

    /** Whether subnet mount {@code index} is still the cell seen there, on the same store, at the same version. */
    private boolean same(int index, MEStorage inner) {
        TrackedCell cell = index < versions.size() ? cell(inner) : null;
        return cell != null && seen.get(2 * index) == cell && seen.get(2 * index + 1) == cell.aco$storeIdentity()
                && versions.getLong(index) == cell.aco$trackState().version();
    }

    private static TrackedCell cell(MEStorage inner) {
        TrackedCell cell = CellBinding.trackedCell(inner);
        return cell == null || ForeignMixins.ledgerVetoed(cell.getClass()) ? null : cell;
    }
}
