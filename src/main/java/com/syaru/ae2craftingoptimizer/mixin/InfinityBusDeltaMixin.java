package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.IncludeExclude;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.me.storage.MEInventoryHandler;
import appeng.me.storage.NetworkStorage;
import appeng.util.prioritylist.DefaultPriorityList;
import com.syaru.ae2craftingoptimizer.access.DelegatingMEInventoryAccess;
import com.syaru.ae2craftingoptimizer.integration.storage.ObservedSelfBus;
import appeng.util.prioritylist.IPartitionList;
import appeng.util.prioritylist.PrecisePriorityList;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.storage.CanonicalEmptyRead;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityFilteredStock;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.integration.storage.LiveBusEmptyInput;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusRowTransfer;
import com.syaru.ae2craftingoptimizer.integration.storage.StorageBusListing;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = MEInventoryHandler.class, remap = false)
public abstract class InfinityBusDeltaMixin implements ObservedSelfBus, StorageBusListing.PreciseProjection {
    @Shadow private boolean filterAvailableContents;
    @Shadow private boolean allowExtraction;
    @Shadow private boolean gettingAvailableContent;
    @Unique private MEStorage aco$lastEmptyDelegate;
    @Unique private NetworkStorage aco$lastEmptyRoot;
    @Unique private StorageBusListing aco$orderedFilteredListing;

    @Override public boolean aco$hasEmptyFilteredPublication() {
        if (!filterAvailableContents || gettingAvailableContent
                || InfinityFilteredStock.enabled() || !StorageBusRowTransfer.onServerThread()) return false;
        // The native filter is only evaluated for rows returned by the temporary listing.
        return !allowExtraction || this instanceof DelegatingMEInventoryAccess wrapper
                && StorageBusListing.hasEmptyComposite(wrapper.aco$getDelegateStorage());
    }

    @Override public StorageBusListing.PreciseRead aco$openPrecisePublication() {
        if (InfinityRefreshTrace.TICKS > 0) {
            if (aco$orderedFilteredListing == null) InfinityRefreshTrace.count("bus.filter.uninitialized", 1);
            if (!filterAvailableContents) InfinityRefreshTrace.count("bus.filter.disabled", 1);
            if (!allowExtraction) InfinityRefreshTrace.count("bus.filter.noExtraction", 1);
            if (gettingAvailableContent) InfinityRefreshTrace.count("bus.filter.reentrant", 1);
            if (partitionListMode != IncludeExclude.WHITELIST) InfinityRefreshTrace.count("bus.filter.nonWhitelist", 1);
            if (partitionList == null || partitionList.getClass() != PrecisePriorityList.class) {
                InfinityRefreshTrace.decline("bus.filter.partition", partitionList);
            }
        }
        if (InfinityFilteredStock.enabled() || !StorageBusRowTransfer.onServerThread()
                || aco$orderedFilteredListing == null || !filterAvailableContents || !allowExtraction
                || gettingAvailableContent || partitionListMode != IncludeExclude.WHITELIST
                || partitionList == null || partitionList.getClass() != PrecisePriorityList.class
                || !(this instanceof DelegatingMEInventoryAccess wrapper)) return null;
        var delegate = wrapper.aco$getDelegateStorage();
        if (delegate == null) return null;
        var filter = (PrecisePriorityList) partitionList;
        return new StorageBusListing.PreciseRead(aco$orderedFilteredListing, delegate, filter,
                () -> filterAvailableContents && allowExtraction && !gettingAvailableContent
                        && partitionListMode == IncludeExclude.WHITELIST && partitionList == filter
                        && wrapper.aco$getDelegateStorage() == delegate);
    }

    @Override public StorageBusListing.ExclusionRead aco$openExclusionPublication() {
        if (!filterAvailableContents || !allowExtraction || gettingAvailableContent
                || InfinityFilteredStock.enabled() || !StorageBusRowTransfer.onServerThread()
                || partitionListMode != IncludeExclude.BLACKLIST
                || !(partitionList instanceof PrecisePriorityList filter) || filter.getClass() != PrecisePriorityList.class
                || !(this instanceof DelegatingMEInventoryAccess wrapper)) return null;
        var delegate = LiveBusEmptyInput.actualDelegate(wrapper.aco$getDelegateStorage());
        if (delegate == null || delegate.getClass() != appeng.me.storage.CompositeStorage.class) return null;
        return new StorageBusListing.ExclusionRead(delegate, filter,
                () -> filterAvailableContents && allowExtraction && !gettingAvailableContent
                        && partitionListMode == IncludeExclude.BLACKLIST && partitionList == filter
                        && LiveBusEmptyInput.actualDelegate(wrapper.aco$getDelegateStorage()) == delegate);
    }

    @Override public MEStorage aco$defaultFilteredDelegate() {
        if (!filterAvailableContents || !allowExtraction || gettingAvailableContent
                || InfinityFilteredStock.enabled() || !StorageBusRowTransfer.onServerThread()
                || partitionList == null || partitionList.getClass() != DefaultPriorityList.class
                || !StorageBusRowTransfer.ownsFilter(getClass())
                || !(this instanceof DelegatingMEInventoryAccess wrapper)) return null;
        return LiveBusEmptyInput.actualDelegate(wrapper.aco$getDelegateStorage());
    }

