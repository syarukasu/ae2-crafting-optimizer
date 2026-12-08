package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.networking.crafting.ICraftingProvider;
import java.lang.reflect.Proxy;

/**
 * The v3 TickGuardState on AE2's own CPUs ({@link CpuPushGuard}): within one tick a refusing provider
 * is asked once, real pushes stop at the slow-path budget however many operations the CPU has, and
 * the next tick starts afresh. 1,000,000 push attempts against stalled providers cost 4 real calls.
 */
public final class CpuPushGuardFixture {
    private CpuPushGuardFixture() {
    }

    public static void main(String[] args) {
        stalledProviders();
        budgetCap();
        System.out.println("CpuPushGuard fixture passed (TickGuardState on AE2 and Advanced AE CPUs)");
    }

    private static void stalledProviders() {
        int[] calls = new int[1];
        ICraftingProvider[] providers = new ICraftingProvider[4];
        for (int i = 0; i < providers.length; i++) {
            providers[i] = provider(calls, false);
        }
        CpuPushGuard guard = new CpuPushGuard();
        int pushed = 0;
        for (int attempt = 0; attempt < 1_000_000; attempt++) {
            pushed += guard.push(providers[attempt % 4], null, null, 7L) ? 1 : 0;
        }
        check(pushed == 0 && calls[0] == 4, "stalled providers asked once per tick: " + calls[0]);
        guard.push(providers[0], null, null, 8L);
        check(calls[0] == 5, "next tick asks again");
    }

    private static void budgetCap() {
        int[] calls = new int[1];
        ICraftingProvider accepting = provider(calls, true);
        CpuPushGuard guard = new CpuPushGuard();
        int pushed = 0;
        for (int attempt = 0; attempt < 100_000; attempt++) {
            pushed += guard.push(accepting, null, null, 1L) ? 1 : 0;
        }
        int budget = com.syaru.ae2craftingoptimizer.v3.config.AcoFlags.SLOW_PATH_TICK_BUDGET;
        check(pushed == budget && calls[0] == budget && guard.exhausted(), "real pushes capped at " + budget);
        check(guard.push(accepting, null, null, 2L), "budget resets next tick");
    }

    private static ICraftingProvider provider(int[] calls, boolean accepts) {
        return (ICraftingProvider) Proxy.newProxyInstance(ICraftingProvider.class.getClassLoader(),
                new Class<?>[] {ICraftingProvider.class}, (self, method, args) -> switch (method.getName()) {
                    case "pushPattern" -> {
                        calls[0]++;
                        yield accepts;
                    }
                    case "hashCode" -> System.identityHashCode(self);
                    case "equals" -> self == args[0];
                    default -> null;
                });
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
