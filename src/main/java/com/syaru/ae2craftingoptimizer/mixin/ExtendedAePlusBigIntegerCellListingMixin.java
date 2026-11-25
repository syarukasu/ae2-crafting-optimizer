package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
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
            target = "Lit/unimi/dsi/fastutil/objects/ObjectSet;iterator()Lit/unimi/dsi/fastutil/objects/ObjectIterator;"),
            require = 0, allow = 1)
    private ObjectIterator<Object2ObjectMap.Entry<AEKey, BigInteger>> aco$iterateStoredAmounts(
            ObjectSet<Object2ObjectMap.Entry<AEKey, BigInteger>> entries) {
        // The inspected listing consumes both fields before advancing. This map's fast iterator
        // follows the same order and reuses one entry while the original method writes its facade.
        if (entries.getClass().getName().equals("it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap$MapEntrySet")
                && entries instanceof Object2ObjectMap.FastEntrySet<AEKey, BigInteger> fastEntries) {
            return fastEntries.fastIterator();
        }
        return entries.iterator();
    }
}
