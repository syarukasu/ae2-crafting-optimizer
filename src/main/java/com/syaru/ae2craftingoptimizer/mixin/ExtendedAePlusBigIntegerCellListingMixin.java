package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.NativeStockCounterAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.storage.ExtendedAePlusStockIterator;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityListingOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityStockOwnerMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectIterator;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import java.math.BigInteger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.extendedae_plus.api.storage.InfinityBigIntegerCellInventory", remap = false)
public abstract class ExtendedAePlusBigIntegerCellListingMixin {
    @Redirect(method = "getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;object2ObjectEntrySet()Lit/unimi/dsi/fastutil/objects/ObjectSet;"),
            require = 0, allow = 1)
    private ObjectSet<Object2ObjectMap.Entry<AEKey, BigInteger>> aco$readStoredAmounts(
            Object2ObjectMap<AEKey, BigInteger> storage) {
        return InfinityStockOwnerMap.orderedReadEntries(storage);
    }

    @Redirect(method = "getAvailableStacks(Lappeng/api/stacks/KeyCounter;)V", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/ObjectSet;iterator()Lit/unimi/dsi/fastutil/objects/ObjectIterator;"),
            require = 0, allow = 1)
    private ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> aco$iterateStoredAmounts(
            ObjectSet<Object2ObjectMap.Entry<AEKey, BigInteger>> entries, KeyCounter target) {
        if (com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.TICKS > 0) {
            com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.count("listing.started", 1);
            com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace.count("listing.sourceRows", entries.size());
        }
        // The inspected listing consumes both fields before advancing. This map's fast iterator
        // follows the same order and reuses one entry while the original method writes its facade.
        if ((entries instanceof InfinityStockOwnerMap.ReadEntries<?, ?>
                || entries.getClass().getName().equals("it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap$MapEntrySet"))
                && entries instanceof Object2ObjectMap.FastEntrySet<AEKey, BigInteger> fastEntries) {
            if (ACOConfig.enableExactBigIntegerInventorySnapshots() && ACOConfig.enableCountedProcessingTransfers()
                    && (Object) target instanceof NativeStockCounterAccess access) {
                if (entries instanceof InfinityStockOwnerMap.ReadEntries<?, ?> actual
                        && com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storage()) {
                    var cursor = com.syaru.ae2craftingoptimizer.integration.storage.ResidentInfinityRows.listing(
                            actual.publishingOwner(), getClass(), target, access);
                    if (cursor != null) return cursor;
                }
                if (target.getClass() == KeyCounter.class && entries instanceof InfinityStockOwnerMap.ReadEntries<?, ?> source
                        && InfinityListingOwners.supported()) {
                    var projected = source.sourceListing(target, access);
                    if (projected != null) return projected;
                }
                return new ExtendedAePlusStockIterator(fastEntries.fastIterator(), access);
            }
            return fastEntries.fastIterator();
        }
        return entries.iterator();
    }
}
