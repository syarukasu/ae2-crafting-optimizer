package com.syaru.ae2craftingoptimizer.api;

/** A crafting CPU whose logic object can be reached without referencing optional mod classes. */
public interface CpuLogicOwner {
    Object aco$craftingLogic();
}
