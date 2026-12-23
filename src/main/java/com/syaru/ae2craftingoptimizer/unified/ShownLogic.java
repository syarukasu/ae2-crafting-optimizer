package com.syaru.ae2craftingoptimizer.unified;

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

    /** The AE2 job the logic holds, shown or its own, or null. */
    JobAccess aco$held();

    /** AE2's own {@code finishJob} of the job the logic holds, other mods' hooks included. */
    void aco$finishHeld(boolean success);
}
