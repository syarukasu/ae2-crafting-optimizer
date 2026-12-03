package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;

public interface BasicCellPublicationAccess {
    CompositeStoragePublication<AEKey> aco$basicCellPublication();
    boolean aco$appendBasicCellStock(StorageBusReadSet<AEKey> target);
}
