package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.optimization.KeyCounterEntryIterator;
import com.syaru.ae2craftingoptimizer.optimization.ProviderAdmission;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.Iterator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = {"appeng.helpers.patternprovider.PatternProviderLogic",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic"}, remap = false)
public abstract class PatternProviderInputIterationMixin {
    @Redirect(method = "adapterAcceptsAll",
            at = @At(value = "INVOKE", target = "Lappeng/api/stacks/KeyCounter;iterator()Ljava/util/Iterator;"),
            require = 0, allow = 1)
    private Iterator<Object2LongMap.Entry<AEKey>> aco$iterateLiveInputSlot(KeyCounter counter) {
        if ((Object) this instanceof PatternProviderLogic) {
            return KeyCounterEntryIterator.forProviderAdmission(counter);
        }
        var entries = KeyCounterEntryIterator.tryAdvancedProviderAdmission(getClass(), counter);
        return entries != null ? entries : KeyCounterEntryIterator.forCrafting(counter);
    }

    @Redirect(method = "adapterAcceptsItem",
            at = @At(value = "INVOKE", target = "Lappeng/api/stacks/KeyCounter;iterator()Ljava/util/Iterator;"),
            require = 0, allow = 1)
    private Iterator<Object2LongMap.Entry<AEKey>> aco$iterateDirectionalInputSlot(KeyCounter counter) {
        var entries = KeyCounterEntryIterator.tryAdvancedProviderAdmission(getClass(), counter);
        return entries != null ? entries : counter.iterator();
    }

    @Redirect(method = "adapterAcceptsAll",
            at = @At(value = "INVOKE", target = "Lappeng/helpers/patternprovider/PatternProviderTarget;"
                    + "insert(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J"), require = 0, allow = 1)
    private long aco$simulateAllAdmission(PatternProviderTarget target, AEKey key, long amount, Actionable mode) {
        return aco$simulateProviderAdmission(target, key, amount, mode);
    }

    @Redirect(method = "adapterAcceptsItem",
            at = @At(value = "INVOKE", target = "Lappeng/helpers/patternprovider/PatternProviderTarget;"
                    + "insert(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J"), require = 0, allow = 1)
    private long aco$simulateItemAdmission(PatternProviderTarget target, AEKey key, long amount, Actionable mode) {
        return aco$simulateProviderAdmission(target, key, amount, mode);
    }

    @Unique private Class<?> aco$admissionTargetClass;
    @Unique private boolean aco$admissionTargetOwned;

    @Unique
    private long aco$simulateProviderAdmission(PatternProviderTarget target, AEKey key, long amount, Actionable mode) {
        // Ownership is a pure function of the target class (ClassValue), so consecutive rows against the
        // same target class reuse it. Storage, lanes and the feature gate are still read on every row.
        var type = target.getClass();
        boolean owned;
        if (type == aco$admissionTargetClass) {
            owned = aco$admissionTargetOwned;
        } else {
            owned = ProviderAdmission.nativeOwned(type);
            aco$admissionTargetOwned = owned;
            aco$admissionTargetClass = type;
        }
        long accepted = ProviderAdmission.simulate(target, key, amount, mode, owned);
        if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.insert(this, target, key, amount, accepted, "simulate");
        return accepted;
    }
}
