package com.syaru.ae2craftingoptimizer.access;

public interface OrdinaryWaveEnergyAccess {
    /** Number of full waves that can draw from one native source without observable transitions. */
    long aco$ordinaryWaveEnergyLimit(long energyPerWave, long offeredWaves);
}
