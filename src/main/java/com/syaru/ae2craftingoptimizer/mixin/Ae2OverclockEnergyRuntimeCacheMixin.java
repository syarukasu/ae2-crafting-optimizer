package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.ReflectionLookupCache;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "moakiee.support.EnergyCardRuntime", remap = false)
public abstract class Ae2OverclockEnergyRuntimeCacheMixin {
    @Unique private static volatile byte aco$ownership;

    @Inject(method = "tryInvokeNoArg", at = @At("HEAD"), cancellable = true, require = 0)
    private static void aco$skipKnownMethodMiss(Object target, String name, CallbackInfoReturnable<Object> callback) {
        if (aco$knownMiss(target, name, true)) {
            callback.setReturnValue(null);
        }
    }

    @Inject(method = "tryGetField", at = @At("HEAD"), cancellable = true, require = 0)
    private static void aco$skipKnownFieldMiss(Object target, String name, CallbackInfoReturnable<Object> callback) {
        if (aco$knownMiss(target, name, false)) {
            callback.setReturnValue(null);
        }
    }

    @Unique
    private static boolean aco$knownMiss(Object target, String name, boolean method) {
        if (target == null || name == null) {
            return false;
        }
        try {
            if (!aco$useReflectionCache()) {
                return false;
            }
            return method ? ReflectionLookupCache.isKnownZeroArgPublicMethodMiss(target.getClass(), name)
                    : ReflectionLookupCache.isKnownDeclaredFieldMiss(target.getClass(), name);
        } catch (Throwable unavailable) {
            // This probe runs before the addon's try block. Let that block handle the native call.
            return false;
        }
    }

    @Redirect(method = "tryInvokeNoArg", at = @At(value = "INVOKE",
            target = "Ljava/lang/Class;getMethod(Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;"),
            require = 0)
    private static Method aco$lookupMethod(Class<?> type, String name, Class<?>[] parameters)
            throws NoSuchMethodException {
        return aco$useReflectionCache() ? ReflectionLookupCache.getMethod(type, name, parameters)
                : type.getMethod(name, parameters);
    }

    @Redirect(method = "tryGetField", at = @At(value = "INVOKE",
            target = "Ljava/lang/Class;getDeclaredField(Ljava/lang/String;)Ljava/lang/reflect/Field;"), require = 0)
    private static Field aco$lookupField(Class<?> type, String name) throws NoSuchFieldException {
        return aco$useReflectionCache() ? ReflectionLookupCache.getDeclaredField(type, name)
                : type.getDeclaredField(name);
    }

    @Unique
    @SuppressWarnings("removal")
    private static boolean aco$useReflectionCache() {
        try {
            if (System.getSecurityManager() != null
                    || !ACOConfig.isLoaded() || !ACOConfig.cacheAe2OverclockReflection()) {
                return false;
            }
            byte verdict = aco$ownership;
            if (verdict == 0) {
                verdict = ScopedTransformOwners.matchesSingleWovenMixin("moakiee.support.EnergyCardRuntime",
                        "ae2_crafting_optimizer.mixins.json:Ae2OverclockEnergyRuntimeCacheMixin") ? (byte) 1 : (byte) -1;
                aco$ownership = verdict;
            }
            return verdict > 0;
        } catch (RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
