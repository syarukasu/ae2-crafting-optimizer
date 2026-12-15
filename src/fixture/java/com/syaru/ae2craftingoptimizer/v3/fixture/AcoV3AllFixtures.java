package com.syaru.ae2craftingoptimizer.v3.fixture;

/** Single entrypoint executing all pure-JVM ACO v3 core fixtures. */
public final class AcoV3AllFixtures {

    private AcoV3AllFixtures() {
    }

    public static void main(final String[] args) {
        BigCountTableFixture.runAll();
        WaitingBitMaskFixture.runAll();
        FlatNetworkLedgerFixture.runAll();
        UnifiedJobPlannerFixture.runAll();
        BatchExecutorFixture.runAll();
        ActiveTaskListFixture.runAll();
        com.syaru.ae2craftingoptimizer.v3.exec.ParkedOrderFixture.runAll();
        BookingDriftFixture.runAll();
        DispatchBusyFixture.runAll();
        FlushReturnFixture.runAll();
        JobRoutingFixture.runAll();
        System.out.println("ALL ACO v3 CORE FIXTURES PASSED.");
    }
}
