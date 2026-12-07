package com.syaru.ae2craftingoptimizer.integration;

import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import net.minecraftforge.fml.loading.FMLLoader;

/** Checks optional owners before a mixin that depends on their private layout is selected. */
public final class OptionalAddonMixinContracts {
    private static final String ADVANCED = "advanced_ae";
    private static final String GT = "gtceu";
    private static final String ADV_LOGIC = "net.pedroksl.advanced_ae.common.logic.";
    private static final String GT_BUFFER = "com.gregtechceu.gtceu.integration.ae2.machine.";
    private static final String GT_RECIPE = "com.gregtechceu.gtceu.api.recipe.";

    // These three class files are identical in the original 1.3.5 and 1.3.6 Forge JARs.
    private static final OwnerClass PROVIDER = new OwnerClass(ADVANCED, ADV_LOGIC + "AdvPatternProviderLogic",
            "7b15bd2f31481cc10e2ac70ba72a62130dda38b5d2d38d2defae8f53493c5946");
    private static final OwnerClass HOST = new OwnerClass(ADVANCED, ADV_LOGIC + "AdvPatternProviderLogicHost",
            "cb6be81c9891cb1af7ffe620474084c7fa4a160ed89c253309981c5ad477bd62");
    private static final OwnerClass CHAMBER = new OwnerClass(ADVANCED,
            "net.pedroksl.advanced_ae.common.entities.ReactionChamberEntity",
            "bb59e446b3f2043cf154df10bb09e29174820881e027f218719161acf5df1821");
    private static final OwnerClass BUFFER = new OwnerClass(GT, GT_BUFFER + "MEPatternBufferPartMachine",
            "05c38b7cbb7eb8bbf3e6cae3a7a16dfe7fca17584c384669dea438c19c10649d");
    private static final OwnerClass SLOT = new OwnerClass(GT, GT_BUFFER + "MEPatternBufferPartMachine$InternalSlot",
            "d10620da37734580b7ae00254506d0752f0fba34fc8f69a7099136ffa590e310");
    private static final OwnerClass ITEM_HANDLER = new OwnerClass(GT, GT_BUFFER + "trait.InternalSlotRecipeHandler$SlotItemRecipeHandler",
            "ff12bbfb775cbcd17c768e3a0a23e4ea5744287723335e20ab4f2f266db4f24d");
    private static final OwnerClass FLUID_HANDLER = new OwnerClass(GT, GT_BUFFER + "trait.InternalSlotRecipeHandler$SlotFluidRecipeHandler",
            "41064eaf2154bc4fe37ba1ee4bfb7b13201c33596f3185177fcd6f82dc4d7358");
    private static final OwnerClass RECIPE_LOGIC = new OwnerClass(GT, "com.gregtechceu.gtceu.api.machine.trait.RecipeLogic",
            "6bdc6d8a54f3e7e753f2f3d93dac4bc49f4ee2c35050c9948717d235e2c0d5ff");
    private static final OwnerClass RECIPE_TYPE = new OwnerClass(GT, GT_RECIPE + "GTRecipeType",
            "72aaed23317a7136b96898c89830e4f67af53f01cae0a35e2a52f1465cb19d38");
    private static final OwnerClass RECIPE_DB = new OwnerClass(GT, GT_RECIPE + "lookup.RecipeDB",
            "13cc128e7073e4b2abb0c8a0816cdbacaf5c5cbfb34e3475beb45cc90e043fb5");

    private OptionalAddonMixinContracts() {}

    public static boolean receiptClassesMatch() {
        return ReceiptClasses.MATCH;
    }

    private static final class ReceiptClasses {
        private static final boolean MATCH =
                matchesClass("ae2", "appeng/helpers/patternprovider/PatternProviderLogic.class", "77132116b776d1ac237759986878758f5083d6ddfaec6cd163b71c7886c3fff6")
                && matchesClass("ae2", "appeng/helpers/patternprovider/PatternProviderTargetCache.class", "a74e9c4e6888aac85dfb297caf746f4ca2cc70264d194c5b7dd559b633cee6b6")
                && matchesClass("ae2", "appeng/helpers/patternprovider/PatternProviderTargetCache$1.class", "a6035bbf68b220cb585fa243026155aeaee005b9641ea0a98951f0dbfe37bf17")
                && matchesClass("ae2", "appeng/me/storage/CompositeStorage.class", "8823a1827bd0dfddb3c7093e15f614864d9838688c842f0ea9279f62984218c9")
                && matchesClass("ae2", "appeng/me/storage/ExternalStorageFacade.class", "106044c11cbb280ea2000cc68d13996c86a422095c0f8e1073babb3a710b9bf9")
                && matchesClass("ae2", "appeng/me/storage/ExternalStorageFacade$ItemHandlerFacade.class", "55ea16ed708faa41b8e53a78e64507deb062f0859ffa5d6b93e98062f7140f65");
    }

    public static boolean mekanismSlotClassesMatch() {
        return MekanismNativeClasses.MATCH;
    }

