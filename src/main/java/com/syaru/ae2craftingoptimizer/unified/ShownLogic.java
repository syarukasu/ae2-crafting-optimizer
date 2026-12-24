package com.syaru.ae2craftingoptimizer.unified;

import appeng.api.stacks.KeyCounter;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.JobAccess;

/**
 * A CPU logic that keeps the AE2 job its {@code trySubmitJob} made while the v3 engine runs that craft ({@link
 * ShownJob}), so that other mods' code finds the job where AE2 keeps it. Implemented beside {@link FrontLogic} by the
 * CPU logic mixins. Server thread only.
 */
public interface ShownLogic {
    /** Whether the AE2 job the logic holds only shows the v3 job it fronts, and is not run by the logic. */
    boolean aco$shows();

    void aco$shows(boolean shown);

    /** The logic's inventory: empty while it shows a job, but for what other mods put into it. */
    ListCraftingInventory aco$inventory();

    /**
     * What other mods' hooks on the logic say it awaits beside its v3 job: AE2's own answers of the emptied shown job,
     * their additions included.
     */
    KeyCounter aco$aside();

    /** The AE2 job the logic holds, shown or its own, or null. */
    JobAccess aco$held();

    /** AE2's own {@code finishJob} of the job the logic holds, other mods' hooks included. */
    void aco$finishHeld(boolean success);
}
