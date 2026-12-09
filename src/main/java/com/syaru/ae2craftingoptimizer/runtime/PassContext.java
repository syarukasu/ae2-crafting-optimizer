package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;

/**
 * The executeCrafting pass running on the server thread, if any, and the inventory currently being
 * refilled by {@code reinjectPatternInputs}. Static hooks of helper classes reach the gate here.
 */
public final class PassContext {
    private static TaskGate active;
    private static CpuPushGuard guard;
    private static Object reinjecting;

    private PassContext() {
    }

    static void open(TaskGate gate) {
        active = gate;
        reinjecting = null;
    }

    static void close() {
        active = null;
        guard = null;
    }

    /** The running pass's push guard; set after {@link TaskGate#begin}, cleared with the pass. */
    static void guard(CpuPushGuard pushGuard) {
        guard = pushGuard;
    }

    /**
     * {@code PatternProviderLogic.pushPattern} HEAD: true when the running pass's guard answers false
     * (this provider refused this pattern in the tick).
     */
    public static boolean refuses(Object provider, Object details) {
        CpuPushGuard current = guard;
        return current != null && current.refuses(provider, details);
    }

    /** {@code PatternProviderLogic.pushPattern} returned false during the running pass. */
    public static void onRefused(Object provider, Object details) {
        CpuPushGuard current = guard;
        if (current != null) {
            current.refused(provider, details);
        }
    }

    /** {@code CraftingCpuHelper.extractPatternInputs} HEAD: true when the gate knows it fails. */
    public static boolean skipExtraction(Object sourceInventory, Object details) {
        TaskGate gate = active;
        return gate != null && gate.skipsExtraction(sourceInventory, details);
    }

    /** {@code CraftingCpuHelper.extractPatternInputs} RETURN; null inputs mean short of stock. */
    public static void onExtracted(Object sourceInventory, Object details, boolean failed) {
        TaskGate gate = active;
        if (gate != null) {
            gate.extracted(sourceInventory, details, failed);
        }
    }

    /** {@code PatternProviderLogic.pushPattern} returned true. */
    public static void onPushed(Object provider, IPatternDetails details) {
        TaskGate gate = active;
        if (gate != null) {
            gate.pushed(provider, details);
        }
    }

    /** {@code CraftingCpuHelper.reinjectPatternInputs} HEAD (target) and RETURN (null). */
    public static void reinjecting(Object targetInventory) {
        reinjecting = targetInventory;
        TaskGate gate = active;
        if (gate != null && targetInventory != null) {
            gate.loopReinject(targetInventory, guard);
        }
    }

    /** The version step of one insert into {@code target}: 1 unless it returns the pass's own inputs. */
    public static int versionStep(Object target, long amount, Actionable mode) {
        return mode == Actionable.MODULATE && amount > 0 && target != reinjecting ? 1 : 0;
    }
}
