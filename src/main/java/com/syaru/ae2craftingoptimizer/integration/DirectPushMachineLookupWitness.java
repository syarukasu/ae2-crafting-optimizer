package com.syaru.ae2craftingoptimizer.integration;

import java.io.IOException;
import java.util.List;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

/** Certifies the parts of the installed machine lookups replaced by the router. */
public final class DirectPushMachineLookupWitness {
    private static final List<String> LOOKUP = List.of("of(Lnet/minecraft/world/level/Level;"
            + "Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;"
            + "Lnet/minecraft/world/level/block/entity/BlockEntity;)Lappeng/api/implementations/blockentities/ICraftingMachine;");
    private static final String GT_MACHINE = "Lcom/gregtechceu/gtceu/api/machine/MetaMachine;";
    private static final String CAPABILITY_ARGUMENTS = "Lnet/minecraftforge/common/capabilities/Capability;"
            + "Lnet/minecraft/core/Direction;)Lnet/minecraftforge/common/util/LazyOptional;";
    private static final List<String> GT_LOOKUP = List.of("getMetaMachine()" + GT_MACHINE,
            "getCapability(" + CAPABILITY_ARGUMENTS, "getCapability(" + GT_MACHINE + CAPABILITY_ARGUMENTS);
    private static volatile boolean nativeNullLookup;
    private static volatile boolean nativeGtLookup;

    private DirectPushMachineLookupWitness() {}

    public static void observe(ClassNode woven) {
        nativeNullLookup = matches(woven, "ae2", LOOKUP);
    }

    public static void observeGt(ClassNode woven) {
        nativeGtLookup = matches(woven, "gtceu", GT_LOOKUP);
    }

    private static boolean matches(ClassNode woven, String mod, List<String> methods) {
        try {
            var physical = new ClassNode();
            new ClassReader(OptionalAddonMixinContracts.classBytes(mod, woven.name + ".class")).accept(
                    physical, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            String expected = ProviderRouteOwnership.digest(physical, methods, true);
            return !expected.isEmpty() && expected.equals(ProviderRouteOwnership.digest(woven, methods, true));
        } catch (IOException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    public static boolean verified() { return nativeNullLookup; }
    public static boolean verifiedGt() { return nativeGtLookup; }
}
