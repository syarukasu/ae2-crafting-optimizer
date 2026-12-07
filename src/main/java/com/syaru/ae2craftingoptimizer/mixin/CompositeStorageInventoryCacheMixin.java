package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStockLayout;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublication;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublicationAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusReadSet;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusRowTransfer;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.math.BigInteger;
import java.util.List;
import java.util.function.BooleanSupplier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "appeng.me.storage.CompositeStorage$InventoryCache", remap = false)
public abstract class CompositeStorageInventoryCacheMixin implements CompositeStoragePublicationAccess.Cache {
    @Shadow private KeyCounter frontBuffer;
    @Shadow private KeyCounter backBuffer;
    @Shadow public abstract boolean update();

    @Unique private CompositeStoragePublication<AEKey> aco$publication;
    @Unique private long aco$oldAmount;
    @Unique private volatile boolean aco$unownedListing;
    @Unique private CompositeStockLayout aco$publishedRows;
    @Unique private Thread aco$publishingThread;
    @Unique private boolean aco$expectNativeUpdate;
    @Unique private boolean aco$pureFilterKeys;
    @Unique private CompositeStockLayout.PrimaryOrder aco$preciseOrder;
    @Unique private CompositeStockLayout aco$preciseOrderLayout;
    @Unique private CompositeStoragePublication.Delta<AEKey> aco$preciseOrderGeneration;
    @Unique private Thread aco$nativeUpdateThread;
    @Unique private boolean aco$nativeUpdateRunning;
    @Unique private boolean aco$nativeFrontComplete;

    @Override
    public boolean aco$orderedemptyTable() {
        appeng.api.stacks.KeyCounter front = frontBuffer;
        if (front == null || front.getClass() != appeng.api.stacks.KeyCounter.class) return false;
        java.util.Map<?, ?> groups = (Object) front instanceof com.syaru.ae2craftingoptimizer.integration.storage.FilteredStockMerge.Counter counter ? counter.aco$storageGroups() : null;
        return groups != null && groups.isEmpty();
    }

    @Override
    public CompositeStoragePublication<AEKey> aco$subscribeToStoragePublication() {
        if (aco$publication == null) {
            aco$publication = new CompositeStoragePublication<>();
        }
        return aco$publication;
    }

    @Override
    public boolean aco$appendOrderedStock(StorageBusReadSet<AEKey> target, BooleanSupplier stillMounted) {
        if (aco$publishingThread == null && !aco$unownedListing) aco$publishCurrentFront();
        var rows = aco$publishedRows;
        var publication = aco$publication;
        if (aco$unownedListing || aco$publishingThread != Thread.currentThread()
                || rows == null || publication == null) {
            if (com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.TICKS > 0) {
                String reason = aco$unownedListing ? "foreignChild" : aco$publishingThread == null ? "unpublished"
                        : aco$publishingThread != Thread.currentThread() ? "thread" : "rows";
                com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.count("composite.decline." + reason, 1);
            }
            return false;
        }
        var snapshot = publication.latest();
        if (snapshot == null) return false;
        var front = frontBuffer;
        BooleanSupplier canRead = () -> aco$publishingThread == Thread.currentThread() && !aco$unownedListing
                && aco$publishedRows == rows && frontBuffer == front && publication.latest() == snapshot
                && stillMounted.getAsBoolean();
        BooleanSupplier valid = () -> canRead.getAsBoolean() && rows.chemicalIdentitiesStillMatch();
        return valid.getAsBoolean() && target.addNativeExact(publication, key -> canRead.getAsBoolean()
                ? CompositeStockLayout.readAmount(front, key) : BigInteger.valueOf(-1L), valid);
    }

    @Override
    public CompositeStoragePublicationAccess.PreciseStock aco$observePreciseStock(List<AEKey> filter,
            BooleanSupplier stillMounted) {
        if (aco$publishingThread == null && !aco$unownedListing) aco$publishCurrentFront();
        var publication = aco$publication;
        if (aco$unownedListing || aco$publishingThread != Thread.currentThread() || !aco$pureFilterKeys
                || publication == null) return null;
        var generation = publication.latest();
        if (generation == null || !stillMounted.getAsBoolean()) return null;
        var front = frontBuffer;
        if (filter.size() > 1) {
            var layout = aco$publishedRows;
            // An update that kept the published layout already checked the current front's group order.
            if (layout != aco$preciseOrderLayout || layout == null && aco$preciseOrderGeneration != generation) {
                aco$preciseOrder = CompositeStockLayout.capturePrimaryOrder(front, aco$preciseOrder);
                aco$preciseOrderLayout = layout;
            }
            aco$preciseOrderGeneration = generation;
        }
        var rows = CompositeStockLayout.readPreciseRows(front, filter, aco$preciseOrder);
        return rows == null ? null : new CompositeStoragePublicationAccess.PreciseStock(rows,
                () -> aco$publishingThread == Thread.currentThread() && aco$pureFilterKeys && !aco$unownedListing
                        && frontBuffer == front && publication.latest() == generation && stillMounted.getAsBoolean()
                        && CompositeStockLayout.preciseIdentitiesStillMatch(rows));
    }

