package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.storage.cells.IBasicCellItem;
import appeng.items.storage.BasicStorageCell;
import appeng.me.cells.BasicCellInventory;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.storage.BasicCellPublication;
import com.syaru.ae2craftingoptimizer.integration.storage.BasicCellPublicationAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublication;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusReadSet;
import it.unimi.dsi.fastutil.longs.LongCollection;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongIterators;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Incremental counts for the audited AE2 basic-cell writers. */
@Mixin(value = BasicCellInventory.class, remap = false)
public abstract class BasicCellInventoryCountsMixin implements BasicCellPublicationAccess {
    @Shadow @Final private IBasicCellItem cellType;
    @Shadow private Object2LongMap<AEKey> storedAmounts;
    @Shadow private long storedItemCount;
    @Shadow protected abstract Object2LongMap<AEKey> getCellItems();
    @Shadow protected abstract void saveChanges();

    @Unique private Thread aco$internalMapReader;
    @Unique private volatile boolean aco$mapUntrusted;
    @Unique private volatile Thread aco$cellWriter;
    @Unique private boolean aco$loading;
    @Unique private boolean aco$nonNativeKeys;
    @Unique private long aco$writeEpoch;
    @Unique private int aco$writesInProgress;
    @Unique private boolean aco$hasNonPositiveStoredAmount;
    @Unique private Object2LongMap<AEKey> aco$sourceLoadedMap;
    @Unique private volatile BasicCellPublication<AEKey> aco$sourcePublication;

    @Unique private Object2LongMap<AEKey> aco$verifiedMap;
    @Unique private int aco$verifiedSize;
    @Unique private long aco$verifiedTotal;

    @Unique private Object2LongMap<AEKey> aco$writtenMap;
    @Unique private int aco$writtenSize;
    @Unique private long aco$totalBeforeWrite;
    @Unique private long aco$totalAfterWrite;

    @Unique private Thread aco$knownSaveCaller;
    @Unique private Object2LongMap<AEKey> aco$scanMap;
    @Unique private boolean aco$useWrittenTotal;

    @Redirect(method = {"getAvailableStacks", "insert", "innerInsert", "extract"}, at = @At(value = "INVOKE",
            target = "Lappeng/me/cells/BasicCellInventory;getCellItems()Lit/unimi/dsi/fastutil/objects/Object2LongMap;"),
            require = 7, allow = 7)
    private Object2LongMap<AEKey> aco$getInternalCellItems(BasicCellInventory inventory) {
        aco$internalMapReader = Thread.currentThread();
        try {
            return getCellItems();
        } finally {
            aco$internalMapReader = null;
        }
    }

    @Inject(method = "getCellItems", at = @At("HEAD"), require = 1, allow = 1)
    private void aco$observeMapAccess(CallbackInfoReturnable<Object2LongMap<AEKey>> callback) {
        if (aco$internalMapReader != Thread.currentThread()) {
            aco$mapUntrusted = true;
            aco$verifiedMap = null;
            aco$writtenMap = null;
            aco$invalidateCellPublication();
        }
        // Consume the permit before loading data or calling anything that could re-enter.
        aco$internalMapReader = null;
    }

    @Inject(method = "loadCellItems", at = @At("HEAD"), require = 1, allow = 1)
    private void aco$beginLoad(CallbackInfo callback) {
        aco$ownsWriteThread(Thread.currentThread());
        aco$loading = true;
        aco$sourceLoadedMap = null;
        aco$verifiedMap = null;
        aco$writtenMap = null;
        aco$invalidateCellPublication();
    }

    @Redirect(method = "loadCellItems", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;put(Ljava/lang/Object;J)J"),
            require = 1, allow = 1)
    private long aco$loadCellAmount(Object2LongMap<AEKey> map, Object key, long amount) {
        aco$nonNativeKeys |= !aco$isNativeKey(key);
        return map.put((AEKey) key, amount);
    }

