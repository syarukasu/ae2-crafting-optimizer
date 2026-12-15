package com.syaru.ae2craftingoptimizer.compat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Function;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;
import org.spongepowered.asm.service.MixinService;

/**
 * Only the optional mixins use this plugin. The relevant classes in ExtendedAE 1.4.15 and 1.4.17
 * have identical bytecode. Check those classes without defining them, before any mixin is applied.
 * A changed recipe implementation or missing dependency leaves the corresponding feature off.
 */
public final class AcoCompatMixinPlugin implements IMixinConfigPlugin {
    private static final String ROOT = "com/glodblock/github/extendedae/";
    private static final String OVERCLOCK = "moakiee/mixin/MixinCircuitCutterOverclock";
    private static final Map<String, String> OC_CONFIG = Map.of(
            "moakiee/Ae2OcConfig",
            "1CDD29B8097908DA817BDD78321FA822AC2D59759CC3DA95308847182D52429B");
    private static final Map<String, String> LOOKUP = Map.of(
            OVERCLOCK, "48053D23B3EB692F9036855B725104CD14F97A156B7994831F2A39DAF4D01FD9",
            "util/recipe/ContainerRecipeContext",
            "38D96976E1DA23937045474F15EDF81109E66933974E5B6C652629FF1C01160C",
            "util/recipe/RecipeSearchContext",
            "3D75C3599F752FE352A41E24F719C6856CD2BD4C409801C486BE09948B6DE6E8",
            "common/tileentities/TileCircuitCutter$CutterRecipeContext",
            "31D0D2DBB63064D6C5B67CA4682980209CBB927B41A4E7BEB78CB4DB1BE76468",
            "common/tileentities/TileCircuitCutter",
            "C085ED4D5CA1409B65EDA3CC16DA02B3DCE067AA3ABEEC22B23C4619B644FD56");
    private static final Map<String, String> CUTTER = Map.of(
            "common/tileentities/TileCircuitCutter$CutterRecipeContext",
            "31D0D2DBB63064D6C5B67CA4682980209CBB927B41A4E7BEB78CB4DB1BE76468",
            "common/tileentities/TileCircuitCutter",
            "C085ED4D5CA1409B65EDA3CC16DA02B3DCE067AA3ABEEC22B23C4619B644FD56",
            "recipe/CircuitCutterRecipe",
            "2DD99C7FC09C354A83028223D2D5C33623FCF3B9A898216B07168EFB8DA77B49",
            "recipe/util/IngredientStack$Fluid",
            "9818062FBA07AC88EC64C2360F9C6446548C55367DB4DBF864A5701BD603D5F1",
            "recipe/util/IngredientStack$Item",
            "E787E5FAF05CF80992FC1ADB30B79088075EF640FF3F4B101BDC2A13EC09A71A",
            "recipe/util/IngredientStack",
            "971FA5AE3C8D0272F803D806D81782BDDAE5D50BBE91C090622114EEE0F6CA6B");
    private static final Map<String, String> INSCRIBER = Map.of(
            "common/me/InscriberThread$BaseFilter",
            "6755276E203A4442C4529CB6A51E445ADE65B833E938CEB2973EC5D98B60DD17",
            "common/me/InscriberThread",
            "F01A7A950693EBDD73CE49DB81588C6B005095F14504F8F889EA8BE881C4C1F4");
    private static final Map<String, String> NETWORK = Map.of(
            "appeng/me/storage/NetworkStorage",
            "E29819916D3575179B4489A475B528F6701800EED4E8416DAA7E2ED24751858E");
    private static final Map<String, String> COMPOSITE = Map.of(
            "appeng/me/storage/CompositeStorage",
            "8823A1827BD0DFDDB3C7093E15F614864D9838688C842F0EA9279F62984218C9",
            "appeng/me/storage/CompositeStorage$InventoryCache",
            "86AB4FFAFBF012F7C760D7F470E1AB7870FD4B48ACD9875DED3AA9E0AAB46893",
            "appeng/me/storage/MEInventoryHandler",
            "F648E395B82CF9A44B8BD8CE7400944D511086285133E2D1A0BE11113BFBF768",
            "appeng/me/storage/DelegatingMEInventory",
            "30411049999C8A43231D747FDCD975153C7444BC2CEBAA5A6D24FD1AE697B375",
            "appeng/parts/storagebus/StorageBusPart$StorageBusInventory",
            "134E3AD912558334395C7620A1C5C19CF59F6E11A2F6AAEABE433BB606B7DA28",
            "appeng/api/stacks/KeyCounter",
            "258F11FBC64F46612CCAF811EBF207C882CB6D1D8F2D0AFC4A58887289C62D66");
    private static final Map<String, String> GRID_ORDER = Map.of(
            "appeng/hooks/ticking/ServerGridRepo",
            "0C18464280ABFE9A73917B0DB237D9A4EAAB9662DD9463A3D1120CCD3DDDEA68",
            "appeng/hooks/ticking/TickHandler",
            "EE0FAACEE4DF02C9817BEEAFF7B27C1CA4DFD87F0E0AAEEA7573EE060E16B876");
    private static final Map<String, String> DRAWERS = Map.of(
            "com/jaquadro/minecraft/storagedrawers/api/storage/IDrawer",
            "F9C053538F09D4D9951F03A1E570E06C63A5C26C2D181EC68629E8873863A89C",
            "com/jaquadro/minecraft/storagedrawers/api/storage/IDrawerAttributes",
            "B8AAC14B085C912417253EC4FBC18A8AC6E66F8306FACC8745BAE496B9CD8E59",
            "com/jaquadro/minecraft/storagedrawers/api/storage/IDrawerGroup",
            "5A0829ED6D7775B2C9AF2B79D26398EAB708C95C9736519D25A1AB3144D6D371",
            "com/jaquadro/minecraft/storagedrawers/capabilities/DrawerItemHandler",
            "4DF66A9705274A987C00FE7D2126B54E6FE13CF757E332E38A43A079E26C434F",
            "com/jaquadro/minecraft/storagedrawers/capabilities/PlatformDrawerItemHandler",
            "CC2C62172DDC06147C86C9E33C9E023AA1F8B4619B1460F75611DCBB2C532271",
            "appeng/me/storage/ExternalStorageFacade$ItemHandlerFacade",
            "55EA16ED708FAA41B8E53A78E64507DEB062F0859FFA5D6B93E98062F7140F65");
    private static final Map<String, String> ENERGY = Map.of(
            "moakiee/support/EnergyCardRuntime",
            "8F1FDA35F3AD704B6BD998CF58A7430013BD226939048D31DE72C0FE93BF90DC");
    private static final Map<String, String> MULTIBLOCK = Map.of(
            "com/lowdragmc/mbd2/common/trait/item/ItemHandlerList",
            "375416CBC6037B2DCE3DA8455D57F96DAED1BD2430C41AD2D38AAD50315BEC99");
    private boolean extended;
    private boolean overclock;
    private boolean drawers;
    private boolean multi;
    private boolean network;
    private boolean gridOrder;

