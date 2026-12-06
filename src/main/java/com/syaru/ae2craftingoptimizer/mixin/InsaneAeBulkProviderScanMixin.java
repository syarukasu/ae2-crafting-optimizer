package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.access.BulkProviderMembershipAccess;
import java.util.Collections;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "jp.main.taikun.insaneae.quantum.QuantumBulkCrafting", remap = false)
public abstract class InsaneAeBulkProviderScanMixin {
    @Unique private static final Class<?> aco$bulkType = aco$findBulkType();

    @Redirect(method = "findBulkProvider", at = @At(value = "INVOKE",
            target = "Ljava/lang/Iterable;iterator()Ljava/util/Iterator;"), require = 1, allow = 1)
    private static Iterator<ICraftingProvider> aco$skipFullTurnWithoutBulkProvider(
            Iterable<ICraftingProvider> providers) {
        if (aco$bulkType != null && providers instanceof BulkProviderMembershipAccess access
                && access.aco$hasNoBulkProvider(aco$bulkType)) {
            // Each original visit only tests its type. A complete native turn leaves the
            // next provider at the original position, without a call into any provider.
            return Collections.emptyIterator();
        }
        return providers.iterator();
    }

    @Unique
    private static Class<?> aco$findBulkType() {
        try {
            return Class.forName("jp.main.taikun.insaneae.quantum.IBulkCraftingProvider", false,
                    BulkProviderMembershipAccess.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return null;
        }
    }
}
