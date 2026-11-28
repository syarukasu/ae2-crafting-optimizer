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
        if (!pinned || key == null || !NAME.equals(key.getClass().getName()) || !Applied.UNCHANGED) return false;
        Object identity = key.getPrimaryKey();
        return identity != null && NATIVE_IDENTITIES.get(identity.getClass());
    }

    private static final ClassValue<Boolean> NATIVE_IDENTITIES = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            return switch (type.getName()) {
                case "mekanism.api.chemical.gas.Gas", "mekanism.api.chemical.infuse.InfuseType",
                        "mekanism.api.chemical.pigment.Pigment", "mekanism.api.chemical.slurry.Slurry" ->
                        Applied.unchanged(type.getName());
                default -> false;
            };
        }
    };

    private static final class Applied {
        private static final boolean UNCHANGED = unchanged(NAME)
                && unchanged("mekanism.api.chemical.Chemical")
                && unchanged("mekanism.api.chemical.ChemicalStack");

        private static boolean unchanged(String type) {
            try {
                return Mixins.getMixinsForClass(type).isEmpty();
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }
}
