package com.syaru.ae2craftingoptimizer.integration;

import appeng.api.crafting.IPatternDetails;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** Reads the optional routing API only when its public instance method is available. */
public final class AdvancedAePatternProviderAccess {
    private static final MethodHandle DIRECTIONAL_INPUTS = findDirectionalInputs();

    private AdvancedAePatternProviderAccess() {
    }

    public static boolean hasDirectionalInputs(IPatternDetails pattern) {
        // If the installed addon no longer exposes its routing, leave the transfer to its owner.
        if (DIRECTIONAL_INPUTS == null) return true;
        if (!DIRECTIONAL_INPUTS.type().parameterType(0).isInstance(pattern)) return false;
        try {
            return (boolean) DIRECTIONAL_INPUTS.invoke(pattern);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException("AdvancedAE directional input query failed", failure);
        }
    }

    private static MethodHandle findDirectionalInputs() {
        try {
            Class<?> owner = Class.forName("net.pedroksl.advanced_ae.common.patterns.AdvPatternDetails",
                    false, AdvancedAePatternProviderAccess.class.getClassLoader());
            return MethodHandles.publicLookup().findVirtual(owner, "directionalInputsSet",
                    MethodType.methodType(boolean.class));
        } catch (ReflectiveOperationException | SecurityException | LinkageError unavailable) {
            return null;
        }
    }
}
