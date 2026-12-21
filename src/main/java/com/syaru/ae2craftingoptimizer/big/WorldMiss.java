package com.syaru.ae2craftingoptimizer.big;

/**
 * A question a planner thread asked that the server thread has not answered yet ({@link PlanWorld}): the attempt ends
 * where it stands, the question is kept, and the calculation runs again once the server thread has answered it
 * ({@link BigCalculation#retry}). Never a failure of the plan, so no branch catches it.
 */
final class WorldMiss extends RuntimeException {
    static final WorldMiss INSTANCE = new WorldMiss();
    private static final long serialVersionUID = 1L;

    private WorldMiss() {
        super("planner question not answered on the server thread yet", null, false, false);
    }
}
