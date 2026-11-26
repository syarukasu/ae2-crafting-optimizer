package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;
import appeng.me.storage.CompositeStorage;
import appeng.me.storage.MEInventoryHandler;
import com.syaru.ae2craftingoptimizer.access.DelegatingMEInventoryAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.BasicCellPublicationAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublication;
import com.syaru.ae2craftingoptimizer.integration.storage.CompositeStoragePublicationAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusPublicationAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(value = MEInventoryHandler.class, remap = false)
public abstract class StorageBusPublicationMixin implements StorageBusPublicationAccess {
    @Shadow private boolean filterAvailableContents;
    @Shadow private boolean gettingAvailableContent;

    @Override
    public MEStorage aco$unfilteredPublicationDelegate() {
        var storageType = getClass().getName();
        boolean drive = storageType.equals("appeng.me.storage.DriveWatcher");
        if (filterAvailableContents || gettingAvailableContent
                || (!drive && !storageType.equals("appeng.parts.storagebus.StorageBusPart$StorageBusInventory"))
                || !(this instanceof DelegatingMEInventoryAccess delegating)) {
            return null;
        }
        return delegating.aco$getDelegateStorage();
    }

    @Override
    public CompositeStoragePublication<AEKey> aco$unfilteredStoragePublication() {
        var delegate = aco$unfilteredPublicationDelegate();
        // The native DriveWatcher inherits the unfiltered getAvailableStacks delegation.
        if (getClass().getName().equals("appeng.me.storage.DriveWatcher")) {
            return delegate instanceof BasicCellPublicationAccess cell ? cell.aco$basicCellPublication() : null;
        }
        if (delegate == null || delegate.getClass() != CompositeStorage.class
                || !(delegate instanceof CompositeStoragePublicationAccess source)) {
            return null;
        }
        var publication = source.aco$subscribeToStoragePublication();
        return source.aco$hasSynchronousRebuild() ? null : publication;
    }
}
