package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.api.JobAccess;
import appeng.crafting.inv.ListCraftingInventory;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;

/**
 * A job an AE2 or Advanced AE CPU logic runs itself (one read from a save made before the v3 engine ran
 * its crafts), with what the logic holds for it: the CPU's inventory and the elapsed-time tracker in its
 * saved form.
 *
 * @param job the executing job
 * @param inventory the logic's inventory (the job's items)
 * @param tracker the job's elapsed-time tracker, as AE2 saves it
 */
public record OwnJob(JobAccess job, ListCraftingInventory inventory, CompoundTag tracker) {
    /** Jobs that stay on their logic; weak, so a finished job is forgotten with it. */
    private static final Set<Object> KEPT = Collections.newSetFromMap(new WeakHashMap<>());

    /** The own job of {@code logic}, if it holds one, stays on it. */
    static void keep(FrontLogic logic) {
        if (logic.aco$ownJob()) {
            keep(logic.aco$ownJobParts().job());
        }
    }

    static void keep(JobAccess job) {
        KEPT.add(job);
    }

    static boolean kept(JobAccess job) {
        return KEPT.contains(job);
    }
}
