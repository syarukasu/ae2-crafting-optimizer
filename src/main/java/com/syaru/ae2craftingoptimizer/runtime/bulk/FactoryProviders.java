package com.syaru.ae2craftingoptimizer.runtime.bulk;

/**
 * The pattern providers AE2 Machines hosts itself, for a captured assembly: such a host finds the machines beside its
 * provider on its own, not in the world, so each copy goes by the provider's own push. Told by its host's name, so that no
 * class of the mod is loaded. A provider that stands in a factory cell's world is an ordinary one: it is refused while its
 * factory holds work, which the first copy of every batch asks ({@code PushHooks.EDGED}), and its targets are found as
 * AE2 finds them.
 */
public final class FactoryProviders {
    private static final String HOSTS = "com.syaru.ae2machines.";

    private FactoryProviders() {
    }

    /** Whether a provider hosted by {@code host} is a captured assembly's. */
    public static boolean own(Class<?> host) {
        return host.getName().startsWith(HOSTS);
    }
}