    @Inject(method = "loadCellItems", at = @At("RETURN"), require = 1, allow = 1)
    private void aco$endLoad(CallbackInfo callback) {
        aco$loading = false;
        aco$sourceLoadedMap = storedAmounts;
    }

    @Redirect(method = {"innerInsert", "extract"}, at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;put(Ljava/lang/Object;J)J"),
            require = 2, allow = 2)
    private long aco$writeCellAmount(Object2LongMap<AEKey> map, Object key, long amount) {
        int oldSize = aco$verifiedSize;
        long total = aco$beginWrite(map, key);
        long epoch = aco$writeEpoch;
        try {
            var publication = aco$beginPublishedWrite(map);
            long oldAmount = map.put((AEKey) key, amount);
            aco$verifiedMap = null;
            aco$writtenMap = null;
            if (amount == 0) {
                // AE2's listing can include a stored zero, even if the numeric delta is empty.
                aco$hasNonPositiveStoredAmount = true;
                aco$invalidateCellPublication();
            } else {
                aco$recordPublishedWrite(publication, map, epoch, (AEKey) key, oldAmount, amount);
            }
            if (total >= 0 && aco$writeEpoch == epoch) {
                int size = map.size();
                if (size == oldSize || size == oldSize + 1) {
                    aco$recordWrite(map, size, total, oldAmount, amount);
                }
            }
            return oldAmount;
        } catch (RuntimeException | Error failure) {
            aco$verifiedMap = null;
            aco$writtenMap = null;
            aco$invalidateCellPublication();
            throw failure;
        } finally {
            aco$writesInProgress--;
        }
    }

    @Redirect(method = "extract", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2LongMap;remove(Ljava/lang/Object;J)Z"),
            require = 1, allow = 1)
    private boolean aco$removeCellAmount(Object2LongMap<AEKey> map, Object key, long amount) {
        int oldSize = aco$verifiedSize;
        long total = aco$beginWrite(map, key);
        long epoch = aco$writeEpoch;
        try {
            var publication = aco$beginPublishedWrite(map);
            boolean removed = map.remove(key, amount);
            aco$verifiedMap = null;
            aco$writtenMap = null;
            if (removed) {
                aco$recordPublishedWrite(publication, map, epoch, (AEKey) key, amount, 0);
            } else if (publication != null && publication == aco$sourcePublication) {
                aco$invalidateCellPublication();
            }
            if (removed && total >= 0 && aco$writeEpoch == epoch && map.size() == oldSize - 1) {
                aco$recordWrite(map, oldSize - 1, total, amount, 0);
            }
            return removed;
        } catch (RuntimeException | Error failure) {
            aco$verifiedMap = null;
            aco$writtenMap = null;
            aco$invalidateCellPublication();
            throw failure;
        } finally {
            aco$writesInProgress--;
        }
    }

    @Unique
    private long aco$beginWrite(Object2LongMap<AEKey> map, Object key) {
        aco$nonNativeKeys |= !aco$isNativeKey(key);
        var current = Thread.currentThread();
        long total = aco$ownsWriteThread(current) && aco$verifiedMap == map && map == storedAmounts
                && !aco$mapUntrusted && !aco$nonNativeKeys && !aco$loading && map.defaultReturnValue() == 0
                && aco$verifiedTotal == storedItemCount && aco$verifiedSize == map.size() ? aco$verifiedTotal : -1L;
        aco$verifiedMap = null;
        aco$writtenMap = null;
        aco$writeEpoch++;
        aco$writesInProgress++;
        return total;
    }

    @Unique
    private void aco$recordWrite(Object2LongMap<AEKey> map, int size, long total, long oldAmount, long newAmount) {
        if (oldAmount < 0 || oldAmount > total || newAmount < 0 || newAmount > Long.MAX_VALUE - (total - oldAmount)) {
            return;
        }
        aco$writtenMap = map;
        aco$writtenSize = size;
        aco$totalBeforeWrite = total;
        aco$totalAfterWrite = total - oldAmount + newAmount;
    }

