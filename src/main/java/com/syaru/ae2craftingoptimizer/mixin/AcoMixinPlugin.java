package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.Ae2UelmCompatibility;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import net.minecraftforge.fml.loading.FMLLoader;
import org.apache.logging.log4j.LogManager;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Prevents ACO's AE2-owned surface Mixins from loading when AE2-UELM owns the
 * same behavior. The plugin has no hard reference to UELM classes.
 */
public final class AcoMixinPlugin implements IMixinConfigPlugin {
    private static final Set<String> PINNED_AE2_MIXINS = Set.of(
            "BasicCellInventoryCountsMixin", "ExternalFluidStorageSimulationMixin",
            "IOBusFilterTypeMetadataMixin", "NativeBusFilterTypesMixin",
            "StackTransferContextFilterTypesMixin", "InterfacePlanStackReuseMixin",
            "StorageServiceWatcherHistoryMixin", "KeyCounterEntryIterationMixin",
            "CraftingCpuHelperEntryIterationMixin", "NativeProcessingPatternCountedMemoMixin",
            "UnorderedCraftingCandidatesMixin", "PatternProviderLazyTargetMixin",
            "PatternProviderInputIterationMixin", "PatternProviderInputTypeSetMixin",
            "ProviderBlockApiLookupMixin", "ProviderBlockEntityAbsenceMixin", "ForgeExternalStrategyCacheAccessor",
            "ProviderLevelChunkLookupMixin", "ProviderFullChunkCacheMixin");

