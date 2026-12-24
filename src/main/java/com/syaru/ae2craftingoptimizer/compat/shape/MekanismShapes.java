package com.syaru.ae2craftingoptimizer.compat.shape;

import java.util.ArrayList;
import java.util.List;
import org.objectweb.asm.Opcodes;

/**
 * Structural checks of the Mekanism and Applied Mekanistics integrations of 3.0.3 (see {@link ClassShape}): the
 * chemical tank read ({@code MekTanksMixin}), the factory input answers ({@code MekInputCacheMixin} with
 * {@code MekRecipeFlushMixin}), the idle ejection skip ({@code MekEjectorMixin}) and the factory sort that loses nothing
 * ({@code MekFactorySortMixin}). Only mod-owned names are checked.
 * Audited against Mekanism 1.20.1-10.4.16.80 and Applied Mekanistics 1.4.3 (their release jars).
 */
final class MekanismShapes {
    private static final String KEY = "me/ramidzkh/mekae2/ae2/MekanismKey";
    private static final String STACK = "Lmekanism/api/chemical/ChemicalStack;";
    private static final String STACKS = "mekanism/api/chemical/ChemicalStack";
    private static final String HANDLER = "mekanism/api/chemical/IChemicalHandler";
    private static final String CAPABILITY = "Lnet/minecraftforge/common/capabilities/Capability;";
    private static final String CAPS = "me/ramidzkh/mekae2/MekCapabilities";
    private static final String STRATEGY = "me/ramidzkh/mekae2/ae2/stack/MekanismExternalStorageStrategy";
    private static final String FACTORY = "mekanism/common/tile/factory/";
    private static final String ITEM = "(Lnet/minecraft/world/item/ItemStack;)Z";
    private static final String CONTAINS = "(Ljava/lang/Object;)Z";
    private static final String PROVIDER = "()Lmekanism/common/recipe/IMekanismRecipeTypeProvider;";
    private static final String LOOKUP = "mekanism/common/recipe/lookup/";
    private static final String RECIPES = "mekanism/common/recipe/MekanismRecipeType";
    private static final String INPUTS = "mekanism/common/recipe/lookup/cache/IInputRecipeCache";
    private static final String CONFIG = "mekanism/common/tile/component/config/";
    private static final String TILE = FACTORY + "TileEntityFactory";
    private static final String PROCESS = TILE + "$ProcessInfo";
    private static final String PROCESS_INPUT = "(ILnet/minecraft/world/item/ItemStack;Lmekanism/api/inventory/IInventorySlot;"
            + "Lmekanism/api/inventory/IInventorySlot;Z)";
    private static final String EJECTOR = "mekanism/common/tile/component/TileComponentEjector";