    @Override
    public void onLoad(String mixinPackage) {
        Path file = Path.of("config", "ae2_crafting_optimizer-compat.properties");
        extended = configured(file, "extendedae");
        overclock = configured(file, "ae2_overclocked");
        drawers = configured(file, "storagedrawers");
        multi = configured(file, "mbd2");
        network = configured(file, "networkExtraction");
        gridOrder = configured(file, "gridOrder");
    }

    public static boolean configured(Path path, String mod) {
        if (Files.notExists(path)) {
            return true;
        }
        Properties options = new Properties();
        try (InputStream input = Files.newInputStream(path)) {
            options.load(input);
            return Boolean.parseBoolean(options.getProperty(mod, "true").trim());
        } catch (IOException | IllegalArgumentException invalid) {
            return false;
        }
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);
        return enabled(simple) && compatible(simple, name -> MixinService.getService().getResourceAsStream(name));
    }

    private boolean enabled(String mixin) {
        return switch (mixin) {
            case "OverclockFilterMixin", "EnergyCardLookupMixin" -> overclock;
            case "DrawerPeekMixin", "DrawerExtractionMixin" -> drawers;
            case "HandlerSlotsMixin" -> multi;
            case "NetworkExtractionMixin" -> network;
            case "GridOrderMixin", "PublicGridListMixin" -> gridOrder;
            case "CompositeStorageViewMixin", "CompositeCacheMixin" ->
                    configured(Path.of("config", "ae2_crafting_optimizer-compat.properties"), "compositeLedger");
            case "CutterLookupMixin" -> extended && overclock;
            default -> extended;
        };
    }

    /** A resource lookup has no dependency on the optional classes or their initialization order. */
    public static boolean compatible(String mixin, Function<String, InputStream> lookup) {
        Map<String, String> known = switch (mixin.substring(mixin.lastIndexOf('.') + 1)) {
            case "CutterInputsMixin" -> CUTTER;
            case "CutterLookupMixin" -> LOOKUP;
            case "OverclockFilterMixin" -> OC_CONFIG;
            case "ExtendedInscriberWorkMixin" -> INSCRIBER;
            case "DrawerPeekMixin", "DrawerExtractionMixin" -> DRAWERS;
            case "HandlerSlotsMixin" -> MULTIBLOCK;
            case "NetworkExtractionMixin" -> NETWORK;
            case "GridOrderMixin", "PublicGridListMixin" -> GRID_ORDER;
            case "CompositeStorageViewMixin", "CompositeCacheMixin" -> COMPOSITE;
            case "EnergyCardLookupMixin" -> ENERGY;
            default -> Map.of();
        };
        for (var entry : known.entrySet()) {
            if (!matches(lookup, entry.getKey(), entry.getValue())) {
                return false;
            }
        }
        return !known.isEmpty();
    }

    private static boolean matches(Function<String, InputStream> lookup, String name, String expected) {
        String resource = name.startsWith("recipe/") || name.startsWith("common/") || name.startsWith("util/")
                ? ROOT + name : name;
        try (InputStream raw = lookup.apply(resource + ".class")) {
            if (raw == null) {
                return false;
            }
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.readAllBytes());
            return expected.equals(HexFormat.of().withUpperCase().formatHex(digest));
        } catch (IOException | NoSuchAlgorithmException | RuntimeException failure) {
            return false;
        }
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public void acceptTargets(Set<String> own, Set<String> other) {
        // The config declares the full target set.
    }

    @Override
    public List<String> getMixins() {
        return List.of();
    }

    @Override
    public void preApply(String name, ClassNode node, String mixin, IMixinInfo info) {
        // No class rewriting in the plugin.
    }

    @Override
    public void postApply(String name, ClassNode node, String mixin, IMixinInfo info) {
        // No class rewriting in the plugin.
    }
}
