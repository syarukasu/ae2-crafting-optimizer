package com.syaru.ae2craftingoptimizer.api;

/** The remaining count of one crafting task plus the record of its last failed extraction. */
public interface TaskState {
    long aco$value();

    void aco$consume(long copies);

    /** Inventory version plus one at the last extraction that failed for lack of stock, 0 if none. */
    long aco$failedVersion();

    long aco$failedTick();

    void aco$markFailed(long versionPlusOne, long tick);

    /** Server tick plus one in which every provider of the task was busy or refused it, 0 if none. */
    long aco$dormantTick();

    void aco$markDormant(long tickPlusOne);
}
