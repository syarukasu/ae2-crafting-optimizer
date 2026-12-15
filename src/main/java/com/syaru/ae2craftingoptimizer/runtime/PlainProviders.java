package com.syaru.ae2craftingoptimizer.runtime;

import appeng.helpers.patternprovider.PatternProviderLogic;
import java.io.IOException;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.service.MixinService;

/**
 * Whether a pattern provider class pushes exactly as AE2's {@link PatternProviderLogic} does, so a bulk
 * push may stand for its pushes: AE2's class itself, or a subclass (ExtendedAE's providers hold AE2's
 * class; others extend it) none of whose classes up to AE2's declares a method of the push, read from
 * its bytecode, and none of which carries a foreign mixin. Without a mixin service (plain JVM fixtures)
 * no subclass can be read, so only AE2's class qualifies.
 */
public final class PlainProviders {
    /** The methods of {@code PatternProviderLogic} a push runs through or that gate it. */
    private static final Set<String> PUSH = Set.of("pushPattern", "getActiveSides", "findAdapter",
            "adapterAcceptsAll", "addToSendList", "sendStacksOut", "isBusy", "getCraftingLockedReason",
            "isBlocking", "onPushPatternSuccess", "rearrangeRoundRobin", "resetCraftingLock",
            "getAvailablePatterns", "getConfigManager");
    private static final ClassValue<Boolean> CACHE = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return scan(type);
        }
    };

    private PlainProviders() {
    }

    /** Whether {@code type} (a {@code PatternProviderLogic}) keeps AE2's push. */
    public static boolean plain(Class<?> type) {
        return CACHE.get(type);
    }

    private static boolean scan(Class<?> type) {
        if (ForeignMixins.providerVetoed(type)) {
            return false;
        }
        if (type == PatternProviderLogic.class) {
            return true;
        }
        Class<?> parent = type.getSuperclass();
        return parent != null && ForeignMixins.serviceRunning() && keepsPush(type.getName()) && plain(parent);
    }

    private static boolean keepsPush(String className) {
        try {
            return inheritsPush(MixinService.getService().getBytecodeProvider().getClassNode(className));
        } catch (ClassNotFoundException | IOException unreadable) {
            return false;
        }
    }

    static boolean inheritsPush(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (PUSH.contains(method.name)) {
                return false;
            }
        }
        return true;
    }
}
