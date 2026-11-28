package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import org.spongepowered.asm.mixin.Mixins;

/** Marks only the private KeyCounter.addAll for a sparse processing-pattern input. */
public final class SparseProviderInputCopy {
    private static final ThreadLocal<Boolean> COPYING = new ThreadLocal<>();

    private SparseProviderInputCopy() {}

    public interface Records {
        boolean aco$copySingletonInputTo(Object2LongMap<AEKey> destination);
    }

    // Only the records putAll implementation is bypassed. Preserve additional transformed owners.
    private static final class Owners {
        static final boolean PINNED = confirmed();
        private static boolean confirmed() {
            try {
                return Mixins.getMixinsForClass("appeng.api.stacks.AEKey2LongMap$OpenHashMap").stream()
                        .allMatch(m -> "ae2_crafting_optimizer.mixins.json".equals(m.getConfig().getName())
                                && "com.syaru.ae2craftingoptimizer.mixin.UnorderedCraftingCandidatesMixin"
                                        .equals(m.getClassName()))
                        && Mixins.getMixinsForClass("it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap").isEmpty()
                        && Mixins.getMixinsForClass("it.unimi.dsi.fastutil.objects.AbstractObject2LongMap").isEmpty()
                        && Mixins.getMixinsForClass("it.unimi.dsi.fastutil.objects.Object2LongMaps").isEmpty();
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }

    public static boolean active() {
        return COPYING.get() == Boolean.TRUE && Owners.PINNED;
    }

    public static void append(KeyCounter snapshot, KeyCounter source) {
        Boolean previous = COPYING.get();
        if (previous == Boolean.TRUE) {
            snapshot.addAll(source);
            return;
        }
        COPYING.set(Boolean.TRUE);
        try {
            snapshot.addAll(source);
        } finally {
            COPYING.set(previous);
        }
    }
}
