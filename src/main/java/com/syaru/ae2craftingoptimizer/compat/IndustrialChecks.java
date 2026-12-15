package com.syaru.ae2craftingoptimizer.compat;

import java.util.List;

/** Version-sensitive members of industrial mods and their integration hooks. */
final class IndustrialChecks {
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
    private static final CompatSlice MEK_OUTPUTS = new CompatSlice(
            "mekanism/common/tile/component/config/ConfigInfo",
            "<init> slotInfo sideConfig facingSupplier addSlotInfo getSupportedDataTypes getSides getSidesForData lambda$getSidesForData$3",
            "29516b11905a0daa97dac90ec07534f01ce9ea6dc25b689c372569fa5bf61672");
    private static final CompatSlice MEK_DIRECTION = new CompatSlice(
            "mekanism/api/RelativeSide",
            "getDirection",
            "78c6dbf9e6d9ddb48bed78e1bdd3b3f8881ec957e9a93be3bd30c95537ff9f52");

    private IndustrialChecks() {
    }

    static List<CompatSlice> of(String mixin) {
        return switch (mixin) {
            case "MekanismConfigGenMixin" -> List.of(MEK_CONFIG, MEK_INFO, MEK_FACE);
            case "MekSlotsMixin" -> List.of(MEK_BASIC, MEK_FACE);
            case "MekConfigSlotsMixin" -> List.of(MEK_CACHE);
            case "GtMachineGenMixin", "GtCoverGenMixin" -> List.of(GT_COVER, GT_MACHINE);
            case "GtCapabilitiesMixin" -> List.of(GT_DISTINCT, GT_BASE_RULE, GT_ITEM_RULE, GT_FLUID_RULE, GT_EU_RULE);
            case "ApoExTileContextMixin" -> List.of(APO_LOCAL, APO_CALLER);
            case "MekOutputsMixin" -> List.of(MEK_OUTPUTS, MEK_DIRECTION);
            default -> List.of();
        };
    }
}
