package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.optimization.OrderedBalmDispatch;
import com.syaru.ae2craftingoptimizer.integration.CompiledCapabilityRoutes;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.util.LinkedHashMap;
import java.util.List;
import net.minecraftforge.common.capabilities.ICapabilityProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.LocalCapture;

@Pseudo
@Mixin(targets = "org.embeddedt.modernfix.forge.capability.CapabilityProviderDispatcherGenerator", remap = false)
public abstract class OrderedModernDispatchMixin {
    @Inject(method = "generateClass(Ljava/util/List;)Ljava/lang/invoke/MethodHandle;",
            at = @At(value = "INVOKE", target =
                    "Ljava/lang/invoke/MethodHandles$Lookup;findConstructor(Ljava/lang/Class;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/MethodHandle;"),
            locals = LocalCapture.CAPTURE_FAILSOFT, require = 0, allow = 1)
    private static void aco$recordNativeDeclaration(List<?> providerTypes, CallbackInfoReturnable<MethodHandle> cir,
            List<?> analyses, int generatedId, String className, List<?> dispatches, LinkedHashMap<?, ?> indices,
            List<?> resolved, byte[] classBytes, MethodHandles.Lookup hiddenLookup) {
        CompiledCapabilityRoutes.observe(hiddenLookup, dispatches, resolved);
    }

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
