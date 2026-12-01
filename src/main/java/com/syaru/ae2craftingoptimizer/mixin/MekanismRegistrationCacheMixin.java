package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismRegistrationRoutes;
import it.unimi.dsi.fastutil.objects.ReferenceOpenHashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import mekanism.common.capabilities.CapabilityCache;
import mekanism.common.capabilities.resolver.ICapabilityResolver;
import mekanism.common.tile.component.TileComponentConfig;
import net.minecraft.core.Direction;
import net.minecraftforge.common.capabilities.Capability;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.CapabilityCache", remap = false)
public abstract class MekanismRegistrationCacheMixin implements MekanismRegistrationRoutes.Access {
    @Shadow @Final private Map<Capability<?>, ICapabilityResolver> capabilityResolvers;
    @Shadow @Final private Set<Capability<?>> alwaysDisabled;
    @Shadow @Final private Map<Capability<?>, List<BooleanSupplier>> semiDisabled;
    @Shadow private TileComponentConfig config;

    @Unique private volatile MekanismRegistrationRoutes aco$registrations;
    @Unique private int aco$registrationWriters;

    @Inject(method = {
            "addCapabilityResolver(Lmekanism/common/capabilities/resolver/ICapabilityResolver;)V",
            "addDisabledCapabilities([Lnet/minecraftforge/common/capabilities/Capability;)V",
            "addDisabledCapabilities(Ljava/util/Collection;)V",
            "addSemiDisabledCapability(Lnet/minecraftforge/common/capabilities/Capability;Ljava/util/function/BooleanSupplier;)V"},
            at = @At("HEAD"), require = 4)
    private void aco$beginRegistration(CallbackInfo ci) {
        synchronized (this) {
            aco$registrationWriters++;
            aco$registrations = null;
        }
    }

    @Inject(method = {
            "addCapabilityResolver(Lmekanism/common/capabilities/resolver/ICapabilityResolver;)V",
            "addDisabledCapabilities([Lnet/minecraftforge/common/capabilities/Capability;)V",
            "addDisabledCapabilities(Ljava/util/Collection;)V",
            "addSemiDisabledCapability(Lnet/minecraftforge/common/capabilities/Capability;Ljava/util/function/BooleanSupplier;)V"},
            at = @At("RETURN"), require = 4)
    private void aco$endRegistration(CallbackInfo ci) {
        synchronized (this) {
            aco$registrationWriters--;
        }
    }

    @Override
    public MekanismRegistrationRoutes aco$currentRegistrations() {
        var routes = aco$registrations;
        return routes != null && routes.onOwnerThread() ? routes : null;
    }

    @Override
    public synchronized MekanismRegistrationRoutes aco$publishRegistrations() {
        // A callback may register another resolver or throw after a partial write. Suppress
        // publication throughout the write, permanently for this cache after such an exception.
        if (aco$registrationWriters != 0 || !MekanismRegistrationRoutes.ownsLookup()
                || ((Object) this).getClass() != CapabilityCache.class
                || capabilityResolvers.getClass() != IdentityHashMap.class
                || semiDisabled.getClass() != IdentityHashMap.class
                || alwaysDisabled.getClass() != ReferenceOpenHashSet.class) return null;
        if (aco$registrations == null) {
            aco$registrations = new MekanismRegistrationRoutes(capabilityResolvers, alwaysDisabled, semiDisabled.keySet());
        }
        return aco$currentRegistrations();
    }

    @Inject(method = "isCapabilityDisabled", at = @At(value = "INVOKE",
            target = "Ljava/util/Set;contains(Ljava/lang/Object;)Z"), cancellable = true, require = 1, allow = 1)
    private void aco$unguardedRegistration(Capability<?> cap, Direction face, CallbackInfoReturnable<Boolean> cir) {
        // The original virtual cap.isRegistered() already returned true. Registrations with
        // any guard execute the original loop, including its reentrant BooleanSuppliers.
        var routes = aco$currentRegistrations();
        if (routes != null && !routes.isGuarded(cap)) {
            cir.setReturnValue(config != null && com.syaru.ae2craftingoptimizer.mekanism.DeclaredTransmissionTypes.isDisabled(config, cap, face));
        }
    }
}
