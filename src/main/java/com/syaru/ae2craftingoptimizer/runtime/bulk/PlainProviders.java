package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import com.syaru.ae2craftingoptimizer.runtime.audit.PushHooks;
import java.io.IOException;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.service.MixinService;

/**
 * Whether a pattern provider class pushes exactly as AE2's {@link PatternProviderLogic} does, so a bulk
 * push may stand for its pushes: AE2's class itself, or a subclass (ExtendedAE's providers hold AE2's
 * class; others extend it) none of whose classes up to AE2's declares a method of the push, read from
 * its bytecode, and none of which carries a foreign mixin that changes one ({@link #REPLACED}). Without a mixin service (plain JVM fixtures)
 * no subclass can be read, so only AE2's class qualifies.
 */
public final class PlainProviders {
    /** The methods of {@code PatternProviderLogic} a push runs through or that gate it. */
    private static final Set<String> PUSH = Set.of("pushPattern", "getActiveSides", "findAdapter",
            "adapterAcceptsAll", "addToSendList", "sendStacksOut", "isBusy", "getCraftingLockedReason",
            "isBlocking", "onPushPatternSuccess", "rearrangeRoundRobin", "resetCraftingLock",
            "getAvailablePatterns", "getConfigManager");
    /**
     * The methods of {@link #PUSH} a bulk push stands for or counts on being AE2's. {@code getActiveSides} is called as it
     * is, so a mixin on it (AdvancedAE's leaves out the sides of its own providers) acts on a bulk push too.
     */
    public static final Set<String> REPLACED = Set.of("pushPattern", "findAdapter", "adapterAcceptsAll", "addToSendList",
            "sendStacksOut", "isBusy", "getCraftingLockedReason", "isBlocking", "onPushPatternSuccess",
            "rearrangeRoundRobin", "resetCraftingLock", "getAvailablePatterns", "getConfigManager");
    private static final ClassValue<Integer> CACHE = new ClassValue<>() {
        @Override
        protected Integer computeValue(Class<?> type) {
            return scan(type);
        }
    };

    private PlainProviders() {
    }

    /** Whether {@code type} (a {@code PatternProviderLogic}) keeps AE2's push. */
    public static boolean plain(Class<?> type) {
        return CACHE.get(type) == PushHooks.NONE;
    }

    /** Whether {@code type} keeps AE2's push but for hooks on a run's first and last copy ({@link PushHooks#EDGED}). */
    public static boolean edged(Class<?> type) {
        return CACHE.get(type) == PushHooks.EDGED;
    }

    private static int scan(Class<?> type) {
        int hooks = PushHooks.of(type.getName(), REPLACED);
        if (type == PatternProviderLogic.class || hooks == PushHooks.KEPT) {
            return hooks;
        }
        Class<?> parent = type.getSuperclass();
        boolean inherits = parent != null && ForeignMixins.serviceRunning() && keepsPush(type.getName());
        return inherits ? Math.max(hooks, CACHE.get(parent)) : PushHooks.KEPT;
    }

    private static boolean keepsPush(String className) {
        try {
            return inheritsPush(MixinService.getService().getBytecodeProvider().getClassNode(className));
        } catch (ClassNotFoundException | IOException unreadable) {
            return false;
        }
    }

    public static boolean inheritsPush(ClassNode node) {
        for (MethodNode method : node.methods) {
            if (PUSH.contains(method.name)) {
                return false;
            }
        }
        return true;
    }
}
