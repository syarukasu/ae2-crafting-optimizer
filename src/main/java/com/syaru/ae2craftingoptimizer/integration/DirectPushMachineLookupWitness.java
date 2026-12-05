package com.syaru.ae2craftingoptimizer.integration;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
    private static final List<String> GT_PORTS = List.of(
            "getItemHandlerCap(Lnet/minecraft/core/Direction;Z)Lnet/minecraftforge/items/IItemHandlerModifiable;",
            "getFluidHandlerCap(Lnet/minecraft/core/Direction;Z)Lcom/gregtechceu/gtceu/api/transfer/fluid/IFluidHandlerModifiable;");
    private static final String INTERFACE_LOGIC = "appeng/helpers/InterfaceLogic";
    private static final String GET_LOGIC = "getInterfaceLogic()L" + INTERFACE_LOGIC + ";";
    private static final Map<String, List<String>> AE_INTERFACES = Map.of(
            INTERFACE_LOGIC, List.of("getInventory()Lappeng/api/storage/MEStorage;",
                    "getLocalInventory()Lappeng/api/storage/MEStorage;", "getCapability(" + CAPABILITY_ARGUMENTS),
            "appeng/blockentity/misc/InterfaceBlockEntity", List.of(GET_LOGIC, "getCapability(" + CAPABILITY_ARGUMENTS),
            "appeng/parts/misc/InterfacePart", List.of(GET_LOGIC,
                    "getCapability(Lnet/minecraftforge/common/capabilities/Capability;)Lnet/minecraftforge/common/util/LazyOptional;"),
            "appeng/blockentity/networking/CableBusBlockEntity", List.of("getCapability(" + CAPABILITY_ARGUMENTS,
                    "getPart(Lnet/minecraft/core/Direction;)Lappeng/api/parts/IPart;"));
    private static final Set<String> VERIFIED_INTERFACES = ConcurrentHashMap.newKeySet();
    private static volatile boolean nativeNullLookup;
    private static volatile boolean nativeGtLookup;
    private static volatile boolean nativeGtPorts;

    private DirectPushMachineLookupWitness() {}

    public static void observe(ClassNode woven) {
        nativeNullLookup = matches(woven, "ae2", LOOKUP);
    }

    public static void observeGt(ClassNode woven) {
        nativeGtLookup = matches(woven, "gtceu", GT_LOOKUP);
    }

    public static void observeGtPorts(ClassNode woven) {
        nativeGtPorts = matches(woven, "gtceu", GT_PORTS);
    }

    public static void observeInterface(ClassNode woven) {
        var methods = AE_INTERFACES.get(woven.name);
        if (methods != null && matches(woven, "ae2", methods)) VERIFIED_INTERFACES.add(woven.name);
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
    public static boolean verifiedGtPorts() { return nativeGtPorts; }

    public static boolean verifiedInterface(Class<?> host, Class<?> part) {
        return VERIFIED_INTERFACES.contains(INTERFACE_LOGIC) && VERIFIED_INTERFACES.contains(host.getName().replace('.', '/'))
                && (part == null || VERIFIED_INTERFACES.contains(part.getName().replace('.', '/')));
    }
}
