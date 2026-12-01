package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublication;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublicationAccess;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(targets = "appeng.me.storage.CompositeStorage$InventoryCache", remap = false)
public abstract class CompositeStorageInventoryCacheMixin implements CompositeStoragePublicationAccess.Cache {
    @Shadow private KeyCounter frontBuffer;
    @Shadow private KeyCounter backBuffer;
    @Shadow public abstract boolean update();

    @Unique private CompositeStoragePublication<AEKey> aco$publication;
    @Unique private long aco$oldAmount;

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
    public boolean aco$updateStoragePublication() {
        var publication = aco$publication;
        if (publication == null || !publication.beginUpdate()) {
            return update();
        }
        boolean success = false;
        try {
            boolean changed = update();
            success = true;
            return changed;
        } finally {
            publication.finishUpdate(success);
        }
    }

    @Redirect(method = "update", at = @At(value = "INVOKE",
            target = "Lappeng/api/stacks/KeyCounter;get(Lappeng/api/stacks/AEKey;)J", ordinal = 0),
            require = 1)
    private long aco$comparePreviousAmount(KeyCounter previous, AEKey key) {
        long amount = previous.get(key);
        if (aco$publication != null) {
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
