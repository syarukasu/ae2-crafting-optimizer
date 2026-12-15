package com.syaru.ae2craftingoptimizer.compat;

import java.util.List;

/**
 * Audited members, by feature. A listed but absent member guards against a new override
 * (for example, the matrix thread in ExtendedAE 1.4.17). See CompatSlice for the fingerprint.
 */
final class CompatChecks {
    private static final CompatSlice CUTTER_HOST = new CompatSlice(
            "com/glodblock/github/extendedae/common/tileentities/TileCircuitCutter",
            "getInput getTank getOutput",
            "3cef05408c2ee45bb6e063ab5a0a80338f6fcc2ce36af32534255c5caa549b97");
    private static final CompatSlice CUTTER_CONTEXT = new CompatSlice(
            "com/glodblock/github/extendedae/common/tileentities/TileCircuitCutter$CutterRecipeContext",
            "host testRecipe lambda$testRecipe$3 copyHostInv",
            "d911b54c51b1917507521f7dd710c1d7e2fcdaff1b8ace6888c8ab34f927392e");
    private static final CompatSlice CUTTER_RECIPE = new CompatSlice(
            "com/glodblock/github/extendedae/recipe/CircuitCutterRecipe",
            "getInput getFluid m_5818_ m_8043_",
            "f99ab359400ba2a707e0651ce13830423b655420f0d06c4f3b71181e367a5ebd");
    private static final CompatSlice INGREDIENT = new CompatSlice(
            "com/glodblock/github/extendedae/recipe/util/IngredientStack",
            "getAmount getIngredient consume isEmpty",
            "09c9e21bb3bb600e1b83c916fa5be123ccb982814e1bdb1a99112c185eff0944");
    private static final CompatSlice FLUID = new CompatSlice(
            "com/glodblock/github/extendedae/recipe/util/IngredientStack$Fluid",
            "getStackAmount checkType",
            "1153901755596e9ea480ea0e64da29ab0cbb0dfe64eaa68830597a289e4e7091");
    private static final CompatSlice ITEM = new CompatSlice(
            "com/glodblock/github/extendedae/recipe/util/IngredientStack$Item",
            "getStackAmount checkType",
            "6ccb9c2c58a5b27597a6cb626f1c6313bf6e8c631667baf8a36151731fddab9a");
    private static final CompatSlice LOOKUP = new CompatSlice(
            "com/glodblock/github/extendedae/util/recipe/ContainerRecipeContext",
            "currentRecipe findRecipe",
            "d19717660098bc7dcfe3845b69a03df5c20f9be657be15a49099397414b13885");
    private static final CompatSlice LOOKUP_BASE = new CompatSlice(
            "com/glodblock/github/extendedae/util/recipe/RecipeSearchContext",
            "currentRecipe findRecipe",
            "61ba06be17da4a99054436d4df2069d908b7342c010319b7459d4846c9e84d17");
    private static final CompatSlice LOOKUP_OWNER = new CompatSlice(
            "com/glodblock/github/extendedae/common/tileentities/TileCircuitCutter$CutterRecipeContext",
            "currentRecipe findRecipe",
            "63bd10cce14b883970a3854d5eadf2992b96f229469f16002a9e015bd83d4057");
    private static final CompatSlice LOOKUP_OC = new CompatSlice(
            "moakiee/mixin/MixinCircuitCutterOverclock",
            "ae2oc_getField ae2oc_getMethod",
            "fe3c5ad9ed7fab8881ce07d46ad26fcc3bc2b81328586d2955433151c622d040");
    private static final CompatSlice FILTER = new CompatSlice(
            "moakiee/Ae2OcConfig",
            "SPEC DISABLED_MACHINE_IDS isBlockIdDisabled",
            "29e069f93f8bf5fb187e2bfeacd457213af8c3fb164be9e84df094a3aec8f32c");
    private static final CompatSlice ENERGY = new CompatSlice(
            "moakiee/support/EnergyCardRuntime",
            "tryGetInstalledFromGetUpgrades tryInvokeNoArg tryGetField",
            "f9fb46d2dc45b4e263c78aa3f403c489b66bc428b891405a9c796f4a6fe36c22");
    private static final CompatSlice INSCRIBER = new CompatSlice(
            "com/glodblock/github/extendedae/common/me/InscriberThread",
            "cachedTask sideItemHandler hasCraftWork getTask",
            "cdc7a52a74795c5592e8812f59ae8ff311ab4e28ba28274cb8434d571d66f554");
    private static final CompatSlice INSCRIBER_FILTER = new CompatSlice(
            "com/glodblock/github/extendedae/common/me/InscriberThread$BaseFilter",
            "allowInsert",
            "6a46608afb160b5a1f86f4ce493ac08e1aa2e1b22de46f8ec0818940b2472992");
    private static final CompatSlice MATRIX_PROVIDER = new CompatSlice(
            "com/glodblock/github/extendedae/common/tileentities/matrix/TileAssemblerMatrixPattern",
            "pushPattern",
            "70efe8109f925a50a41dd94317f42153c99108c15d2e7a7c1fad86f8bff42b2a");
    private static final CompatSlice MATRIX_CLUSTER = new CompatSlice(
            "com/glodblock/github/extendedae/common/me/matrix/ClusterAssemblerMatrix",
            "pushCraftingJob",
            "c27cb50e29ad95104bc6f5ba818119720c24ab5db15b8f501e5972a4ee20b62e");
    private static final CompatSlice MATRIX_CRAFTER = new CompatSlice(
            "com/glodblock/github/extendedae/common/tileentities/matrix/TileAssemblerMatrixCrafter",
            "pushJob",
            "6f8524424106aa89d2b9db372309c1e7c0bf0d36bb5d5217a8e0a2bd5f4c7fa5");
    private static final CompatSlice MATRIX_THREAD = new CompatSlice(
            "com/glodblock/github/extendedae/common/me/CraftingThread",
            "acceptJob fillGrid",
            "f9aaa0a40370a6bc80360d787ab3ac8e371e7a9cb1dbf84e736477a20cfdcb71");
    private static final CompatSlice MATRIX_BASE = new CompatSlice(
            "com/glodblock/github/extendedae/common/me/CraftingMatrixThread",
            "acceptJob fillGrid",
            "9586db8c47b7932288e9cf5704e1b869f1c2768c8a077fd2d81eacfd116b682c");
    private static final CompatSlice DRAWER = new CompatSlice(
            "com/jaquadro/minecraft/storagedrawers/api/storage/IDrawer",
            "isEnabled isEmpty getAttributes getStoredItemPrototype getStoredItemCount",
            "c0157db9b8240e99d612cc12b308b23a8e1829802e78a8878d70980658598162");
    private static final CompatSlice ATTRIBUTES = new CompatSlice(
            "com/jaquadro/minecraft/storagedrawers/api/storage/IDrawerAttributes",
            "isSuspended",
            "4f9afc8b652b02f0e15d79c712210e9f4327e36a732fc57d7c9aa5c55de175b8");
    private static final CompatSlice GROUP = new CompatSlice(
            "com/jaquadro/minecraft/storagedrawers/api/storage/IDrawerGroup",
            "getDrawer getAccessibleDrawerSlots isGroupValid",
            "3fcddb799038030ac65ff744931db884947165eb883ffde065fcf873403c23db");
    private static final CompatSlice DRAWER_HANDLER = new CompatSlice(
            "com/jaquadro/minecraft/storagedrawers/capabilities/DrawerItemHandler",
            "group isSuspended extractItem getStackInSlot slotIsVirtual",
            "7be2a8ca7bd256f8b999a323a1735f76376f8a2347b46349eaf9848a6f4f2593");
    private static final CompatSlice PLATFORM = new CompatSlice(
            "com/jaquadro/minecraft/storagedrawers/capabilities/PlatformDrawerItemHandler",
            "extractItem getStackInSlot isSuspended",
            "575619e3c57bbed67a33b8b1b4eb5737de638064c6181451dbda0d632a868e33");
    private static final CompatSlice FACADE = new CompatSlice(
            "appeng/me/storage/ExternalStorageFacade$ItemHandlerFacade",
            "extractFromHandler",
            "cb323ad1526808223c5d35d94524d84b03da4d65c11d5560ecab385b1336fdc9");
    private static final CompatSlice MBD = new CompatSlice(
            "com/lowdragmc/mbd2/common/trait/item/ItemHandlerList",
            "handlers getSlots",
            "4b82c4d0c3c4aa74f48a84e4bb91da8f30306fe8cb30f666395b469c50791af6");
    private static final CompatSlice TRACKING = new CompatSlice(
            "net/oktawia/crazyae2addons/tracking/TrackingMEStorage",
            "delegate getAvailableStacks",
            "a32d8e92c0bd31b2a99b8e07778a04f1061963e6af3cdb363fd11da3d9ec18c1");
    private static final CompatSlice MEK_CONFIG = new CompatSlice(
            "mekanism/common/tile/component/TileComponentConfig",
            "tile sideChanged read getTransmissions getConfig",
            "37f9e3e317a168ace11598bd79c5f111a7eff16413775bd16e7c5cf5aa544320");
    private static final CompatSlice MEK_INFO = new CompatSlice(
            "mekanism/common/tile/component/config/ConfigInfo",
            "getDataType",
            "ac8206fe8d95530c8f2aee415e20bc362e6101d61329c50f25318d604357cb18");
    private static final CompatSlice MEK_FACE = new CompatSlice(
            "mekanism/api/RelativeSide",
            "fromDirections",
            "d2f8de4e033ed34da4854db6cc8c923596ba9cf2100e7d5fa5e550df89e25581");
    private static final CompatSlice MEK_BASIC = new CompatSlice(
            "mekanism/common/capabilities/holder/BasicHolder",
            "directionalSlots inventorySlots facingSupplier getSlots addSlotInternal",
            "c467ecaecf816bf26ac738ac0522ebf1fd73696efc1c7fb387df1e84ec0d491e");
    private static final CompatSlice MEK_CACHE = new CompatSlice(
            "mekanism/common/capabilities/holder/ConfigHolder",
            "cachedSlotInfo getSlotInfo",
            "4d09bda3fcdf0bcad894884d49a180b8c2e626e6992a68515c920a6c09667738");
    private static final CompatSlice GT_MACHINE = new CompatSlice(
            "com/gregtechceu/gtceu/api/machine/MetaMachine",
            "getLevel getPos setFrontFacing setUpwardsFacing",
            "dbd6a2ccb8b0b46fffd602966a4513809949f3c906edf4e848c6817adc949123");
    private static final CompatSlice GT_COVER = new CompatSlice(
            "com/gregtechceu/gtceu/api/machine/MachineCoverContainer",
            "getLevel getPos setCoverAtSide",
            "ba9ee4b8b330db41b595a4f0df580ac26d073a99de45b7c6e26ec42886c4f0ce");
    private static final CompatSlice NETWORK = new CompatSlice(
            "appeng/me/storage/NetworkStorage",
            "mount unmount extract isQueuedForRemoval flushQueuedOperations priorityInventory mountsInUse",
            "68333efe4873ce4ac85327865b3a9f17b882ab944f07b96519320ec395d425fd");
    private static final CompatSlice STORAGE = new CompatSlice(
            "appeng/me/storage/CompositeStorage",
            "setStorages forceCacheRebuild onTick getAvailableStacks",
            "7141fa978eddd7a60ee90e5a401cca122980bef78295cf2770209810ae1df06a");
    private static final CompatSlice CACHE = new CompatSlice(
            "appeng/me/storage/CompositeStorage$InventoryCache",
            "<init> update frontBuffer getAvailableKeys",
            "27b12d306a715083f00bb867e6a47a4f5a6031a98b53cb4b900493561775f058");
    private static final CompatSlice HANDLER = new CompatSlice(
            "appeng/me/storage/MEInventoryHandler",
            "getAvailableStacks canExtract passesBlackOrWhitelist",
            "8f248c5d01431e84a4590f50a7e091b8ccb9e64f0723a00ce331e92d8ad8d0b7");
    private static final CompatSlice DELEGATE = new CompatSlice(
            "appeng/me/storage/DelegatingMEInventory",
            "getDelegate getAvailableStacks",
            "02786cee7f9e5f11c30ab599d2cdb1b0348c2b244d65c21219d4b94c0a3f25d2");
    private static final CompatSlice BUS = new CompatSlice(
            "appeng/parts/storagebus/StorageBusPart$StorageBusInventory",
            "getDelegate setDelegate getAvailableStacks",
            "798fb6bb17bd900524a1ceabaf6b963fed06c46aa1dae3422ac67e154d5e34fd");
    private static final CompatSlice COUNTER = new CompatSlice(
            "appeng/api/stacks/KeyCounter",
            "addAll get add removeZeros iterator",
            "e0c635b7fc60592bd9715a54ec4701ad82b471b4a2e13dae3524110cf5099725");
    private static final CompatSlice ORDER = new CompatSlice(
            "appeng/hooks/ticking/ServerGridRepo",
            "networks toAdd toRemove getNetworks updateNetworks clear addNetwork removeNetwork",
            "0f52b8147ae78af9f7df5c5fcb658e7cf3f68b0c380c6aa7e975d7ed552045c7");
    private static final CompatSlice GRID = new CompatSlice(
            "appeng/hooks/ticking/TickHandler",
            "getGridList",
            "ad0224901851b761bfbe4d9dd09aea1ff4a846f382eced6caa13722ed3451166");
    private static final CompatSlice APO_LOCAL = new CompatSlice(
            "com/youtyan/apoex/util/ApoExContext",
            "<clinit> MEKANISM_TILE",
            "108462424f5cbd8f12210ca314917366efbf541a8f7c1655e608404c7f780a5c");
    private static final CompatSlice APO_CALLER = new CompatSlice(
            "com/youtyan/apoex/mixin/mekanism/tile/MixinTileEntityMekanism",
            "apoex_tickServer apoex_tickServerTail",
            "1b5282cb8342ab1f806f3195d28fd2577b57235b0c6001c20642f85daddff3f7");
    private static final CompatSlice GT_DISTINCT = new CompatSlice(
            "com/gregtechceu/gtceu/api/machine/trait/RecipeHandlerList",
            "<init> handlerMap getHandlerMap getCapabilities doesCapabilityBypassDistinct",
            "6b6542812efc435ebeb9adaff96b49f3b48dedd8c433189b22a453d540913bfd");
    private static final CompatSlice GT_BASE_RULE = new CompatSlice(
            "com/gregtechceu/gtceu/api/capability/recipe/RecipeCapability",
            "shouldBypassDistinct",
            "69a8530b531239623bf350981e1ba6d2f07a700f6599a59ce7a952f423baea68");
    private static final CompatSlice GT_ITEM_RULE = new CompatSlice(
            "com/gregtechceu/gtceu/api/capability/recipe/ItemRecipeCapability",
            "shouldBypassDistinct",
            "4456a4f47d6d1ca5dd472ed0fc883368bb1e396140287bfaaef2141144495e7e");
    private static final CompatSlice GT_FLUID_RULE = new CompatSlice(
            "com/gregtechceu/gtceu/api/capability/recipe/FluidRecipeCapability",
            "shouldBypassDistinct",
            "1c4c19c3fb2af8e7bbe24148688a6fa18e2b2bd61241ae0da7e3c2476708747c");
    private static final CompatSlice GT_EU_RULE = new CompatSlice(
            "com/gregtechceu/gtceu/api/capability/recipe/EURecipeCapability",
            "shouldBypassDistinct",
            "83a726856dab4ef749791174a976aab6a969e00ae5bc9ed66e0d9b8c766b1f2b");

