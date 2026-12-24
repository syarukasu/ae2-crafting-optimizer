package com.syaru.ae2craftingoptimizer.compat.shape;

import java.util.List;
import org.objectweb.asm.Opcodes;

/**
 * Structural checks of the Storage Drawers extraction skip ({@code DrawerLookup}), the ExtendedAE circuit slicer
 * ({@code CutterInputs}, {@code CutterInputs.Owner}) and the ExtendedAE inscriber thread; see {@link ClassShape}.
 * Audited against Storage Drawers 12.14.0 and 12.14.3 with AE2 15.4.10, 15.4.12 and AE2-UELM 15.5.0, ExtendedAE 1.4.10
 * to 1.4.12 and 1.4.18, and AE2 Overclocked 1.2.2-fix1 to 1.2.3-fix3.
 */
final class MachineShapes {
    private static final String DRAWERS = "com/jaquadro/minecraft/storagedrawers/";
    private static final String DRAWER = DRAWERS + "api/storage/IDrawer";
    private static final String ATTRIBUTES = DRAWERS + "api/storage/IDrawerAttributes";
    private static final String GROUP = DRAWERS + "api/storage/IDrawerGroup";
    private static final String HANDLER = DRAWERS + "capabilities/DrawerItemHandler";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    private static final String EAE = "com/glodblock/github/extendedae/";
    private static final String CUTTER = EAE + "common/tileentities/TileCircuitCutter";
    private static final String CONTEXT = CUTTER + "$CutterRecipeContext";
    private static final String CONTAINER = EAE + "util/recipe/ContainerRecipeContext";
    private static final String SEARCH = EAE + "util/recipe/RecipeSearchContext";
    private static final String RECIPE = EAE + "recipe/CircuitCutterRecipe";
    private static final String INGREDIENT = EAE + "recipe/util/IngredientStack";
    private static final String INVENTORY = "appeng/util/inv/AppEngInternalInventory";
    private static final String THREAD = EAE + "common/me/InscriberThread";
    private static final String CLASS = "java/lang/Class";
    private static final String RECIPE_FIELD = "Lnet/minecraft/world/item/crafting/Recipe;";
    /** What a drawer slot's extraction tests before it hands out anything (each is a skip of ours too). */
    private static final Need[] DRAWER_TESTS = {Need.calls(GROUP, "isGroupValid", "()Z"),
        Need.calls(HANDLER, "isSuspended", "()Z"), Need.calls(HANDLER, "slotIsVirtual", "(I)Z"),
        Need.calls(GROUP, "getAccessibleDrawerSlots", "()[I"), Need.calls(GROUP, "getDrawer", null),
        Need.calls(DRAWER, "isEnabled", "()Z"), Need.calls(DRAWER, "isEmpty", "()Z"),
        Need.calls(DRAWER, "getAttributes", null), Need.calls(ATTRIBUTES, "isSuspended", "()Z"),
        Need.calls(DRAWER, "getStoredItemCount", "()I")};

