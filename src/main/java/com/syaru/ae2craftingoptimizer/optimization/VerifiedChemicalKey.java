package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Set;
import mekanism.api.chemical.ChemicalStack;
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

    /** Includes the concrete native stack type, not only the chemical identity. */
    public static boolean matchesPayload(AEKey key) {
        return pinned && key != null && NAME.equals(key.getClass().getName()) && Applied.UNCHANGED
                && Payload.matches(key);
    }

    /** A stock journal can also track extension chemicals with ordinary object identity. */
    public static boolean matchesStockKey(AEKey key) {
        return matches(key) || key != null && NAME.equals(key.getClass().getName())
                && StockIdentity.VERIFIED && Payload.stockIdentity(key);
    }

    public static boolean matchesDirectDebit(AEKey key) {
        return pinned && key != null && NAME.equals(key.getClass().getName())
                && Applied.UNCHANGED && DirectDebit.VERIFIED && Payload.matches(key, true);
    }

    private static final class DirectDebit {
        private static final ClassValue<Boolean> NATIVE = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                return unchanged(type.getName());
            }
        };
        private static final boolean VERIFIED = unchanged(NAME) && unchanged(AEKey.class.getName())
                && unchanged("mekanism.api.chemical.Chemical") && unchanged(ChemicalStack.class.getName());

        private static boolean unchanged(String type) {
            return ScopedTransformOwners.matchesPhysical(type, Set.of(), Set.of());
        }
    }

    private static final class Payload {
        private static final Class<?> TYPE = findType();
        private static final MethodHandle STACK = findStackAccessor();
        private static final ClassValue<Boolean> STACKS = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                String hash = switch (type.getName()) {
                    case "mekanism.api.chemical.gas.GasStack" -> "e253f27b84ebfa67e90571277e34379eafedfbb756dd88bce86b7e62f911b6de";
                    case "mekanism.api.chemical.infuse.InfusionStack" -> "d264fdf4472d9ffdb63e9f9b4bdcf7226581bb017e00213ca67f886049feae5e";
                    case "mekanism.api.chemical.pigment.PigmentStack" -> "184abbbdbf71eff757610e4569e5f022c4b21793e74873c9e2416959d715891a";
                    case "mekanism.api.chemical.slurry.SlurryStack" -> "18d4110f05bb2b955c7ae028748362b95418e8ecaf2403ddde8fa53e45c05b99";
                    default -> null;
                };
                return hash != null && type.getClassLoader() == ChemicalStack.class.getClassLoader()
                        && OptionalAddonMixinContracts.matchesClass("mekanism", type.getName().replace('.', '/') + ".class", hash)
                        && Applied.unchanged(type.getName());
            }
        };

        static boolean matches(AEKey key) {
            return matches(key, false);
        }

        static boolean stockIdentity(AEKey key) {
            if (key.getClass() != TYPE || STACK == null) return false;
            try {
                var stack = (ChemicalStack<?>) STACK.invokeExact(key);
                if (stack == null || !STACKS.get(stack.getClass()) || stack.isEmpty()) return false;
                var identity = stack.getType();
                return identity != null && StockIdentity.NATIVE.get(identity.getClass());
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            } catch (Error failure) {
                throw failure;
            } catch (Throwable unavailable) {
                return false;
            }
        }

        static boolean matches(AEKey key, boolean direct) {
            if (key.getClass() != TYPE || STACK == null) return false;
            try {
                var stack = (ChemicalStack<?>) STACK.invokeExact(key);
                if (stack == null || !STACKS.get(stack.getClass())
                        || direct && !DirectDebit.NATIVE.get(stack.getClass()) || stack.isEmpty()) return false;
                Object identity = stack.getType();
                return identity != null && NATIVE_IDENTITIES.get(identity.getClass())
                        && (!direct || DirectDebit.NATIVE.get(identity.getClass()));
            } catch (RuntimeException | LinkageError unavailable) {
                return false;
            } catch (Error failure) {
                throw failure;
            } catch (Throwable unavailable) {
                return false;
            }
        }

        private static Class<?> findType() {
            try {
                return Class.forName(NAME, false, VerifiedChemicalKey.class.getClassLoader());
            } catch (ClassNotFoundException | LinkageError unavailable) {
                return null;
            }
        }

        private static MethodHandle findStackAccessor() {
            if (TYPE == null) return null;
            try {
                return MethodHandles.publicLookup().findVirtual(TYPE, "getStack", MethodType.methodType(ChemicalStack.class))
                        .asType(MethodType.methodType(ChemicalStack.class, AEKey.class));
            } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                return null;
            }
        }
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

    private static final class StockIdentity {
        private static final boolean VERIFIED = Applied.UNCHANGED
                && OptionalAddonMixinContracts.matchesClass("appmek", NAME.replace('.', '/') + ".class",
                        "3889d044b7aad373cb28b1698dabae5e663a9c76daf4dc71f2aef8c15a6a8e24")
                && OptionalAddonMixinContracts.matchesClass("mekanism", "mekanism/api/chemical/ChemicalStack.class",
                        "7308dfbb9c14f90c0120de6d41f72cff10d0697128e99404a76aa5c34c05c03d");
        private static final ClassValue<Boolean> NATIVE = new ClassValue<>() {
            @Override protected Boolean computeValue(Class<?> type) {
                try {
                    // The AppMek key delegates equality and hashCode to its stack's current chemical.
                    return type.getMethod("equals", Object.class).getDeclaringClass() == Object.class
                            && type.getMethod("hashCode").getDeclaringClass() == Object.class;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    return false;
                }
            }
        };
    }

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
