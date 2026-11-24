package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;

/** Exposes the raw publication when the mount currently forwards it without filtering. */
public interface StorageBusPublicationAccess {
    CompositeStoragePublication<AEKey> aco$unfilteredStoragePublication();
}
