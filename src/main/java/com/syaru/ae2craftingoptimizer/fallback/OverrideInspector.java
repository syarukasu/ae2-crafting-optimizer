package com.syaru.ae2craftingoptimizer.fallback;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogic;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixins;

/** Resolves the public Java entry owner once per concrete provider logic class. */
public final class OverrideInspector {
    private static final String ADVANCED = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic";
    private static final Set<String> ADVANCED_COMPAT = Set.of(
            "com.extendedae_plus.mixin.advancedae.AdvPatternProviderLogicContainsRedirectMixin",
            "com.extendedae_plus.mixin.advancedae.accessor.AdvPatternProviderLogicPatternsAccessor",
            "com.extendedae_plus.mixin.advancedae.helpers.AdvPatternProviderLogicAdvancedMixin",
            "com.extendedae_plus.mixin.advancedae.helpers.AdvPatternProviderLogicDoublingMixin",
            "net.pedroksl.advanced_ae.mixins.appflux.MixinAdvPatternProviderLogic");

    private static final ClassValue<Class<?>> OWNERS = new ClassValue<>() {
        @Override
        protected Class<?> computeValue(Class<?> type) {
            try {
                Class<?> push = type.getMethod("pushPattern", IPatternDetails.class, KeyCounter[].class)
                        .getDeclaringClass();
                return (push == PatternProviderLogic.class || push.getName().equals(ADVANCED)
                        && push.getClassLoader() == PatternProviderLogic.class.getClassLoader())
                        && type.getMethod("getCraftingLockedReason").getDeclaringClass() == push
                        && type.getMethod("isBlocking").getDeclaringClass() == push ? push : null;
            } catch (NoSuchMethodException | SecurityException | LinkageError unavailable) {
                return null;
            }
        }
    };

    private static final ClassValue<Boolean> WOVEN_ENTRY = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> owner) {
            boolean advanced = owner.getName().equals(ADVANCED);
            try {
                var mixins = Mixins.getMixinsForClass(owner.getName());
                return !mixins.isEmpty() && mixins.stream().allMatch(mixin ->
                        mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json")
                        || advanced && ADVANCED_COMPAT.contains(mixin.getClassName()));
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    };

    private OverrideInspector() {}

    public static boolean ownsProviderEntry(Class<?> type) {
        return OWNERS.get(type) != null;
    }

    public static boolean preservesWovenEntry(Class<?> type) {
        var owner = OWNERS.get(type);
        return owner != null && WOVEN_ENTRY.get(owner);
    }
}
