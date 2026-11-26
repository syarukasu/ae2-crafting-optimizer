package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityStockOwnerMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import java.math.BigInteger;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.extendedae_plus.util.storage.InfinityDataStorage", remap = false)
public abstract class ExtendedAePlusInfinityStockOwnerMixin {
    @Redirect(method = {"<init>()V", "loadFromNBT"}, at = @At(value = "NEW",
            target = "()Lit/unimi/dsi/fastutil/objects/Object2ObjectOpenHashMap;"), require = 2, allow = 2)
    private static Object2ObjectOpenHashMap<AEKey, BigInteger> aco$allocateOwnedAmounts() {
        return new InfinityStockOwnerMap<>();
    }

    @Redirect(method = "serializeNBT", at = @At(value = "INVOKE",
            target = "Lit/unimi/dsi/fastutil/objects/Object2ObjectMap;object2ObjectEntrySet()Lit/unimi/dsi/fastutil/objects/ObjectSet;"),
            require = 1, allow = 1)
    private ObjectSet<Object2ObjectMap.Entry<AEKey, BigInteger>> aco$readAmountsForSaving(
            Object2ObjectMap<AEKey, BigInteger> storage) {
        return InfinityStockOwnerMap.orderedReadEntries(storage);
    }
}