    private CompatChecks() {
    }

    static List<CompatSlice> of(String mixin) {
        return switch (mixin) {
            case "CutterInputsMixin" -> List.of(CUTTER_CONTEXT, CUTTER_HOST, CUTTER_RECIPE, INGREDIENT, ITEM, FLUID);
            case "CutterLookupMixin" -> List.of(LOOKUP_OC, LOOKUP_OWNER, LOOKUP, LOOKUP_BASE);
            case "ExtendedInscriberWorkMixin" -> List.of(INSCRIBER, INSCRIBER_FILTER);
            case "MatrixInputsMixin" ->
                    List.of(MATRIX_PROVIDER, MATRIX_CLUSTER, MATRIX_CRAFTER, MATRIX_THREAD, MATRIX_BASE);
            case "OverclockFilterMixin" -> List.of(FILTER);
            case "EnergyCardLookupMixin" -> List.of(ENERGY);
            case "DrawerPeekMixin", "DrawerExtractionMixin" ->
                    List.of(DRAWER, ATTRIBUTES, GROUP, DRAWER_HANDLER, PLATFORM, FACADE);
            case "HandlerSlotsMixin" -> List.of(MBD);
            case "CrazyTrackingStorageViewMixin" -> List.of(TRACKING);
            case "MekanismConfigGenMixin" -> List.of(MEK_CONFIG, MEK_INFO, MEK_FACE);
            case "MekSlotsMixin" -> List.of(MEK_BASIC, MEK_FACE);
            case "MekConfigSlotsMixin" -> List.of(MEK_CACHE);
            case "GtMachineGenMixin", "GtCoverGenMixin" -> List.of(GT_COVER, GT_MACHINE);
            case "GtCapabilitiesMixin" -> List.of(GT_DISTINCT, GT_BASE_RULE, GT_ITEM_RULE, GT_FLUID_RULE, GT_EU_RULE);
            case "NetworkExtractionMixin" -> List.of(NETWORK);
            case "GridOrderMixin", "PublicGridListMixin" -> List.of(ORDER, GRID);
            case "CompositeStorageViewMixin", "CompositeCacheMixin" ->
                    List.of(STORAGE, CACHE, HANDLER, DELEGATE, BUS, COUNTER);
            case "ApoExTileContextMixin" -> List.of(APO_LOCAL, APO_CALLER);
            default -> List.of();
        };
    }
}
