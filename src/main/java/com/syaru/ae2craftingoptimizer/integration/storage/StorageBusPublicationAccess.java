package com.syaru.ae2craftingoptimizer.integration.storage;

import appeng.api.stacks.AEKey;
import appeng.api.storage.MEStorage;

/** Exposes the raw publication when the mount currently forwards it without filtering. */
public interface StorageBusPublicationAccess {
    default MEStorage aco$unfilteredPublicationDelegate() { return null; }
    CompositeStoragePublication<AEKey> aco$unfilteredStoragePublication();
}