    private static final class MekanismNativeClasses {
        private static final boolean MATCH =
                matchesClass("mekanism", "mekanism/api/inventory/IMekanismInventory.class", "2976b380f271ef9218580972a43c7debafeddd4e17ccb5a7b9646a822981059f")
                && matchesClass("mekanism", "mekanism/common/capabilities/holder/ConfigHolder.class", "c99e5544b2b86342e9f35322006f0f422b5fd170b7baea636840226c03ce4942")
                && matchesClass("mekanism", "mekanism/common/capabilities/holder/slot/ConfigInventorySlotHolder.class", "10a1e372c995041a421fbc159374e5594261b0789ee77e5b99e5854773a45096")
                && matchesClass("mekanism", "mekanism/common/capabilities/proxy/ProxyHandler.class", "f3db33666d68993bd8cde9d8229488915ddcc3c9419fed1db267987fd0150119")
                && matchesClass("mekanism", "mekanism/common/capabilities/proxy/ProxyItemHandler.class", "df7296dca2e62cc265abf0d42723f8c89e7cdb1b08ac15aef3df87f425d3e097")
                && matchesClass("mekanism", "mekanism/common/capabilities/resolver/manager/CapabilityHandlerManager.class", "ba1154d24185c9824ff56137ce03550e2fd35ffebe98248797d26ff9f948fcb8")
                && matchesClass("mekanism", "mekanism/common/capabilities/resolver/manager/ItemHandlerManager.class", "a6bf38b8f4566cc5543c8e10bccfde65437ed1c0a03226da72d194fe8aa07987")
                && matchesClass("mekanism", "mekanism/common/tile/base/TileEntityMekanism.class", "7d8e523033781f7a9602fe14bd5a135ee88e96e84ca40eb724aca834681690ac")
                && matchesClass("mekanism", "mekanism/common/tile/component/config/slot/BaseSlotInfo.class", "19416fbdd9f574e53b9b1607e31a9ee8ac974df2fed5309759240be54daca680")
                && matchesClass("mekanism", "mekanism/common/tile/component/config/slot/InventorySlotInfo.class", "fcbd0d3666ef4751261f1a1b19912eb8269efb840cf804ae1111613bc422bf50");
    }

    public static boolean contractAllows(String targetClassName, String mixinClassName) {
        String simpleName = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        return switch (simpleName) {
            case "AdvancedAePatternProviderLogicTargetAccessMixin", "AdvancedAePatternProviderIntentCaptureMixin" ->
                    matches(targetClassName, PROVIDER, HOST);
            case "AdvancedAeReactionChamberRecipeCacheMixin" -> matches(targetClassName, CHAMBER);
            case "GTBufferCountedTargetMixin" -> matches(targetClassName, BUFFER, SLOT);
            case "GTBufferCountedSlotMixin" -> matches(targetClassName, SLOT, BUFFER);
            case "GTBufferItemTotalMixin" -> matches(targetClassName, ITEM_HANDLER, SLOT, BUFFER);
            case "GTBufferFluidTotalMixin" -> matches(targetClassName, FLUID_HANDLER, SLOT, BUFFER);
            case "GTCEuRecipeLogicIntentFastPathMixin" -> matches(targetClassName, RECIPE_LOGIC, RECIPE_TYPE, RECIPE_DB);
            case "GTRecipeDbIntentViewMixin" -> matches(targetClassName, RECIPE_DB, RECIPE_LOGIC, RECIPE_TYPE);
            default -> true;
        };
    }

    private static boolean matches(String targetClassName, OwnerClass target, OwnerClass... dependencies) {
        if (!target.name().equals(targetClassName) || !target.present()) {
            return false;
        }
        for (OwnerClass dependency : dependencies) {
            if (!dependency.present()) {
                return false;
            }
        }
        return true;
    }

    private record OwnerClass(String modId, String name, String expectedHash) {
        boolean present() {
            return matchesClass(modId, name.replace('.', '/') + ".class", expectedHash);
        }
    }

    public static boolean matchesClass(String modId, String resource, String expectedHash) {
        try {
            var loading = FMLLoader.getLoadingModList();
            var owner = loading == null ? null : loading.getModFileById(modId);
            if (owner == null) return false;
            try (var input = Files.newInputStream(owner.getFile().findResource(resource))) {
                byte[] hash = MessageDigest.getInstance("SHA-256").digest(input.readAllBytes());
                return expectedHash.equals(HexFormat.of().formatHex(hash));
            }
        } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    public static byte[] classBytes(String modId, String resource) throws IOException {
        var loading = FMLLoader.getLoadingModList();
        var owner = loading == null ? null : loading.getModFileById(modId);
        if (owner == null) throw new IOException("Mod is not loaded: " + modId);
        try (var input = Files.newInputStream(owner.getFile().findResource(resource))) {
            return input.readAllBytes();
        }
    }

    static boolean matchesModJar(String modId, String expectedHash) {
        try {
            var loading = FMLLoader.getLoadingModList();
            var owner = loading == null ? null : loading.getModFileById(modId);
            if (owner == null) return false;
            try (var input = Files.newInputStream(owner.getFile().getFilePath())) {
                var digest = MessageDigest.getInstance("SHA-256").digest(input.readAllBytes());
                return expectedHash.equals(HexFormat.of().formatHex(digest));
            }
        } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }
}
