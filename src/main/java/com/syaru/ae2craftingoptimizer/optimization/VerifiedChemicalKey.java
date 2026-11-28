package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEKey;
import org.spongepowered.asm.mixin.Mixins;

/** Applied Mekanistics keys with the native fixed chemical identity contract. */
public final class VerifiedChemicalKey {
    private static final String NAME = "me.ramidzkh.mekae2.ae2.MekanismKey";
    private static volatile boolean pinned;

    private VerifiedChemicalKey() {}

    public static void enablePinnedVersion() { pinned = true; }

    public static boolean matches(AEKey key) {
        return pinned && key != null && NAME.equals(key.getClass().getName()) && Applied.UNCHANGED;
    }

    private static final class Applied {
        private static final boolean UNCHANGED = verified();

        private static boolean verified() {
            try {
                return Mixins.getMixinsForClass(NAME).isEmpty();
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