    @Override public boolean aco$stillReadsOwnGrid(NetworkStorage root) {
        if (!OrderedExecutionFeatures.storage() || InfinityFilteredStock.enabled() || !StorageBusRowTransfer.onServerThread()
                || !filterAvailableContents || !allowExtraction || gettingAvailableContent
                || !StorageBusRowTransfer.ownsFilter(getClass())
                || !(this instanceof DelegatingMEInventoryAccess wrapper)) return false;
        return LiveBusEmptyInput.actualDelegate(wrapper.aco$getDelegateStorage()) == root;
    }

    @Unique private KeyCounter aco$observeNativeEmptyRead(MEStorage delegate) {
        // Called inside the actual MEInventoryHandler listing, after its original getDelegate().
        var root = LiveBusEmptyInput.activeGrid(delegate);
        aco$lastEmptyDelegate = null;
        aco$lastEmptyRoot = null;
        var result = root == null ? aco$readPrivateBusListing(delegate) : delegate.getAvailableStacks();
        if (root != null && LiveBusEmptyInput.isEmptyView(result) && LiveBusEmptyInput.activeGrid(delegate) == root) {
            aco$lastEmptyDelegate = delegate;
            aco$lastEmptyRoot = root;
        }
        return result;
    }

    @Unique private KeyCounter aco$readPrivateBusListing(MEStorage delegate) {
        if (aco$orderedFilteredListing == null) aco$orderedFilteredListing = new StorageBusListing();
        var filter = allowExtraction && partitionListMode == IncludeExclude.WHITELIST
                && partitionList != null && partitionList.getClass() == PrecisePriorityList.class
                ? (PrecisePriorityList) partitionList : null;
        return aco$orderedFilteredListing.read(delegate, filter);
    }

    @Shadow private IPartitionList partitionList;
    @Shadow private IncludeExclude partitionListMode;
    @Shadow protected abstract boolean canExtract(AEKey key);
    @Unique private InfinityFilteredStock aco$filteredOwnerListing;
    @Unique private KeyCounter aco$emptyFilteredListing;
    @Unique private CanonicalEmptyRead<KeyCounter> aco$provenEmptyInput;

    @Override public boolean aco$tryPreciseBusListing(KeyCounter source, KeyCounter destination) {
        return aco$orderedFilteredListing != null && allowExtraction && partitionListMode == IncludeExclude.WHITELIST
                && partitionList != null && partitionList.getClass() == PrecisePriorityList.class
                && aco$orderedFilteredListing.tryPrecise(source, destination, (PrecisePriorityList) partitionList);
    }

    @Redirect(method = "getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V", at = @At(value = "INVOKE",
            target = "Lappeng/api/storage/MEStorage;getAvailableStacks()Lappeng/api/stacks/KeyCounter;"),
            require = 1, allow = 1)
    private KeyCounter aco$readOwnedFilterInput(MEStorage delegate, KeyCounter destination) {
        var type = getClass();
        if (!type.getName().equals("appeng.parts.storagebus.StorageBusPart$StorageBusInventory")
                || type.getClassLoader() != MEInventoryHandler.class.getClassLoader()) return delegate.getAvailableStacks();
        if (!InfinityFilteredStock.enabled()) {
            if (!OrderedExecutionFeatures.storage() || !StorageBusRowTransfer.onServerThread()
                    || !StorageBusRowTransfer.ownsFilter(type)) return delegate.getAvailableStacks();
            if (allowExtraction && partitionListMode == IncludeExclude.WHITELIST
                    && partitionList instanceof PrecisePriorityList filter && filter.getClass() == PrecisePriorityList.class) {
                if (aco$orderedFilteredListing == null) aco$orderedFilteredListing = new StorageBusListing();
                if (aco$emptyFilteredListing == null) aco$emptyFilteredListing = new KeyCounter();
                if (StorageBusListing.writeComposite(delegate, filter, destination)) return aco$emptyFilteredListing;
                var filtered = aco$orderedFilteredListing.writeCachedFilter(
                        delegate, filter, destination, aco$emptyFilteredListing);
                if (filtered != null) return filtered;
            }
            if (aco$lastEmptyDelegate != delegate || aco$lastEmptyRoot == null) {
                if (LiveBusEmptyInput.activeGrid(delegate) != null) return aco$observeNativeEmptyRead(delegate);
            }
            if (aco$provenEmptyInput == null) {
                if (!LiveBusEmptyInput.isEmptyNow(delegate)) return aco$readPrivateBusListing(delegate);
                aco$provenEmptyInput = new CanonicalEmptyRead<>();
            }
            return aco$provenEmptyInput.read(delegate, LiveBusEmptyInput::isEmptyNow, this::aco$observeNativeEmptyRead,
                    LiveBusEmptyInput::isEmptyView);
        }
        if (aco$filteredOwnerListing == null) aco$filteredOwnerListing = new InfinityFilteredStock();
        var listed = aco$filteredOwnerListing.read(delegate);
        if (partitionListMode == IncludeExclude.WHITELIST && partitionList != null
                && partitionList.getClass() == PrecisePriorityList.class
                && aco$filteredOwnerListing.addPreciseWhitelist(type, listed, destination,
                        (PrecisePriorityList) partitionList, this::canExtract)) {
            if (aco$emptyFilteredListing == null) aco$emptyFilteredListing = new KeyCounter();
            return aco$emptyFilteredListing;
        }
        return listed;
    }
}