    private static final ClassShape DRAWER_API = new ClassShape(DRAWER)
            .method("isEnabled", "()Z")
            .method("isEmpty", "()Z")
            .method("getAttributes", "()L" + ATTRIBUTES + ";")
            .method("getStoredItemPrototype", "()" + STACK)
            .method("getStoredItemCount", "()I");
    private static final ClassShape DRAWER_ATTRIBUTES = new ClassShape(ATTRIBUTES).method("isSuspended", "()Z");
    private static final ClassShape DRAWER_GROUP = new ClassShape(GROUP)
            .method("getDrawer", "(I)L" + DRAWER + ";")
            .method("getAccessibleDrawerSlots", "()[I")
            .method("isGroupValid", "()Z");
    /** Slot 0 is virtual; the others follow the accessible slots and hand out nothing a test above rules out. */
    private static final ClassShape DRAWER_HANDLER = new ClassShape(HANDLER)
            .field("group", "L" + GROUP + ";")
            .method("extractItem", "(IIZ)" + STACK, DRAWER_TESTS)
            .method("getStackInSlot", "(I)" + STACK, Need.calls(DRAWER, "getStoredItemPrototype", null))
            .method("getStackInSlot", "(I)" + STACK, DRAWER_TESTS)
            .method("isSuspended", "()Z")
            .method("slotIsVirtual", "(I)Z", Need.prefix("is slot 0 alone", Opcodes.ILOAD, Opcodes.IFNE,
                    Opcodes.ICONST_1));
    private static final ClassShape PLATFORM = new ClassShape(DRAWERS + "capabilities/PlatformDrawerItemHandler")
            .parent(HANDLER)
            .absent("extractItem", "(IIZ)" + STACK)
            .absent("getStackInSlot", "(I)" + STACK)
            .absent("isSuspended", "()Z");
    /** AE2 extracts from a slot only when its stack matches the key: an empty slot gives 0 at once. */
    private static final ClassShape FACADE = new ClassShape("appeng/me/storage/ExternalStorageFacade$ItemHandlerFacade")
            .method("extractFromHandler", "(Lnet/minecraftforge/items/IItemHandler;ILappeng/api/stacks/AEItemKey;I"
                    + "Lappeng/api/config/Actionable;)I", Need.before(
                    Need.calls("net/minecraftforge/items/IItemHandler", "getStackInSlot", null),
                    Need.calls("appeng/api/stacks/AEItemKey", "matches", null)),
                    Need.calls(null, "wrapHandlerExtract", null));
    /** Storage Drawers before 12.14: no drawer is ever suspended, all else as after it. */
    private static final ClassShape EARLY_DRAWER_API = new ClassShape(DRAWER)
            .method("isEnabled", "()Z")
            .method("isEmpty", "()Z")
            .absent("getAttributes", "()L" + ATTRIBUTES + ";")
            .method("getStoredItemPrototype", "()" + STACK)
            .method("getStoredItemCount", "()I");
    private static final Need[] EARLY_TESTS = {Need.calls(GROUP, "isGroupValid", "()Z"),
        Need.calls(HANDLER, "slotIsVirtual", "(I)Z"), Need.calls(GROUP, "getAccessibleDrawerSlots", "()[I"),
        Need.calls(GROUP, "getDrawer", null), Need.calls(DRAWER, "isEnabled", "()Z"),
        Need.calls(DRAWER, "isEmpty", "()Z"), Need.calls(DRAWER, "getStoredItemCount", "()I")};
    private static final ClassShape EARLY_DRAWER_HANDLER = new ClassShape(HANDLER)
            .field("group", "L" + GROUP + ";")
            .method("extractItem", "(IIZ)" + STACK, EARLY_TESTS)
            .method("getStackInSlot", "(I)" + STACK, Need.calls(DRAWER, "getStoredItemPrototype", null))
            .method("getStackInSlot", "(I)" + STACK, EARLY_TESTS)
            .absent("isSuspended", "()Z")
            .method("slotIsVirtual", "(I)Z", Need.prefix("is slot 0 alone", Opcodes.ILOAD, Opcodes.IFNE,
                    Opcodes.ICONST_1));
    static final List<ClassShape> DRAWER_EARLY = List.of(EARLY_DRAWER_API, DRAWER_GROUP, EARLY_DRAWER_HANDLER, PLATFORM,
            FACADE);
    private static final List<ClassShape> DRAWER_SKIP = List.of(DRAWER_API, DRAWER_ATTRIBUTES, DRAWER_GROUP,
            DRAWER_HANDLER, PLATFORM, FACADE);