    @Override
    public boolean aco$updateStoragePublication() {
        var thread = Thread.currentThread();
        if (aco$publishingThread != null && aco$publishingThread != thread) aco$unownedListing = true;
        if (!OrderedExecutionFeatures.storage()) return aco$updateAndPublish(false);
        if (!StorageBusRowTransfer.onServerThread() || aco$nativeUpdateRunning
                || aco$nativeUpdateThread != null && aco$nativeUpdateThread != thread) {
            aco$unownedListing = true;
            return update();
        }
        aco$nativeUpdateThread = thread;
        aco$nativeUpdateRunning = true;
        aco$nativeFrontComplete = false;
        try {
            boolean changed = aco$updateAndPublish(aco$canPublish());
            aco$nativeFrontComplete = true;
            return changed;
        } finally {
            aco$nativeUpdateRunning = false;
        }
    }

    @Unique
    private void aco$publishCurrentFront() {
        var publication = aco$publication;
        if (publication == null || aco$nativeUpdateRunning || !aco$nativeFrontComplete
                || aco$nativeUpdateThread != Thread.currentThread() || !aco$canPublish()) return;
        var rows = CompositeStockLayout.capture(frontBuffer, null);
        if (rows == null || !publication.beginUpdate()) return;
        boolean published = false;
        try {
            publication.recordLayoutChange();
            aco$publishedRows = rows;
            aco$pureFilterKeys = rows.hasPureFilterKeys();
            aco$publishingThread = Thread.currentThread();
            published = true;
            com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.count("composite.seedFromCurrentFront", 1);
        } finally {
            publication.finishUpdate(published);
        }
    }

    @Unique
    private boolean aco$canPublish() {
        return !aco$unownedListing && OrderedExecutionFeatures.storage()
                && StorageBusRowTransfer.onServerThread() && CompositeStockLayout.ownsRead();
    }

    @Unique
    private boolean aco$updateAndPublish(boolean certify) {
        var publication = aco$publication;
        if (publication == null || !publication.beginUpdate()) {
            aco$publishedRows = null;
            aco$pureFilterKeys = false;
            return update();
        }
        boolean success = false;
        var previousRows = aco$publishedRows;
        aco$publishedRows = null;
        try {
            aco$pureFilterKeys = certify;
            aco$expectNativeUpdate = true;
            boolean changed = update();
            if (certify && !aco$unownedListing) {
                aco$publishedRows = CompositeStockLayout.capture(frontBuffer, previousRows);
                aco$publishingThread = Thread.currentThread();
            }
            if (aco$publishedRows != previousRows) {
                publication.recordLayoutChange();
            }
            success = true;
            return changed;
        } finally {
            aco$expectNativeUpdate = false;
            if (!success) {
                aco$publishedRows = null;
                aco$pureFilterKeys = false;
            }
            publication.finishUpdate(success);
        }
    }

    @Inject(method = "update", at = @At("HEAD"), require = 1, allow = 1)
    private void aco$retireUntrackedPublication(CallbackInfoReturnable<Boolean> callback) {
        aco$nativeFrontComplete = false;
        if (aco$publishingThread != null && aco$publishingThread != Thread.currentThread()) {
            aco$unownedListing = true;
            return;
        }
        if (aco$expectNativeUpdate) {
            // A callback reached during this update cannot consume the wrapper's permission.
            aco$expectNativeUpdate = false;
        } else if (aco$publication != null) {
            aco$publishedRows = null;
            aco$pureFilterKeys = false;
            aco$publication.discardUntrackedUpdate();
        }
    }

    @Redirect(method = "update", at = @At(value = "INVOKE", target =
            "Lappeng/api/storage/MEStorage;getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V"), require = 1, allow = 1)
    private void aco$observeChildListing(MEStorage storage, KeyCounter target) {
        if (OrderedExecutionFeatures.storageRequested() && !aco$unownedListing
                && !CompositeStockLayout.ownsChild(storage.getClass())) {
            // Either buffer may still be retained by this child after a later mount change.
            com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.decline("composite.foreignListing", storage);
            aco$unownedListing = true;
        }
        storage.getAvailableStacks(target);
    }

    @Redirect(method = "update", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;get(Lappeng/api/stacks/AEKey;)J", ordinal = 0),
            require = 1)
    private long aco$comparePreviousAmount(KeyCounter previous, AEKey key) {
        long amount = previous.get(key);
        if (aco$publication != null) {
            // The native comparison visits every front row. Certifying its key here
            // costs no additional walk and also covers keys excluded by the filter.
            if (aco$pureFilterKeys && !CompositeStockLayout.hasPureFilterLookup(key)) {
                aco$pureFilterKeys = false;
            }
            aco$oldAmount = amount;
            // The current value is skipped by vanilla's short-circuit when a key is new.
            if (amount == 0) {
                aco$publication.record(key, 0, frontBuffer.get(key));
            }
        }
        return amount;
    }

    @Redirect(method = "update", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap$Entry;getLongValue()J"),
            require = 1, allow = 1)
    private long aco$compareCurrentAmount(Object2LongMap.Entry<AEKey> entry) {
        long amount = entry.getLongValue();
        if (aco$publication != null && amount != 0) {
            // Zero amounts are covered by the removal pass together with missing keys.
            aco$publication.record(entry.getKey(), aco$oldAmount, amount);
        }
        return amount;
    }

    @Redirect(method = "update", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;get(Lappeng/api/stacks/AEKey;)J", ordinal = 1),
            require = 1)
    private long aco$compareRemoval(KeyCounter current, AEKey key) {
        long amount = current.get(key);
        if (aco$publication != null && amount == 0) {
            aco$publication.record(key, backBuffer.get(key), 0);
        }
        return amount;
    }
}
