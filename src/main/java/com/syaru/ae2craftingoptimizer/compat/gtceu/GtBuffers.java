package com.syaru.ae2craftingoptimizer.compat.gtceu;

import com.syaru.ae2craftingoptimizer.compat.shape.ShapeChecks;
import com.syaru.ae2craftingoptimizer.runtime.audit.PushHooks;

/**
 * Which of GTCEu's ME pattern buffers take many copies in one push ({@code GtBufferMixin}). The buffer has no limit and is
 * never busy, so AE2's push per copy went on for as long as the CPU had operations left: with a large order and a CPU of
 * many co-processors, for minutes within one server tick. An add-on's buffer (GTMUtils, GT Extra) extends GTCEu's and
 * hands each push to the same internal slot; its own push may only ask whether the pattern is its, or it stays per copy, as
 * any buffer does whose push another mod hooks.
 */
public final class GtBuffers {
    private static final String MIXIN = "GtBufferMixin";
    private static final String BUFFER = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine";
    private static final String SLOT = BUFFER + "$InternalSlot";
    private static final ClassValue<Boolean> REPEATS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return unhooked(SLOT, SLOT) && plain(type);
        }
    };

    private GtBuffers() {
    }

    /** Whether one push of a buffer of class {@code type} may stand for many. */
    public static boolean repeats(Class<?> type) {
        return REPEATS.get(type);
    }

    /** Whether {@code type} is GTCEu's buffer, or extends it with a push that only hands on, and none is hooked. */
    private static boolean plain(Class<?> type) {
        for (Class<?> next = type; next != null; next = next.getSuperclass()) {
            if (!unhooked(next.getName(), BUFFER)) {
                return false;
            }
            if (next.getName().equals(BUFFER)) {
                return true;
            }
            ClassLoader loader = next.getClassLoader();
            if (!ShapeChecks.bufferProblem(next.getName(), loader::getResourceAsStream).isEmpty()) {
                return false;
            }
        }
        return false;
    }

    /** Whether no other mod hooks the methods of the class {@code name} that ACO counts on in {@code checked}. */
    private static boolean unhooked(String name, String checked) {
        return PushHooks.of(name, ShapeChecks.methods(MIXIN, checked)) == PushHooks.NONE;
    }
}
