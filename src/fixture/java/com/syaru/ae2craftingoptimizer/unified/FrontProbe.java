package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/**
 * Fixture access to the package-private seams of a standard front: a front made over a link and bound
 * to its CPU's live job, as {@link StandardSubmit} binds it after AE2's own submit checks.
 */
public final class FrontProbe {
    private FrontProbe() {
    }

    /** A front of {@code logic} over {@code link} for {@code output}, owned by nobody. */
    public static StandardFront front(FrontLogic logic, CraftingLink link, GenericStack output) {
        return new StandardFront(logic, new FrontInfo(link, -1, output, new CompoundTag(), false));
    }

    /** Binds {@code front} to the live job {@code jobId} of {@code host}, as {@link StandardSubmit} does. */
    public static void bind(UnifiedHost host, StandardFront front, UUID jobId) {
        UnifiedSlot slot = host.aco$jobs().slot(jobId);
        front.attach(slot.job());
        slot.front(front);
    }

    /** Whether {@code plan} submitted to {@code logic} would run on the v3 engine (its grid not consulted first). */
    public static boolean eligible(FrontLogic logic, appeng.api.networking.crafting.ICraftingPlan plan) {
        return StandardSubmit.eligible(logic, new StandardSubmit.Request(null, plan, null, null));
    }
}