    /** Applied Mekanistics' key: its form by the stack's class (gas 0 to slurry 3), compared by chemical alone. */
    private static final ClassShape MEK_KEY = new ClassShape(KEY)
            .parent("appeng/api/stacks/AEKey")
            .field("stack", STACK)
            .method("getForm", "()B", Need.prefix("answers 0 to 3 by the stack's class", Opcodes.ALOAD,
                    Opcodes.GETFIELD, Opcodes.INSTANCEOF, Opcodes.IFEQ, Opcodes.ICONST_0, Opcodes.IRETURN, Opcodes.ALOAD,
                    Opcodes.GETFIELD, Opcodes.INSTANCEOF, Opcodes.IFEQ, Opcodes.ICONST_1, Opcodes.IRETURN, Opcodes.ALOAD,
                    Opcodes.GETFIELD, Opcodes.INSTANCEOF, Opcodes.IFEQ, Opcodes.ICONST_2, Opcodes.IRETURN, Opcodes.ALOAD,
                    Opcodes.GETFIELD, Opcodes.INSTANCEOF, Opcodes.IFEQ, Opcodes.ICONST_3, Opcodes.IRETURN))
            .method("getStack", "()" + STACK, Need.reads(KEY, "stack"))
            .method("withAmount", "(J)" + STACK, Need.reads(KEY, "stack"), Need.pure())
            .method("equals", "(Ljava/lang/Object;)Z", Need.calls(STACKS, "getType", null),
                    Need.calls("java/util/Objects", "equals", null));
    /** Its external storage inserts a key into the handler of the key's form, through the handler's own insert. */
    private static final ClassShape MEK_FACADE = new ClassShape("me/ramidzkh/mekae2/ae2/stack/ChemicalHandlerFacade")
            .method("insert", "(Lappeng/api/stacks/AEKey;JLappeng/api/config/Actionable;"
                    + "Lappeng/api/networking/security/IActionSource;)J", Need.calls(KEY, "getForm", "()B"),
                    Need.calls(KEY, "withAmount", "(J)" + STACK),
                    Need.calls(HANDLER, "insertChemical", "(" + STACK + "Lmekanism/api/Action;)" + STACK));
    /** ... whose handlers are the four capabilities in the order of the forms. */
    private static final ClassShape MEK_STRATEGY = new ClassShape(STRATEGY)
            .method("<init>", null, Need.before(Need.readsStatic(CAPS, "GAS_HANDLER_CAPABILITY"),
                    Need.readsStatic(CAPS, "INFUSION_HANDLER_CAPABILITY")),
                    Need.before(Need.readsStatic(CAPS, "INFUSION_HANDLER_CAPABILITY"),
                            Need.readsStatic(CAPS, "PIGMENT_HANDLER_CAPABILITY")),
                    Need.before(Need.readsStatic(CAPS, "PIGMENT_HANDLER_CAPABILITY"),
                            Need.readsStatic(CAPS, "SLURRY_HANDLER_CAPABILITY")));
    /** Mekanism's handler contract the read uses, and the capabilities it looks up. */
    private static final ClassShape MEK_HANDLER = new ClassShape(HANDLER)
            .method("getTanks", "()I")
            .method("getChemicalInTank", "(I)" + STACK)
            .method("getTankCapacity", "(I)J")
            .method("isValid", "(I" + STACK + ")Z");
    private static final ClassShape MEK_CAPS = new ClassShape("mekanism/common/capabilities/Capabilities")
            .field("GAS_HANDLER", CAPABILITY)
            .field("INFUSION_HANDLER", CAPABILITY)
            .field("PIGMENT_HANDLER", CAPABILITY)
            .field("SLURRY_HANDLER", CAPABILITY);
    /** Every audited factory answers input validity with its recipe type's input cache alone. */
    private static final ClassShape FACTORY_BASE = new ClassShape(FACTORY + "TileEntityFactory")
            .field("type", "Lmekanism/common/content/blocktype/FactoryType;")
            .method("getFactoryType", "()Lmekanism/common/content/blocktype/FactoryType;",
                    Need.reads(FACTORY + "TileEntityFactory", "type"), Need.pure())
            .confine("assigns type", Need.writes(FACTORY + "TileEntityFactory", "type"), "<init>");
    private static final ClassShape SINGLE = new ClassShape(LOOKUP + "ISingleRecipeLookupHandler")
            .method("containsRecipe", CONTAINS, Need.calls(LOOKUP + "cache/SingleInputRecipeCache", "containsInput",
                    null), Need.pure());
    private static final ClassShape DOUBLE = new ClassShape(LOOKUP + "IDoubleRecipeLookupHandler")
            .method("containsRecipeA", CONTAINS, Need.calls(LOOKUP + "cache/DoubleInputRecipeCache", "containsInputA",
                    null), Need.pure());
    /** Mekanism drops its input caches only through {@code clearCache}, the method the flush hooks. */
    private static final ClassShape RECIPE_TYPE = new ClassShape(RECIPES)
            .method("clearCache", "()V", Need.calls(RECIPES, "clearCaches", "()V"))
            .method("clearCaches", "()V", Need.calls(INPUTS, "clear", "()V"))
            .confine("clears an input cache", Need.calls(INPUTS, "clear", "()V"), "clearCaches");
    /** An ejection gathers the non-empty output tanks of its type and emits them; it writes nothing else. */
    private static final ClassShape EJECT = new ClassShape(EJECTOR)
            .method("eject", "(Lmekanism/common/lib/transmitter/TransmissionType;L" + CONFIG + "ConfigInfo;)V",
                    Need.calls(CONFIG + "DataType", "canOutput", "()Z"),
                    Need.calls(CONFIG + "ConfigInfo", "getSlotInfo", null),
                    Need.calls(CONFIG + "slot/ChemicalSlotInfo", "getTanks", "()Ljava/util/List;"),
                    Need.calls("mekanism/api/chemical/IChemicalTank", "isEmpty", "()Z"),
                    Need.calls(CONFIG + "slot/FluidSlotInfo", "getTanks", "()Ljava/util/List;"),
                    Need.calls("mekanism/api/fluid/IExtendedFluidTank", "isEmpty", "()Z"),
                    Need.calls(CONFIG + "slot/EnergySlotInfo", "getContainers", "()Ljava/util/List;"),
                    Need.calls("mekanism/api/energy/IEnergyContainer", "isEmpty", "()Z"),
                    Need.calls("mekanism/common/util/ChemicalUtil", "emit", null),
                    Need.calls("mekanism/common/util/FluidUtils", "emit", null),
                    Need.calls("mekanism/common/util/CableUtils", "emit", null), Need.pure())
            .method("tickServer", "()V", Need.calls(EJECTOR, "eject", null));
    private static final ClassShape SLOT_INFO = new ClassShape(CONFIG + "ConfigInfo")
            .method("getSlotInfo", "(L" + CONFIG + "DataType;)L" + CONFIG + "slot/ISlotInfo;",
                    Need.reads(CONFIG + "ConfigInfo", "slotInfo"), Need.pure());
    private static final ClassShape CAN_OUTPUT = new ClassShape(CONFIG + "DataType")
            .method("canOutput", "()Z", Need.pure());
    private static final List<ClassShape> TANKS = List.of(MEK_KEY, MEK_FACADE, MEK_STRATEGY, MEK_HANDLER, MEK_CAPS);
    private static final List<ClassShape> INPUT_CACHE = inputCache();
    private static final List<ClassShape> EJECTION = List.of(EJECT, SLOT_INFO, CAN_OUTPUT, holder("ChemicalSlotInfo",
            "tanks"), holder("FluidSlotInfo", "tanks"), holder("EnergySlotInfo", "containers"));

