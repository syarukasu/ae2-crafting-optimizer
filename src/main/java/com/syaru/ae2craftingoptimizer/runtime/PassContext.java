package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;

/**
 * The executeCrafting pass running on the server thread, if any, and the inventory currently being
 * refilled by {@code reinjectPatternInputs}. Static hooks of helper classes reach the gate here.
 */
public final class PassContext {
    private static LoopGuard active;
    private static PushRefusals guard;
    private static Object reinjecting;

    private PassContext() {
    }

    static void open(LoopGuard gate) {
        active = gate;
        reinjecting = null;
    }

    static void close() {
        active = null;
        guard = null;
    }

    /** The running pass's refusals; set after {@link LoopGuard#begin}, cleared with the pass. */
    static void refusals(PushRefusals pushRefusals) {
        guard = pushRefusals;
    }

    /**
     * {@code PatternProviderLogic.pushPattern} HEAD: true when the running pass's guard answers false
     * (this provider refused this pattern in the tick).
     */
    public static boolean refuses(Object provider, Object details) {
        PushRefusals current = guard;
        return current != null && current.refuses(provider, details);
    }

    /** {@code PatternProviderLogic.pushPattern} returned false during the running pass. */
    public static void onRefused(Object provider, Object details) {
        PushRefusals current = guard;
        if (current != null) {
            current.refused(provider, details);
        }
    }

    /** {@code CraftingCpuHelper.extractPatternInputs} HEAD: true when the gate knows it fails. */
    public static boolean skipExtraction(Object sourceInventory, Object details) {
        LoopGuard gate = active;
        return gate != null && gate.skipsExtraction(sourceInventory, details);
    }

    /** {@code CraftingCpuHelper.extractPatternInputs} RETURN; null inputs mean short of stock. */
    public static void onExtracted(Object sourceInventory, Object details, boolean failed) {
        LoopGuard gate = active;
        if (gate != null) {
            gate.extracted(sourceInventory, details, failed);
        }
    }

    /** {@code CraftingCpuHelper.reinjectPatternInputs} HEAD (target) and RETURN (null). */
    public static void reinjecting(Object targetInventory) {
        reinjecting = targetInventory;
        LoopGuard gate = active;
        if (gate != null && targetInventory != null) {
            gate.loopReinject(targetInventory, guard);
        }
    }

    /** The version step of one insert into {@code target}: 1 unless it returns the pass's own inputs. */
    public static int versionStep(Object target, long amount, Actionable mode) {
        return mode == Actionable.MODULATE && amount > 0 && target != reinjecting ? 1 : 0;
    }
}
