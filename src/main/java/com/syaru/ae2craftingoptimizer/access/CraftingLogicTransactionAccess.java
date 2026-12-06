package com.syaru.ae2craftingoptimizer.access;

public interface CraftingLogicTransactionAccess extends NativeCraftingExecutionOwner {
    CraftingOwnerTransactionAccess aco$getCraftingOwner();
    boolean aco$isOrdinaryCraftingBlocked();
    void aco$flagCountedTransferFault();
}