    private static final ClassShape CUTTER_HOST = new ClassShape(CUTTER)
            .method("getInput", "()L" + INVENTORY + ";", Need.reads(CUTTER, "input"))
            .method("getTank", "()Lappeng/helpers/externalstorage/GenericStackInv;", Need.reads(CUTTER, "tank"))
            .method("getOutput", "()L" + INVENTORY + ";", Need.reads(CUTTER, "output"));
    /**
     * The recipe test: the result simulated into the output, then each ingredient consumed from copies of the input.
     */
    private static final ClassShape CUTTER_TEST = new ClassShape(CONTEXT)
            .field("host", "L" + CUTTER + ";")
            .method("testRecipe", "(L" + RECIPE + ";)Z", Need.reads(CONTEXT, "host"), Need.reads(CUTTER, "output"),
                    Need.calls(INVENTORY, "insertItem", null), Need.calls(CONTEXT, "copyHostInv", null),
                    Need.calls(INGREDIENT, "checkType", null), Need.calls(INGREDIENT, "consume", null),
                    Need.calls(INGREDIENT, "isEmpty", "()Z"))
            .method("copyHostInv", "()Ljava/util/List;", Need.reads(CUTTER, "input"), Need.reads(CUTTER, "tank"),
                    Need.calls("appeng/api/stacks/AEFluidKey", "toStack", null));
    private static final ClassShape CUTTER_RECIPE = new ClassShape(RECIPE)
            .method("getInput", "()L" + INGREDIENT + "$Item;", Need.reads(RECIPE, "input"))
            .method("getFluid", "()L" + INGREDIENT + "$Fluid;", Need.reads(RECIPE, "fluid"))
            .method(null, "(Lnet/minecraft/core/RegistryAccess;)" + STACK, Need.reads(RECIPE, "output"));
    private static final ClassShape CUTTER_INGREDIENT = new ClassShape(INGREDIENT)
            .method("getAmount", "()I", Need.reads(INGREDIENT, "amount"))
            .method("getIngredient", "()Ljava/util/function/Predicate;", Need.reads(INGREDIENT, "ingredient"))
            .method("consume", "(Ljava/lang/Object;)V", Need.calls("java/util/function/Predicate", "test", null),
                    Need.calls(INGREDIENT, "getStackAmount", null), Need.writes(INGREDIENT, "amount"))
            .method("isEmpty", "()Z", Need.reads(INGREDIENT, "amount"));
    private static final List<ClassShape> CUTTER_INPUTS = List.of(CUTTER_TEST, CUTTER_HOST, CUTTER_RECIPE,
            CUTTER_INGREDIENT, kind("Item", "Lnet/minecraft/world/item/ItemStack;"),
            kind("Fluid", "Lnet/minecraftforge/fluids/FluidStack;"));
    /** AE2 Overclocked's lookups walk up from the class it is given, catching a miss at each level. */
    private static final ClassShape LOOKUP_OC = new ClassShape("moakiee/mixin/MixinCircuitCutterOverclock")
            .method("ae2oc_getField", "(Ljava/lang/Class;Ljava/lang/String;)Ljava/lang/reflect/Field;",
                    Need.calls(CLASS, "getDeclaredField", null), Need.calls(CLASS, "getSuperclass", null))
            .method("ae2oc_getMethod", "(Ljava/lang/Class;Ljava/lang/String;[Ljava/lang/Class;)Ljava/lang/reflect/Method;",
                    Need.calls(CLASS, "getDeclaredMethod", null), Need.calls(CLASS, "getSuperclass", null));
    /** {@code currentRecipe} and {@code findRecipe()} are declared two classes above the slicer's context. */
    private static final List<ClassShape> CUTTER_LOOKUP = List.of(LOOKUP_OC,
            new ClassShape(CONTEXT).parent(CONTAINER).absent("findRecipe", "()V").absent("currentRecipe", RECIPE_FIELD),
            new ClassShape(CONTAINER).parent(SEARCH).absent("findRecipe", "()V").absent("currentRecipe", RECIPE_FIELD),
            new ClassShape(SEARCH).field("currentRecipe", RECIPE_FIELD)
                    .method("findRecipe", "()V", Need.writes(SEARCH, "currentRecipe")));
    /** The thread's cached task, simulated into the side slot 1, which its filter always allows. */
    private static final List<ClassShape> INSCRIBER = List.of(new ClassShape(THREAD)
            .field("cachedTask", "Lappeng/recipes/handlers/InscriberRecipe;")
            .field("sideItemHandler", "L" + INVENTORY + ";")
            .method("hasCraftWork", "()Z", Need.before(Need.calls(THREAD, "getTask", null),
                    Need.calls(INVENTORY, "insertItem", null)), Need.reads(THREAD, "sideItemHandler"),
                    Need.calls("appeng/recipes/handlers/InscriberRecipe", "getResultItem", null))
            .method("getTask", "()Lappeng/recipes/handlers/InscriberRecipe;", Need.reads(THREAD, "cachedTask"),
                    Need.writes(THREAD, "cachedTask")),
            new ClassShape(THREAD + "$BaseFilter").method("allowInsert",
                    "(Lappeng/api/inventories/InternalInventory;I" + STACK + ")Z", Need.prefix("allows slot 1 always",
                    Opcodes.ILOAD, Opcodes.ICONST_1, Opcodes.IF_ICMPNE, Opcodes.ICONST_1, Opcodes.IRETURN)));

    private MachineShapes() {
    }

    /** An ingredient of one stack type: {@code checkType} is an instance test, the amount read from the stack. */
    private static ClassShape kind(String name, String stack) {
        return new ClassShape(INGREDIENT + "$" + name)
                .parent(INGREDIENT)
                .method("checkType", "(Ljava/lang/Object;)Z", Need.opcode(Opcodes.INSTANCEOF))
                .method("getStackAmount", "(" + stack + ")I");
    }

    static List<ClassShape> of(String mixin) {
        return switch (mixin) {
            case "DrawerPeekMixin", "DrawerExtractionMixin" -> DRAWER_SKIP;
            case "DrawerPeekEarlyMixin" -> DRAWER_EARLY;
            case "CutterInputsMixin" -> CUTTER_INPUTS;
            case "CutterLookupMixin" -> CUTTER_LOOKUP;
            case "ExtendedInscriberWorkMixin" -> INSCRIBER;
            default -> AdvShapes.of(mixin);
        };
    }
}
