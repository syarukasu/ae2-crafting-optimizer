package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.energy.IAEPowerStorage;
import appeng.me.service.EnergyService;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import it.unimi.dsi.fastutil.objects.ObjectRBTreeSet;
import java.util.Collections;
import java.util.Iterator;
import java.util.SortedSet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(value = EnergyService.class, remap = false)
public abstract class EnergyProviderIteratorMixin {
    @Unique private static volatile byte aco$ownership;

    @Redirect(method = "extractProviderPower", at = @At(value = "INVOKE",
            target = "Ljava/util/SortedSet;iterator()Ljava/util/Iterator;"), require = 0, allow = 1)
    private Iterator<IAEPowerStorage> aco$avoidUnusedIterator(SortedSet<IAEPowerStorage> providers,
            double requested, Actionable mode) {
        if (OrderedExecutionFeatures.crafting() && providers.getClass() == ObjectRBTreeSet.class
                && (requested == 0.0 || providers.isEmpty()) && aco$ownsEnergyService()) {
            // Only the unused iterator is replaced; native extraction state and accounting still run.
            return Collections.emptyIterator();
        }
        return providers.iterator();
    }

    @Unique
    private static boolean aco$ownsEnergyService() {
        byte verdict = aco$ownership;
        if (verdict == 0) {
            try {
                verdict = ScopedTransformOwners.matchesSingleWovenMixin("appeng.me.service.EnergyService",
                        "ae2_crafting_optimizer.mixins.json:EnergyProviderIteratorMixin") ? (byte) 1 : (byte) -1;
            } catch (RuntimeException | LinkageError unavailable) {
                verdict = -1;
            }
            aco$ownership = verdict;
        }
        return verdict > 0;
    }
}
