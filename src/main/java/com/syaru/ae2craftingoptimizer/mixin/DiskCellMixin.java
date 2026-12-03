package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.DiskStockPublication;
import com.syaru.ae2craftingoptimizer.integration.storage.OrderedStockOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.SmallStock;
import com.syaru.ae2craftingoptimizer.integration.storage.SmallStockEndpoint;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusReadSet;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusRowTransfer;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "io.github.projectet.ae2things.storage.DISKCellInventory", remap = false)
public abstract class DiskCellMixin implements SmallStockEndpoint {
    @Shadow(remap = false) private Object2LongMap<AEKey> storedAmounts;
    @Unique private volatile SmallStock aco$orderedtracker;
    @Unique private volatile DiskStockPublication aco$trackedAmounts;

    @Override public boolean aco$appendTrackedStock(StorageBusReadSet<AEKey> target) {
        if (!OrderedExecutionFeatures.storage() || !StorageBusRowTransfer.onServerThread()
                || !OrderedStockOwners.knownSmallOwner(getClass()) || !WriteOwners.CELLS.get(getClass())
                || storedAmounts == null || storedAmounts.getClass() != Object2LongOpenHashMap.class
                || !NativeStockCounterAccess.hasPinnedOpenHashTable()) return false;
        var tracked = aco$trackedAmounts;
        if (tracked == null) {
            tracked = new DiskStockPublication(storedAmounts, () -> storedAmounts);
            aco$trackedAmounts = tracked;
        }
        return tracked.append(target);
    }

    @Override public SmallStock aco$orderedstock() {
        if (!OrderedExecutionFeatures.storage() || !OrderedStockOwners.knownSmallOwner(getClass())) return null;
        if (aco$orderedtracker == null && storedAmounts != null) {
            aco$orderedtracker = new SmallStock(this, this::aco$orderedrows, WriteOwners.CELLS.get(getClass()));
        }
        return aco$orderedtracker;
    }

    @Redirect(method = {"insert", "extract", "loadCellItems"}, at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;put(Ljava/lang/Object;J)J"),
            require = 3, allow = 3)
    private long aco$trackAmountWrite(Object2LongMap<AEKey> target, Object key, long amount) {
        var tracker = aco$orderedtracker;
        boolean tracked = tracker != null && tracker.beginWrite();
        var dense = aco$trackedAmounts;
        boolean publish = dense != null && dense.beginWrite(target);
        try {
            long previous = target.put((AEKey) key, amount);
            if (publish) dense.recordPut(key, previous, amount);
            return previous;
        } catch (RuntimeException | Error failure) {
            if (publish) dense.discardLayout();
            throw failure;
        } finally {
            if (publish) dense.endWrite();
            if (tracked) tracker.endWrite();
        }
    }

    @Redirect(method = "extract", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;remove(Ljava/lang/Object;J)Z"),
            require = 1, allow = 1)
    private boolean aco$trackRemoval(Object2LongMap<AEKey> target, Object key, long amount) {
        var tracker = aco$orderedtracker;
        boolean tracked = tracker != null && tracker.beginWrite();
        var dense = aco$trackedAmounts;
        boolean publish = dense != null && dense.beginWrite(target);
        try {
            boolean removed = target.remove(key, amount);
            if (publish && removed) dense.discardLayout();
            return removed;
        } catch (RuntimeException | Error failure) {
            if (publish) dense.discardLayout();
            throw failure;
        } finally {
            if (publish) dense.endWrite();
            if (tracked) tracker.endWrite();
        }
    }

    private static final class WriteOwners {
        private static final String DISK = "io.github.projectet.ae2things.storage.DISKCellInventory";
        private static final String ACO = "ae2_crafting_optimizer.mixins.json:DiskCellMixin";
        private static final String MEGA = "ae2_mega_things.mixins.json:MixinDISKCellInventory";
        private static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical(DISK, Set.of(ACO), Set.of(ACO, MEGA));
        private static final ClassValue<Boolean> CELLS = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                return VERIFIED && (type.getName().equals(DISK)
                        || ScopedTransformOwners.matchesPhysical(type.getName(), Set.of(), Set.of()));
            }
        };
    }

    @Unique private List<SmallStock.Row> aco$orderedrows() {
        if (storedAmounts == null
                || storedAmounts.getClass() != Object2LongOpenHashMap.class
                || storedAmounts.size() > 8) return null;
        var rows = new ArrayList<SmallStock.Row>(storedAmounts.size());
        for (var entry : storedAmounts.object2LongEntrySet()) {
            SmallStock.Row value = SmallStock.row(entry.getKey(), entry.getLongValue());
            if (value == null) return null;
            rows.add(value);
        }
        return rows;
    }
}
