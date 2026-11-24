package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;

public interface CompositeStoragePublicationAccess {
    CompositeStoragePublication<AEKey> aco$subscribeToStoragePublication();

    interface Cache extends CompositeStoragePublicationAccess {
        boolean aco$updateStoragePublication();
    }
}
