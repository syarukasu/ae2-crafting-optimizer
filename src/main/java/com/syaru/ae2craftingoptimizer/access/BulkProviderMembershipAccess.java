package com.syaru.ae2craftingoptimizer.access;

/** True only if a full native turn through this list would find no candidate of this type. */
public interface BulkProviderMembershipAccess {
    boolean aco$hasNoBulkProvider(Class<?> providerType);
}
