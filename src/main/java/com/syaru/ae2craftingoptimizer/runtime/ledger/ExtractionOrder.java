package com.syaru.ae2craftingoptimizer.runtime.ledger;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.NetworkStorage;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import java.util.NavigableMap;
import java.util.function.Predicate;

/**
 * A network's extraction order between mount changes. Traversing a subnet retains the mounted
 * wrappers themselves, including filtering, tracking, duplicate mounts and live queued removals.
 * An inventory's contents and the result of an extraction are never cached.
 */
public final class ExtractionOrder {
    private final MEStorage[] mounts;
    private final Predicate<MEStorage> removing;

    public ExtractionOrder(NavigableMap<Integer, List<MEStorage>> priorities, Predicate<MEStorage> removing) {
        ObjectArrayList<MEStorage> ordered = new ObjectArrayList<>();
        for (var group : priorities.descendingMap().values()) {
            ordered.addAll(group);
        }
        this.mounts = ordered.toArray(new MEStorage[0]);
        this.removing = removing;
    }

    public static boolean supported(Object storage) {
        return storage.getClass() == NetworkStorage.class && !ForeignMixins.ledgerVetoed(NetworkStorage.class);
    }

    public long extract(AEKey key, long amount, Actionable mode, IActionSource source) {
        long taken = 0L;
        for (MEStorage storage : mounts) {
            if (taken >= amount) {
                break;
            }
            if (!removing.test(storage)) {
                taken += storage.extract(key, amount - taken, mode, source);
            }
        }
        return taken;
    }
}
