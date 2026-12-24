package com.syaru.ae2craftingoptimizer.unified.front;

import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/**
 * Fixture access to the package-private seams of a standard front: a front made over a link and bound
 * to its CPU's live job, as {@code StandardSubmit} binds it after AE2's own submit checks.
 */
public final class FrontProbe {
    private FrontProbe() {
    }

    /** A front of {@code logic} over {@code link} for {@code output}, owned by nobody. */
    public static StandardFront front(FrontLogic logic, CraftingLink link, GenericStack output) {
        return new StandardFront(logic, new FrontInfo(link, -1, output, new CompoundTag(), false));
    }

    /** Binds {@code front} to the live job {@code jobId} of {@code host}, as {@code StandardSubmit} does. */
    public static void bind(UnifiedHost host, StandardFront front, UUID jobId) {
        UnifiedSlot slot = host.aco$jobs().slot(jobId);
        front.attach(slot.job());
        slot.front(front);
    }
}
