package com.syaru.ae2craftingoptimizer.runtime;

import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Fail-closed guard for running a CPU's standard crafts on the v3 engine. Such a job never reaches the
 * CPU logic's {@code executeCrafting} (its logic holds no AE2 job), so a mixin of another mod that only
 * hooks {@code executeCrafting} or the tick loop around it (AE2 Machines' handoff, Thunderbolt's
 * wrappers) changes nothing for it; its hooks still run for the jobs left to the logic itself. A logic
 * class with any other foreign mixin (one that hooks submission, insertion, saving or the getters the
 * v3 job answers) keeps every job on the logic, unless it is known to act only on jobs of its own mod
 * ({@link #OWN_JOBS_ONLY}). The answers are a concurrent map read by any thread; a lookup allocates nothing.
 */
public final class FrontMixins {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Set<String> LOOP = Set.of("executeCrafting", "tickCraftingLogic");
    private static final String INJECTION = "Lorg/spongepowered/asm/mixin/injection/";
    private static final String EXTRAS = "Lcom/llamalad7/mixinextras/";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    /**
     * Mixins whose hooks act only while their mod's own job runs on the logic and pass every other call
     * through: Advanced Quantum Engineering's exact jobs (submitted with a plan of no patterns, which the
     * v3 engine leaves to the logic, see {@code StandardSubmit}).
     */
    private static final Set<String> OWN_JOBS_ONLY = Set.of(
            "com.syaru.advancedquantumengineering.mixin.AdvCraftingExactLogicMixin");
    private static final ConcurrentHashMap<String, Boolean> CACHE = new ConcurrentHashMap<>();

    private FrontMixins() {
    }

    /**
     * Whether the CPU logic class {@code type} must keep its standard crafts. A class not answered yet is scanned
     * outside the map's locks, and the first answer stored wins (two threads at once reach the same answer).
     */
    public static boolean vetoed(Class<?> type) {
        if (!ForeignMixins.serviceRunning()) {
            return false;
        }
        String name = type.getName();
        Boolean known = CACHE.get(name);
        if (known != null) {
            return known;
        }
        Boolean found = scan(name);
        Boolean first = CACHE.putIfAbsent(name, found);
        return first != null ? first : found;
    }

    private static boolean scan(String className) {
        boolean veto = false;
        for (IMixinInfo info : Mixins.getMixinsForClass(className)) {
            if (!compatible(info)) {
                LOG.info("ACO keeps standard crafts of {} on its own logic because of mixin {}", className,
                        info.getClassName());
                veto = true;
            }
        }
        return veto;
    }

    private static boolean compatible(IMixinInfo info) {
        String name = info.getClassName();
        return ForeignMixins.knownCpuMixin(name) || OWN_JOBS_ONLY.contains(name) || ForeignMixins.accessorOnly(info)
                || loopOnly(info.getClassNode(0).methods);
    }

    /** Whether every injector and overwrite of the mixin targets {@code executeCrafting} or the tick. */
    static boolean loopOnly(List<MethodNode> methods) {
        for (MethodNode method : methods) {
            if (!loopOnly(method, method.visibleAnnotations) || !loopOnly(method, method.invisibleAnnotations)) {
                return false;
            }
        }
        return true;
    }

    private static boolean loopOnly(MethodNode method, List<AnnotationNode> annotations) {
        if (annotations == null) {
            return true;
        }
        for (AnnotationNode annotation : annotations) {
            if (outsideLoop(method, annotation)) {
                return false;
            }
        }
        return true;
    }

    /** An overwrite of another method, or an injector into any method but the loop's. */
    private static boolean outsideLoop(MethodNode method, AnnotationNode annotation) {
        return OVERWRITE.equals(annotation.desc) && !LOOP.contains(method.name)
                || injector(annotation.desc) && !targetsLoop(annotation.values);
    }

    private static boolean injector(String desc) {
        return desc.startsWith(INJECTION) || desc.startsWith(EXTRAS);
    }

    /** Whether the annotation's {@code method} targets are all loop methods (none named: not a loop hook). */
    private static boolean targetsLoop(List<Object> values) {
        int named = 0;
        for (int i = 0; values != null && i + 1 < values.size(); i += 2) {
            int found = "method".equals(values.get(i)) ? loopTargets(values.get(i + 1)) : 0;
            if (found < 0) {
                return false;
            }
            named += found;
        }
        return named > 0;
    }

    /** How many loop methods a {@code method} value names, or -1 if it names any other method. */
    private static int loopTargets(Object value) {
        int count = 0;
        for (Object target : value instanceof List<?> targets ? targets : List.of()) {
            if (!LOOP.contains(methodName(String.valueOf(target)))) {
                return -1;
            }
            count++;
        }
        return count;
    }

    /** The name in a target selector such as {@code Lowner;name(desc)} or {@code name}. */
    static String methodName(String selector) {
        int start = selector.indexOf(';') + 1;
        int paren = selector.indexOf('(', start);
        return selector.substring(start, paren < 0 ? selector.length() : paren);
    }
}
