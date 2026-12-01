package com.syaru.ae2craftingoptimizer.integration;

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.List;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.mixin.transformer.ClassInfo;

/**
 * Verifies via Mixin 0.8.5 {@link ClassInfo} metadata that a target class has
 * exactly one registered mixin matching the expected mixin class and config,
 * without loading the target game class.
 */
public final class OnlyTargetMarker {

    private static final Method GET_MIXINS_METHOD = resolveGetMixins();

    private OnlyTargetMarker() {
    }

    /**
     * Checks whether the cached {@link ClassInfo} for {@code targetName} has
     * exactly one mixin in its complete per-target mixin set, matching
     * {@code mixinName}, {@code expectedConfigName}, and targeting {@code targetName}.
     *
     * @param targetName internal (or dot-separated) target class name
     * @param mixinName loaded mixin class name (internal or dot-separated)
     * @param expectedConfigName exact expected Mixin configuration name
     * @return {@code true} only if all checks succeed; {@code false} on any mismatch or error
     */
    public static boolean isOnlyMixinOnTarget(
            String targetName, String mixinName, String expectedConfigName) {
        if (isBlank(targetName) || isBlank(mixinName) || isBlank(expectedConfigName)) {
            return false;
        }
        Method getMixins = GET_MIXINS_METHOD;
        if (getMixins == null) {
            return false;
        }
        try {
            String normTarget = toInternal(targetName);
            String normMixin = toInternal(mixinName);

            ClassInfo info = ClassInfo.fromCache(normTarget);
            if (info == null) {
                return false;
            }

            Object rawMixins = getMixins.invoke(info);
            if (!(rawMixins instanceof Collection<?> mixins) || mixins.size() != 1) {
                return false;
            }

            Object only = mixins.iterator().next();
            if (!(only instanceof IMixinInfo mixinInfo)) {
                return false;
            }

            IMixinConfig config = mixinInfo.getConfig();
            if (config == null || !expectedConfigName.equals(config.getName())) {
                return false;
            }

            if (!matchesMixinName(mixinInfo, normMixin)) {
                return false;
            }

            List<String> targetClasses = mixinInfo.getTargetClasses();
            if (targetClasses == null || targetClasses.isEmpty()) {
                return false;
            }
            for (String candidate : targetClasses) {
                if (!isBlank(candidate) && normTarget.equals(toInternal(candidate))) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean matchesMixinName(IMixinInfo mixinInfo, String normExpectedMixin) {
        String className = mixinInfo.getClassName();
        if (!isBlank(className)) {
            return normExpectedMixin.equals(toInternal(className));
        }
        String alias = mixinInfo.getName();
        if (!isBlank(alias) && (alias.indexOf('.') >= 0 || alias.indexOf('/') >= 0)) {
            return normExpectedMixin.equals(toInternal(alias));
        }
        return false;
    }

    private static Method resolveGetMixins() {
        try {
            Method m = ClassInfo.class.getDeclaredMethod("getMixins");
            m.setAccessible(true);
            return m;
        } catch (Throwable t) {
            return null;
        }
    }

    private static String toInternal(String name) {
        return name.replace('.', '/');
    }

    private static boolean isBlank(String s) {
        return s == null || s.isEmpty();
    }
}
