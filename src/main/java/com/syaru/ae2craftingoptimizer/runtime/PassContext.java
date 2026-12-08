package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;

/**
 * The executeCrafting pass running on the server thread, if any, and the inventory currently being
 * refilled by {@code reinjectPatternInputs}. Static hooks of helper classes reach the gate here.
 */
public final class PassContext {
    private static TaskGate active;
    private static Object reinjecting;

    private PassContext() {
    }

    static void open(TaskGate gate) {
        active = gate;
        reinjecting = null;
    }

    static void close() {
        active = null;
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
    }

    /** The version step of one insert into {@code target}: 1 unless it returns the pass's own inputs. */
    public static int versionStep(Object target, long amount, Actionable mode) {
        return mode == Actionable.MODULATE && amount > 0 && target != reinjecting ? 1 : 0;
    }
}
