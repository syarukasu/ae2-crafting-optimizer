package com.syaru.ae2craftingoptimizer.integration;

import appeng.api.networking.crafting.ICraftingProvider;
import com.syaru.ae2craftingoptimizer.access.BulkProviderMembershipAccess;
import java.util.Collections;
import java.util.Iterator;

public final class FactorySessionProviderScan {
    private static final Class<?> FACTORY_SESSION = findFactorySession();

    private FactorySessionProviderScan() {}

    public static Iterator<ICraftingProvider> iterator(Iterable<ICraftingProvider> providers) {
        if (FACTORY_SESSION != null && providers instanceof BulkProviderMembershipAccess membership
                && membership.aco$hasNoBulkProvider(FACTORY_SESSION)) {
            // Without a factory session this loop only tests types for one full native turn.
            return Collections.emptyIterator();
        }
        return providers.iterator();
    }

    private static Class<?> findFactorySession() {
        try {
            return Class.forName("com.syaru.ae2machines.runtime.FactorySession", false,
                    FactorySessionProviderScan.class.getClassLoader());
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return null;
        }
    }
}