    @Redirect(method = {"innerInsert", "extract"}, at = @At(value = "INVOKE",
            target = "Lappeng/me/cells/BasicCellInventory;saveChanges()V"), require = 3, allow = 3)
    private void aco$saveAfterKnownWrite(BasicCellInventory inventory) {
        aco$knownSaveCaller = Thread.currentThread();
        try {
            saveChanges();
        } finally {
            aco$knownSaveCaller = null;
            aco$writtenMap = null;
        }
    }

    @Inject(method = "saveChanges", at = @At("HEAD"), require = 1, allow = 1)
    private void aco$beginNativeSave(CallbackInfo callback) {
        var map = storedAmounts;
        var current = Thread.currentThread();
        aco$scanMap = aco$ownsWriteThread(current) && aco$supportsCounts(map) ? map : null;
        // Compare the prior field before the original method resets it for the native sum.
        aco$useWrittenTotal = aco$scanMap != null && aco$knownSaveCaller == current
                && aco$writtenMap == map && aco$totalBeforeWrite == storedItemCount && aco$writtenSize == map.size();
        if (aco$knownSaveCaller != current) {
            aco$invalidateCellPublication();
        }
        aco$knownSaveCaller = null;
        aco$writtenMap = null;
        aco$verifiedMap = null;
        aco$writeEpoch++;
    }

    @Redirect(method = "saveChanges", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/longs/LongCollection;iterator()Lit/unimi/dsi/fastutil/longs/LongIterator;"),
            require = 1, allow = 1)
    private LongIterator aco$iterateAmounts(LongCollection values) {
        var map = aco$scanMap;
        if (aco$useWrittenTotal && map != null && map == storedAmounts && !aco$mapUntrusted
                && map.size() == aco$writtenSize) {
            storedItemCount = aco$totalAfterWrite;
            aco$useWrittenTotal = false;
            return LongIterators.EMPTY_ITERATOR;
        }
        aco$useWrittenTotal = false;
        return values.iterator();
    }

    @Redirect(method = "saveChanges", at = @At(value = "INVOKE", target = "Ljava/lang/Long;longValue()J"),
            require = 1, allow = 1)
    private long aco$observeNativeSum(Long value) {
        long amount = value.longValue();
        if (aco$scanMap != null && (amount < 0 || amount > Long.MAX_VALUE - storedItemCount)) {
            aco$scanMap = null;
        }
        return amount;
    }

    @Inject(method = "saveChanges", at = @At(value = "FIELD",
            target = "Lappeng/me/cells/BasicCellInventory;isPersisted:Z", opcode = Opcodes.PUTFIELD),
            require = 1, allow = 1)
    private void aco$finishNativeSum(CallbackInfo callback) {
        var map = aco$scanMap;
        if (map != null && map == storedAmounts && !aco$mapUntrusted) {
            aco$verifiedMap = map;
            aco$verifiedSize = map.size();
            aco$verifiedTotal = storedItemCount;
        }
        aco$scanMap = null;
        aco$useWrittenTotal = false;
    }

    @Inject(method = "persist", at = @At(value = "FIELD",
            target = "Lappeng/me/cells/BasicCellInventory;storedItemCount:J", opcode = Opcodes.PUTFIELD),
            require = 1, allow = 1)
    private void aco$observePersistWriter(CallbackInfo callback) {
        aco$ownsWriteThread(Thread.currentThread());
    }

    @Unique
    private boolean aco$ownsWriteThread(Thread current) {
        var owner = aco$cellWriter;
        if (owner == null) {
            synchronized (this) {
                if (aco$cellWriter == null) aco$cellWriter = current;
                owner = aco$cellWriter;
            }
        }
        if (owner != current) {
            aco$mapUntrusted = true;
            aco$invalidateCellPublication();
            return false;
        }
        return true;
    }

