package com.syaru.ae2craftingoptimizer.optimization.waiting;

import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Transform-time proof that {@code insertIntoCpus} and the CPU {@code insert} methods accept only
 * exact {@code waitingFor} keys, recorded once per class by the waiting mixin plugin.
 *
 * <p>The waiting mixins run at a priority above every other known mixin on these classes, so the
 * class node seen here already carries every other mod's injections. A handler call that is not
 * ACO's, an invokedynamic, or an overwrite by an unlisted mixin means another mod may accept
 * items there (Thunderbolt extended CPUs, ae2lt overload claims): the class then stays unproven and
 * its CPUs count as special waiters.</p>
 */
public final class WaitingIndexAudit {
    public static final int SERVICE = 1;
    public static final int STANDARD_CPU = 2;
    public static final int ADVANCED_CPU = 4;
    private static final String INSERT = "(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;)J";
    private static final String ADVANCED_SERVICE = "net.pedroksl.advanced_ae.mixins.cpu.MixinCraftingService";
    private static volatile int verified;

    private WaitingIndexAudit() {
    }

    public static boolean verified(int kind) {
        return (verified & kind) != 0;
    }

    /** Records the result for one audited class; a failed audit clears any earlier proof. */
    public static synchronized void record(int kind, boolean proven) {
        verified = proven ? verified | kind : verified & ~kind;
    }

    /** Audits the class one waiting mixin was just applied to; other mixins are ignored. */
    public static void recordApplied(String mixinClassName, ClassNode node) {
        if (mixinClassName.endsWith(".CraftingServiceWaitingIndexMixin")) {
            record(SERVICE, auditService(node));
        } else if (mixinClassName.endsWith(".CraftingCpuLogicWaitingMixin")) {
            record(STANDARD_CPU, auditLogic(node));
        } else if (mixinClassName.endsWith(".AdvancedAeLogicWaitingMixin")) {
            record(ADVANCED_CPU, auditLogic(node));
        }
    }

    /** CraftingService: the gate is installed and only AE2 and Advanced AE CPUs take inserts. */
    public static boolean auditService(ClassNode node) {
        return exactOnly(node, "insertIntoCpus", ADVANCED_SERVICE)
                && hooked(node, "insertIntoCpus") && hooked(node, "updateCPUClusters") && hooked(node, "submitJob");
    }

    /** CPU logic: insert accepts waitingFor keys only and every tracker hook is installed. */
    public static boolean auditLogic(ClassNode node) {
        return exactOnly(node, "insert", null) && hooked(node, "postChange") && hooked(node, "trySubmitJob")
                && hooked(node, "readFromNBT") && hooked(node, "finishJob");
    }

    static boolean exactOnly(ClassNode node, String name, String allowedOverwrite) {
        MethodNode method = find(node, name, INSERT);
        if (method == null || !mergedBy(method, allowedOverwrite)) {
            return false;
        }
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof InvokeDynamicInsnNode || foreignHandler(node, insn)) {
                return false;
            }
        }
        return true;
    }

    static boolean hooked(ClassNode node, String name) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && callsWaitingHook(node, method)) {
                return true;
            }
        }
        return false;
    }

    private static boolean callsWaitingHook(ClassNode node, MethodNode method) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(node.name)
                    && call.name.contains("$aco$waiting")) {
                return true;
            }
        }
        return false;
    }

    /** Mixin renames merged handlers to {@code kind$id$originalName}; ACO's own start with aco$. */
    private static boolean foreignHandler(ClassNode node, AbstractInsnNode insn) {
        return insn instanceof MethodInsnNode call && call.owner.equals(node.name)
                && call.name.indexOf('$') >= 0 && !call.name.contains("$aco$");
    }

    /** True when the method is native, or was overwritten by {@code allowedOverwrite} only. */
    private static boolean mergedBy(MethodNode method, String allowedOverwrite) {
        String merger = mergingMixin(method);
        return merger == null || merger.equals(allowedOverwrite);
    }

    private static String mergingMixin(MethodNode method) {
        if (method.visibleAnnotations == null) {
            return null;
        }
        for (AnnotationNode annotation : method.visibleAnnotations) {
            if (annotation.desc.endsWith("/MixinMerged;")) {
                return mixinName(annotation);
            }
        }
        return null;
    }

    private static String mixinName(AnnotationNode annotation) {
        for (int i = 0; annotation.values != null && i + 1 < annotation.values.size(); i += 2) {
            if ("mixin".equals(annotation.values.get(i))) {
                return String.valueOf(annotation.values.get(i + 1));
            }
        }
        return "";
    }

    private static MethodNode find(ClassNode node, String name, String desc) {
        for (MethodNode method : node.methods) {
            if (method.name.equals(name) && method.desc.equals(desc)) {
                return method;
            }
        }
        return null;
    }
}
