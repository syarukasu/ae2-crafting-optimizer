package com.syaru.ae2craftingoptimizer.runtime;

import net.minecraftforge.fml.ModList;

/**
 * Whether a CPU has pending overload claims of Thunderbolt or AE2 Lightning Tech. Such a CPU accepts
 * keys beyond its exact {@code waitingFor} list, so the insert gate must visit every CPU while one
 * is pending. Any linkage problem with those mods is treated as "pending" for good.
 */
public final class OverloadProbe {
    private static final boolean THUNDERBOLT = loaded("thunderbolt");
    private static final boolean AE2LT = loaded("ae2lt");
    public static final boolean ACTIVE = THUNDERBOLT || AE2LT;
    private static boolean broken;

    private OverloadProbe() {
    }

    public static boolean pending(Object logic) {
        if (broken) {
            return true;
        }
        try {
            return THUNDERBOLT && com.moakiee.thunderbolt.ae2.overload.cpu.OverloadCpuStateManager.INSTANCE
                    .hasAnyPending(logic)
                    || AE2LT && com.moakiee.ae2lt.overload.runtime.cpu.OverloadCpuStateManager.INSTANCE
                    .hasAnyPending(logic);
        } catch (LinkageError error) {
            broken = true;
            GridWaiting.report("an overload probe that failed to link: " + error, error.getClass());
            return true;
        }
    }

    private static boolean loaded(String modId) {
        ModList mods = ModList.get();
        return mods != null && mods.isLoaded(modId);
    }
}