    private static final Set<String> NATIVE_VM_EXCLUDED = Set.of(
            "CraftingCalculationDiagnosticsMixin", "CraftingCalculationCheckedMathMixin",
            "CraftingCalculationMemoLifecycleMixin", "CraftingCpuHelperCalculationMemoMixin",
            "CraftingSimulationIngredientSearchMixin", "KeyCounterCalculationIndexMixin",
            "CraftingPatternTaggedValidationMixin", "CraftingProviderRefreshCoalescingMixin",
            "CraftingServiceCalculationDeduplicationMixin", "CraftingTreeCalculationMemoMixin",
            "CraftingTreeNodeCheckedMathMixin", "CraftingTreeProcessCheckedMathMixin",
            "CraftingSimulationStateCheckedMathMixin", "CraftingCpuLogicExecutionBudgetMixin");

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        String simpleName = simpleMixinName(mixinClassName);
        // Issue #129: 責務台帳にないMixinは通常AE2へ刺さる根拠がないため適用しない。
        if (!MixinFeatureCatalog.contains(simpleName)) {
            return false;
        }
        if (simpleName.equals("ThunderboltSharedInputScanMixin")) {
            return isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && hasPinnedModVersion("thunderbolt", "2.0.0-beta.2")
                    && matchesClass("thunderbolt", "com/moakiee/thunderbolt/core/crafting/batch/SharedBatchInputs.class",
                            "fcbdba55a7efff10f7e100a032683c49af146af7772f173b04c72cd6b6230415")
                    && matchesClass("ae2", "appeng/crafting/pattern/AECraftingPattern.class",
                            "3d2af1d6a691f5c5bd222e45ebcdea8c7f875dac16f5b71e5e1e3c3241904e93")
                    && matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern.class",
                            "95c86cb277a3fd2233b51110af201697f9020e36b59931ea9e8f20c14ba4a794");
        }
        if (simpleName.equals("ExtendedAePlusBigIntegerCellListingMixin")
                && !hasPinnedModVersion("extendedae_plus", "1.5.5")) {
            return false;
        }
        if (simpleName.equals("NativeKeyCounterStockMixin") || simpleName.equals("NativeVariantCounterStockMixin")) {
            return isPinnedAe2() && hasPinnedModVersion("extendedae_plus", "1.5.5") && !isUelmLoadedDuringBootstrap();
        }
        if (PINNED_AE2_MIXINS.contains(simpleName)) {
            if (!isPinnedAe2() || isUelmLoadedDuringBootstrap()) {
                return false;
            }
            if (simpleName.equals("PatternProviderInputIterationMixin")
                    && targetClassName.equals("net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic")) {
                return isSupportedAdvancedAe();
            }
            return switch (simpleName) {
                case "ExternalFluidStorageSimulationMixin" -> isPinnedForge() && hasPinnedModVersion("gtceu", "7.5.3");
                case "ProviderBlockApiLookupMixin", "ProviderBlockEntityAbsenceMixin",
                        "ForgeExternalStrategyCacheAccessor", "ProviderLevelChunkLookupMixin",
                        "ProviderFullChunkCacheMixin" -> isPinnedForge();
                default -> true;
            };
        }
        if (simpleName.equals("AdvancedAeDirectionalTargetCacheMixin")) {
            return targetClassName.equals("net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache")
                    && isSupportedAdvancedAe() && isPinnedAe2() && !isUelmLoadedDuringBootstrap();
        }
        if (targetClassName.equals("net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic")
                && simpleName.equals("AdvancedAeCraftingCpuExecutionMixin")
                && !isSupportedAdvancedAe()) {
            return false;
        }
        if (simpleName.equals("CraftingCpuLogicCountedTransferMixin") && hasMachinesCraftingHandoff()) {
            // This addon owns both extraction calls. Partial continuation would replay callbacks.
            LogManager.getLogger("ACO").info("AE2 Machines owns the standard CPU handoff; ACO counted transfer is inactive.");
            return false;
        }
        // VM owns calculation; ordinary AE2 dispatch keeps its own waves and face rotation.
        if (NATIVE_VM_EXCLUDED.contains(simpleName)
                && FMLLoader.getLoadingModList().getModFileById("ae2vm_aco") != null) {
            return false;
        }
        if (!isUelmLoadedDuringBootstrap()) {
            return true;
        }
        return !Ae2UelmCompatibility.ownsAe2SurfaceMixin(mixinClassName);
    }

    /**
     * Mixinが渡す完全修飾名から、登録名との比較に使う単純名を取り出す。
     * 実行時の値はパッケージ付きになるため、単純名へ正規化しないと競合除外が働かない。
     */
    private static String simpleMixinName(String mixinClassName) {
        int separator = mixinClassName.lastIndexOf('.');
        return separator >= 0 ? mixinClassName.substring(separator + 1) : mixinClassName;
    }

    private static boolean isSupportedAdvancedAe() {
        var loading = FMLLoader.getLoadingModList();
        var modFile = loading == null ? null : loading.getModFileById("advanced_ae");
        if (modFile == null) {
            return false;
        }
        for (var mod : modFile.getMods()) {
            if ("advanced_ae".equals(mod.getModId())) {
                String version = mod.getVersion().toString();
                return version.equals("1.3.5-1.20.1") || version.equals("1.3.6-1.20.1");
            }
        }
        return false;
    }

    private static boolean isPinnedAe2() {
        return hasPinnedModVersion("ae2", "15.4.10");
    }

    private static boolean matchesClass(String modId, String resource, String expected) {
        try {
            var file = FMLLoader.getLoadingModList().getModFileById(modId).getFile();
            try (var bytes = Files.newInputStream(file.findResource(resource))) {
                var checksum = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.readAllBytes()));
                return checksum.equals(expected);
            }
        } catch (IOException | NoSuchAlgorithmException | RuntimeException | LinkageError unavailable) {
            return false;
        }
    }

    private static boolean hasMachinesCraftingHandoff() {
        var loading = FMLLoader.getLoadingModList();
        var machines = loading == null ? null : loading.getModFileById("ae2machines");
        return machines != null && Files.isRegularFile(machines.getFile().findResource(
                "com/syaru/ae2machines/mixin/CraftingCpuHandoffMixin.class"));
    }

    private static boolean hasPinnedModVersion(String modId, String version) {
        try {
            var loading = FMLLoader.getLoadingModList();
            var modFile = loading == null ? null : loading.getModFileById(modId);
            return modFile != null && modFile.getMods().stream()
                    .anyMatch(mod -> modId.equals(mod.getModId()) && version.equals(mod.getVersion().toString()));
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static boolean isPinnedForge() {
        try {
            var version = FMLLoader.versionInfo();
            return version != null && "47.4.18".equals(version.forgeVersion())
                    && "1.20.1".equals(version.mcVersion());
        } catch (RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    private static boolean isUelmLoadedDuringBootstrap() {
        try {
            var modFile = FMLLoader.getLoadingModList().getModFileById("ae2");
            if (modFile == null) {
                return false;
            }
            return modFile.getMods().stream()
                    .filter(mod -> "ae2".equals(mod.getModId()))
                    .map(mod -> mod.getVersion().toString())
                    .anyMatch(Ae2UelmCompatibility::isUelmVersion);
        } catch (RuntimeException | LinkageError ignored) {
            // Unknown bootstrap state must keep ACO's normal behavior intact.
        }
        return false;
    }

    @Override public void onLoad(String mixinPackage) {
    }

    @Override public String getRefMapperConfig() {
        return null;
    }

    @Override public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override public List<String> getMixins() {
        return List.of();
    }

    @Override public void preApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo) {
    }

    @Override public void postApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo) {
    }
}