    /** The factory's sort, its slots in the order of its processes, and what our own sort asks and sets. */
    private static final List<ClassShape> SORT = List.of(new ClassShape(TILE)
            .field("inputSlots", "Ljava/util/List;")
            .field("outputSlots", "Ljava/util/List;")
            .method("<init>", null, Need.before(Need.calls(PROCESS, "inputSlot", null), Need.calls(PROCESS, "outputSlot",
                    null)), Need.before(Need.calls(PROCESS, "outputSlot", null), Need.calls(PROCESS, "secondaryOutputSlot",
                    null)), Need.reads(TILE, "processInfoSlots"))
            .method("sortInventory", "()V", Need.reads(TILE, "processInfoSlots"),
                    Need.calls(TILE, "addEmptySlotsAsTargets", null), Need.calls(TILE, "distributeItems", null))
            .method("inputProducesOutput", PROCESS_INPUT + "Z")
            .method("getRecipeForInput", PROCESS_INPUT + "Lmekanism/api/recipes/MekanismRecipe;")
            .method("getNeededInput", "(Lmekanism/api/recipes/MekanismRecipe;Lnet/minecraft/world/item/ItemStack;)I"),
            new ClassShape("mekanism/common/inventory/slot/FactoryInputInventorySlot").method("setStackUnchecked",
                    "(Lnet/minecraft/world/item/ItemStack;)V"));

    private MekanismShapes() {
    }

    /** The two mixins apply together: one list for both, so a break turns both off. */
    private static List<ClassShape> inputCache() {
        List<ClassShape> shapes = new ArrayList<>(List.of(FACTORY_BASE, SINGLE, DOUBLE, RECIPE_TYPE));
        shapes.add(factory("TileEntityItemStackToItemStackFactory", "containsRecipe", true));
        shapes.add(factory("TileEntityItemStackGasToItemStackFactory", "containsRecipeA", true));
        shapes.add(factory("TileEntityCombiningFactory", "containsRecipeA", false));
        shapes.add(factory("TileEntityMetallurgicInfuserFactory", "containsRecipeA", false));
        shapes.add(factory("TileEntitySawingFactory", "containsRecipe", false));
        return List.copyOf(shapes);
    }

    /** A factory that answers with {@code lookup} alone, its recipe type chosen by its factory type or fixed. */
    private static ClassShape factory(String name, String lookup, boolean byType) {
        String owner = FACTORY + name;
        ClassShape shape = new ClassShape(owner)
                .method("isValidInputItem", ITEM, Need.calls(owner, lookup, CONTAINS), Need.callsOnly(owner, lookup),
                        Need.pure())
                .absent(lookup, CONTAINS);
        return byType ? shape.method("getRecipeType", PROVIDER, Need.reads(owner, "type"), Need.readsOnly(owner, "type"),
                Need.pure()) : shape.method("getRecipeType", PROVIDER, Need.readsOnly(owner), Need.pure());
    }

    /** A slot info that hands out the list it holds. */
    private static ClassShape holder(String name, String field) {
        String owner = CONFIG + "slot/" + name;
        String getter = "tanks".equals(field) ? "getTanks" : "getContainers";
        return new ClassShape(owner).method(getter, "()Ljava/util/List;", Need.reads(owner, field), Need.pure());
    }

    static List<ClassShape> of(String mixin) {
        return switch (mixin) {
            case "MekTanksMixin" -> TANKS;
            case "MekInputCacheMixin", "MekRecipeFlushMixin" -> INPUT_CACHE;
            case "MekEjectorMixin" -> EJECTION;
            case "MekFactorySortMixin" -> SORT;
            default -> IndustrialShapes.Sync.of(mixin);
        };
    }
}
