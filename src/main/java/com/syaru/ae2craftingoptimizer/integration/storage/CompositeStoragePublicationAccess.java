package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;

public interface CompositeStoragePublicationAccess {
    CompositeStoragePublication<AEKey> aco$subscribeToStoragePublication();

    default boolean aco$orderedcompletelyEmpty() {
        return false;
    }

    default boolean aco$hasSynchronousRebuild() {
        return true;
    }

    default boolean aco$markSynchronousRebuild() {
        return false;
    }

    interface Cache extends CompositeStoragePublicationAccess {
        default boolean aco$orderedemptyTable() {
            return false;
        }
        boolean aco$updateStoragePublication();
    }
}
