package com.syaru.ae2craftingoptimizer.api;

/** Access to a task of an executing job of AE2 or Advanced AE: its executions still to push. */
public interface TaskProgressAccess {
    long aco$value();

    void aco$value(long executions);
}