    @Unique
    private boolean aco$supportsCounts(Object2LongMap<AEKey> map) {
        return !aco$mapUntrusted && !aco$loading && !aco$nonNativeKeys && map != null && map == storedAmounts
                && map.getClass() == Object2LongOpenHashMap.class && map.defaultReturnValue() == 0
                && ((Object) this).getClass() == BasicCellInventory.class
                && cellType != null && cellType.getClass() == BasicStorageCell.class
                && ACOConfig.isLoaded() && ACOConfig.enableExactBigIntegerInventorySnapshots();
    }

    @Unique
    private static boolean aco$isNativeKey(Object key) {
        return key != null && (key.getClass() == AEItemKey.class || key.getClass() == AEFluidKey.class);
    }

    @Override
    public CompositeStoragePublication<AEKey> aco$basicCellPublication() {
        var map = storedAmounts;
        if (aco$cellWriter != Thread.currentThread() || aco$writesInProgress != 0 || aco$hasNonPositiveStoredAmount
                || map != aco$sourceLoadedMap || !aco$supportsCounts(map)) {
            return null;
        }
        int size = map.size();
        var publication = aco$sourcePublication;
        if (publication == null || !publication.belongsTo(map)) {
            aco$invalidateCellPublication();
            publication = new BasicCellPublication<>(map, size);
            aco$sourcePublication = publication;
        }
        // A foreign writer may have denied the cell just before the owner installed the new source.
        if (aco$mapUntrusted) {
            aco$invalidateCellPublication();
            return null;
        }
        return publication.publish(size);
    }

    @Override
    public boolean aco$appendBasicCellStock(StorageBusReadSet<AEKey> target) {
        var journal = aco$basicCellPublication();
        var source = aco$sourcePublication;
        var map = storedAmounts;
        if (journal == null || source == null || !source.belongsTo(map)) return false;
        return target.addNativeExact(journal,
                key -> aco$isNativeKey(key) ? BigInteger.valueOf(map.getLong(key)) : BigInteger.ZERO,
                () -> Thread.currentThread() == aco$cellWriter && !aco$mapUntrusted && aco$writesInProgress == 0
                        && storedAmounts == map && aco$sourcePublication == source);
    }

    @Unique
    private BasicCellPublication<AEKey> aco$beginPublishedWrite(Object2LongMap<AEKey> map) {
        var publication = aco$sourcePublication;
        if (publication == null) return null;
        try {
            if (aco$cellWriter == Thread.currentThread() && !aco$mapUntrusted && aco$writesInProgress == 1
                    && map == aco$sourceLoadedMap && publication.belongsTo(map) && aco$supportsCounts(map)) {
                publication.beginWrite();
                return publication;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // The optional publication cannot prevent the native map write.
        }
        aco$invalidateCellPublication();
        return null;
    }

    @Unique
    private void aco$recordPublishedWrite(BasicCellPublication<AEKey> publication, Object2LongMap<AEKey> map,
            long epoch, AEKey key, long before, long after) {
        if (before < 0 || after < 0) {
            aco$hasNonPositiveStoredAmount = true;
            aco$invalidateCellPublication();
            return;
        }
        if (publication == null || publication != aco$sourcePublication) return;
        // Run before the native save callback can re-enter the network collector.
        try {
            if (map == storedAmounts && epoch == aco$writeEpoch
                    && publication.recordWrite(key, before, after, map.size())) {
                return;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // A failed sidecar update cannot interrupt AE2's pending native save.
        }
        aco$invalidateCellPublication();
    }

    @Unique
    private void aco$invalidateCellPublication() {
        var publication = aco$sourcePublication;
        if (publication == null) return;
        publication.invalidate();
        if (aco$cellWriter == Thread.currentThread()) {
            aco$sourcePublication = null;
        }
    }
}
