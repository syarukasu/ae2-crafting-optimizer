package com.syaru.ae2craftingoptimizer.unified;

import com.syaru.ae2craftingoptimizer.api.JobAccess;
import appeng.crafting.inv.ListCraftingInventory;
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
}
