package com.syaru.ae2craftingoptimizer.runtime.bulk;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import com.syaru.ae2machines.runtime.AssemblyProvider;

/** Which providers are AE2 Machines' own ({@link FactoryProviders}): those its captured assemblies host. */
public final class FactoryProvidersCases {
    private FactoryProvidersCases() {
    }

    public static void run() {
        check(!FactoryProviders.own(String.class), "any other host's provider takes batches");
        check(FactoryProviders.own(AssemblyProvider.class), "a captured assembly's provider pushes copy by copy");
        System.out.println("  AE2 Machines' captured assemblies keep their own push, every other provider takes batches");
    }
}
