package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;

import net.minecraftforge.common.capabilities.ICapabilityProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "org.embeddedt.modernfix.forge.capability.CapabilityProviderDispatcherGenerator", remap = false)
public abstract class OrderedModernDispatchMixin {
    @Shadow(remap = false)
    public static ICapabilityProvider getOrGenerateDispatcher(ICapabilityProvider[] providers) {
        throw new AssertionError();
    }

    @Inject(
        method = "getOrGenerateDispatcher([Lnet/minecraftforge/common/capabilities/ICapabilityProvider;)Lnet/minecraftforge/common/capabilities/ICapabilityProvider;",
        at = @At("RETURN"),
        cancellable = true,
        require = 1,
        allow = 1
    )
    private static void ordered$wrapDispatcher(
        ICapabilityProvider[] providers,
        CallbackInfoReturnable<ICapabilityProvider> cir
    ) {
        ICapabilityProvider nativeDispatcher = cir.getReturnValue();
        ICapabilityProvider wrapped = OrderedBalmDispatch.wrap(
            providers,
            nativeDispatcher,
            OrderedModernDispatchMixin::getOrGenerateDispatcher
        );
        if (wrapped != nativeDispatcher) {
            cir.setReturnValue(wrapped);
        }
    }
}
