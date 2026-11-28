package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.access.BulkProviderMembershipAccess;
import java.util.ArrayList;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "appeng.me.service.helpers.NetworkCraftingProviders$CraftingProviderList", remap = false)
public abstract class ProviderBulkMembershipMixin implements BulkProviderMembershipAccess {
    @Shadow @Final private List<ICraftingProvider> providers;
    @Unique private Thread aco$owner;
    @Unique private volatile boolean aco$revoked;
    @Unique private int aco$changing;
    @Unique private Class<?> aco$examinedType;
    @Unique private boolean aco$absent;
    @Unique private Class<?> aco$otherExaminedType;
    @Unique private boolean aco$otherAbsent;
    @Unique private Boolean aco$nativeRotation;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void aco$bindOwner(CallbackInfo ci) {
        aco$owner = Thread.currentThread();
    }

    @Inject(method = {"add", "remove"}, at = @At("HEAD"), require = 2, allow = 2)
    private void aco$enterMembershipChange(ICraftingProvider provider, CallbackInfo ci) {
        if (Thread.currentThread() != aco$owner) {
            aco$revoked = true;
            return;
        }
        ++aco$changing;
        aco$examinedType = null;
        aco$otherExaminedType = null;
    }

    @Inject(method = {"add", "remove"}, at = @At("RETURN"), require = 2, allow = 2)
    private void aco$exitMembershipChange(ICraftingProvider provider, CallbackInfo ci) {
        if (Thread.currentThread() == aco$owner) --aco$changing;
    }

    @Override
    public boolean aco$hasNoBulkProvider(Class<?> providerType) {
        if (Thread.currentThread() != aco$owner || aco$revoked || aco$changing != 0) return false;
        if (aco$nativeRotation == null) aco$nativeRotation = aco$knownRotation();
        if (!aco$nativeRotation) return false;
        if (aco$examinedType == providerType) return aco$absent && !aco$revoked;
        if (aco$otherExaminedType == providerType) return aco$otherAbsent && !aco$revoked;

        boolean absent = true;
        for (int i = 0; i < providers.size(); i++) {
            Object provider = providers.get(i);
            if ((provider != null && !(provider instanceof ICraftingProvider)) || providerType.isInstance(provider)) {
                absent = false;
                break;
            }
        }
        if (aco$examinedType == null) {
            aco$absent = absent;
            aco$examinedType = providerType;
        } else {
            aco$otherAbsent = absent;
            aco$otherExaminedType = providerType;
        }
        return absent && !aco$revoked;
    }

    @Unique
    private boolean aco$knownRotation() {
        var type = getClass();
        if (!type.getName().equals("appeng.me.service.helpers.NetworkCraftingProviders$CraftingProviderList")
                || providers.getClass() != ArrayList.class) return false;
        try {
            return Mixins.getMixinsForClass(type.getName()).stream().allMatch(mixin -> {
                String name = mixin.getClassName();
                return mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json")
                        && (name.endsWith(".ProviderBulkMembershipMixin") || name.endsWith(".CountedProviderListMixin"));
            });
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
