package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** A live DISK map whose native writer supplies previous amounts. Only layout changes reseed it. */
public final class DiskStockPublication {
    private final Object2LongMap<AEKey> amounts;
    private final Supplier<Object2LongMap<AEKey>> currentAmounts;
    private final Thread owner = Thread.currentThread();
    private final CompositeStoragePublication<AEKey> journal = new CompositeStoragePublication<>();
    private Map<AEKey, AEKey> representatives;
    private final Map<AEKey, Change> pending = new LinkedHashMap<>();
    private volatile boolean revoked;
    private int writers;
    private long revision;
    private long rejectedRevision = -1;

    public DiskStockPublication(Object2LongMap<AEKey> amounts, Supplier<Object2LongMap<AEKey>> currentAmounts) {
        this.amounts = amounts;
        this.currentAmounts = currentAmounts;
    }

    public boolean beginWrite(Object2LongMap<AEKey> target) {
        if (revoked) return false;
        if (Thread.currentThread() != owner || target != amounts) {
            revoked = true;
            journal.revoke();
            return false;
        }
        writers++;
        if (writers > 1) discardLayout();
        return true;
    }

    public void recordPut(Object key, long previous, long current) {
        if (previous <= 0 || current <= 0 || !(key instanceof AEKey material) || !supports(material)) {
            discardLayout();
        } else if (previous != current) {
            revision++;
            if (representatives == null) return;
            var representative = representatives.get(material);
            if (representative == null) {
                discardLayout();
                return;
            }
            var change = pending.get(representative);
            if (change == null) pending.put(representative, new Change(previous, current));
            else if (change.after == previous) change.after = current;
            else discardLayout();
        }
    }

    public void discardLayout() {
        revision++;
        representatives = null;
        pending.clear();
        journal.discardUntrackedUpdate();
    }

    public void endWrite() {
        writers--;
    }

    public boolean append(StorageBusReadSet<AEKey> target) {
        if (!canRead() || rejectedRevision == revision) return false;
        boolean newLayout = representatives == null;
        if (newLayout) {
            var seed = new HashMap<AEKey, AEKey>();
            for (var entry : amounts.object2LongEntrySet()) {
                var key = entry.getKey();
                if (key == null || !supports(key) || entry.getLongValue() <= 0) {
                    rejectedRevision = revision;
                    return false;
                }
                seed.put(key, key);
            }
            representatives = seed;
        }
        if (newLayout || !pending.isEmpty()) {
            if (!journal.beginUpdate()) return false;
            boolean success = false;
            try {
                if (newLayout) journal.recordLayoutChange();
                pending.forEach((key, change) -> journal.record(key, change.before, change.after));
                pending.clear();
                success = true;
            } finally {
                journal.finishUpdate(success);
            }
        }
        long publishedRevision = revision;
        var token = journal.latest();
        return token != null && target.addNativeExact(journal,
                key -> stillPublished(publishedRevision) ? readAmount(key) : BigInteger.valueOf(-1L),
                () -> stillPublished(publishedRevision));
    }

    private BigInteger readAmount(AEKey key) {
        return supports(key) ? BigInteger.valueOf(amounts.getLong(key)) : BigInteger.ZERO;
    }

    private boolean stillPublished(long expectedRevision) {
        return revision == expectedRevision && canRead();
    }

    private boolean canRead() {
        return Thread.currentThread() == owner && !owner.isInterrupted() && !revoked && writers == 0
                && currentAmounts.get() == amounts
                && amounts.getClass() == Object2LongOpenHashMap.class && amounts.defaultReturnValue() == 0L
                && NativeStockCounterAccess.hasPinnedOpenHashTable() && OrderedExecutionFeatures.storage();
    }

    private static boolean supports(AEKey key) {
        return ResidentStockOwners.plainKey(key.getClass()) && (!(key instanceof AEFluidKey fluid) || !fluid.hasTag());
    }

    private static final class Change {
        private final long before;
        private long after;

        private Change(long before, long after) {
            this.before = before;
            this.after = after;
        }
    }
}
