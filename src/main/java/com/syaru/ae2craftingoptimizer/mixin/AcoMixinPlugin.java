package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;

import static com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts.matchesClass;

import com.syaru.ae2craftingoptimizer.integration.ApotheosisSocketHashPatch;
import com.syaru.ae2craftingoptimizer.integration.CompoundTagCopyPatch;
import com.syaru.ae2craftingoptimizer.integration.Ae2UelmCompatibility;
import com.syaru.ae2craftingoptimizer.integration.CraftingMaterialFlowOwnership;
import com.syaru.ae2craftingoptimizer.integration.CraftingResultCpuOrderRewrite;
import com.syaru.ae2craftingoptimizer.integration.FactorySessionProviderScanRewrite;
import com.syaru.ae2craftingoptimizer.integration.MekanismFaceSlotsRewrite;
import com.syaru.ae2craftingoptimizer.integration.MekanismNativeSlotDispatchRewrite;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OnlyTargetMarker;
import com.syaru.ae2craftingoptimizer.integration.PatternProviderReceiptRewrite;
import com.syaru.ae2craftingoptimizer.integration.PatternProviderDirectRewrite;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.VerifiedChemicalKey;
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
        if (!MixinFeatureCatalog.contains(simpleName)
                || !OptionalAddonMixinContracts.contractAllows(targetClassName, simpleName)) {
            return false;
        }
        if (simpleName.equals("ThunderboltGtReceiverMixin") || simpleName.equals("ThunderboltGtOriginMixin")) {
            return (Boolean.getBoolean("aco.measure.thunderboltGtBufferBatch")
                    || OrderedExecutionFeatures.advancedCpuOrdinaryFirstRequested()
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                    && isPinnedForge() && isPinnedAe2() && hasAdvancedCpuContract()
                    && !isUelmLoadedDuringBootstrap()
                    && matchesClass("thunderbolt", "com/moakiee/thunderbolt/api/crafting/batch/IBatchCraftingProvider.class",
                            "bef5040bd5f7358f897df3b9a3592911ef24c6a5f675461de04b6062757169ce")
                    && matchesClass("thunderbolt", "com/moakiee/thunderbolt/core/crafting/batch/BatchExecutor.class",
                            "37b76954841d8cd67aac647d0d35273e56d425609b136c8628ec846933cd0974")
                    && matchesClass("thunderbolt", "com/moakiee/thunderbolt/mixin/compat/advancedae/AdvCraftingCpuLogicBatchMixin.class",
                            "369abac808a800209fc126896db6220c1ae9ae061b294ac4827b8634fd1c3579");
        }
        if ((simpleName.equals("ProcessingInputLookupMixin") || simpleName.equals("ExtendedAePlusInfinityStockOwnerMixin")
                    || simpleName.equals("NativeKeyCounterStockMixin") || simpleName.equals("PatternProviderLogicIntentCaptureMixin"))
                && (Boolean.getBoolean("aco.measure.nativeChemicalMaterial")
                    || Boolean.getBoolean("aco.measure.ownedCraftingFlow") || Boolean.getBoolean("aco.measure.infinityBusDelta")
                    || Boolean.getBoolean("aco.measure.infinitySourceRows")
                    || Boolean.getBoolean("aco.measure.compiledProcessingExecution")
                    || Boolean.getBoolean("aco.measure.ownerCraftingReceipt")
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested()
                    || Boolean.getBoolean("aco.measure.nativeChemicalStockMerge"))
                && isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                && matchesClass("mekanism", "mekanism/api/chemical/Chemical.class",
                        "f6e51871404756f124d887a3b418206cf5fb8ef224999781f3d18300a6c4cb06")
                && matchesClass("mekanism", "mekanism/api/chemical/ChemicalStack.class",
                        "7308dfbb9c14f90c0120de6d41f72cff10d0697128e99404a76aa5c34c05c03d")
                && matchesClass("appmek", "me/ramidzkh/mekae2/ae2/MekanismKey.class",
                        "3889d044b7aad373cb28b1698dabae5e663a9c76daf4dc71f2aef8c15a6a8e24")) {
            VerifiedChemicalKey.enablePinnedVersion();
        }
        if (simpleName.equals("HashedItemInvoker") || simpleName.equals("OrderedRecipeIndexOwnerMarker")
                || simpleName.equals("OrderedRecipeCacheMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && isPinnedAe2() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("mekanism", "mekanism/common/lib/inventory/HashedItem.class",
                            "2f375d346f36a4655ce844f63e7b6b01ba61d849b8ccd796be445714e152112f")
                    && matchesClass("mekanism", "mekanism/common/recipe/lookup/cache/type/ItemInputCache.class",
                            "7b2dd3a9c80d8290c1fe63956ade0c0bbbbc45e91f41ba9c58ccb04570d3d3c8")
                    && matchesClass("mekanism", "mekanism/common/recipe/lookup/cache/type/NBTSensitiveInputCache.class",
                            "fec9d4e27206ff8970316137cefba0e559735eeae479f300efdce31a3799ab28");
        }
        if (simpleName.equals("FactoryRegularMaterialWriteMixin") || simpleName.equals("FactorySingleMaterialMixin")
                || simpleName.equals("FactorySingleRecipeMixin")) {
            return shouldApplyMixin(targetClassName, "OrderedRecipeCacheMixin")
                    && matchesClass("mekanism", "mekanism/common/recipe/lookup/cache/type/BaseInputCache.class",
                            "5a46468da6cb6fd7237d5b2dd25064e10b9cca5ce1cb2db05681440c54966870")
                    && matchesClass("mekanism", "mekanism/common/recipe/lookup/cache/AbstractInputRecipeCache.class",
                            "62b36d394b21077ccbf0e4dd6f23d1ff48cb5e7438fe3b5f79606b3509e7c2d9")
                    && matchesClass("mekanism", "mekanism/common/recipe/lookup/cache/SingleInputRecipeCache.class",
                            "16384f2cf4502e3f8f0a0de219a2711f9092501b777f7535b0fd16392629724b")
                    && matchesClass("mekanism", "mekanism/common/recipe/lookup/cache/InputRecipeCache$SingleItem.class",
                            "9da71d56d59cc412b810afe5f56f17631cbe0cf4596ce67d0fb74826a961d4cf");
        }
        if (simpleName.equals("FactoryItemChemicalRecipeMixin")) {
            return shouldApplyMixin(targetClassName, "FactorySingleRecipeMixin")
                    && com.syaru.ae2craftingoptimizer.integration.FactoryMaterialOwners.hasItemChemicalOwners();
        }
        if (simpleName.equals("OrderedMekTransmissionMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && isPinnedAe2() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("mekanism", "mekanism/common/capabilities/CapabilityCache.class",
                            "a0ec206e5b64b5b89bee7400e2322f1708d0d217ec1600dcde02779413f08776")
                    && matchesClass("mekanism", "mekanism/common/tile/component/TileComponentConfig.class",
                            "af6192b8f345e32303ced3752052fd0be1a336506238e152dd451151a948e898");
        }
        if (simpleName.equals("OrderedBalmWitnessMixin") || simpleName.equals("OrderedModernDispatchMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && isPinnedAe2() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("balm", "net/blay09/mods/balm/forge/capability/ForgeBalmCapabilities$BlockEntityCapabilityProvider.class",
                            "54a31d847eacdddc16821001bf410c6f92ef64a028cd6230bfc3b185b5f601e0")
                    && matchesClass("balm", "net/blay09/mods/balm/api/capability/CapabilityType.class",
                            "e1e4ed5717e7e49518856fea8276d45eaef31103ccafe52b0d92784296e4613d")
                    && matchesClass("modernfix", "org/embeddedt/modernfix/forge/capability/CapabilityProviderDispatcherGenerator.class",
                            "d38841457bf134f0799463f06470ee573753426c3a9fa8e020e613424f39e273")
                    && matchesClass("modernfix", "org/embeddedt/modernfix/common/mixin/perf/faster_capabilities/CapabilityDispatcherMixin.class",
                            "d21d83d0e9695d59b0937fa8056731293e963bd3d6f6578f56fd8fc2a1f3fd52");
        }
        if (simpleName.equals("CrazyCraftingResultCpuOrderMixin")) {
            return (Boolean.getBoolean("aco.measure.craftingResultCpuOrder")
                    || Boolean.getBoolean("aco.measure.ownedCraftingFlow")
                    || OrderedExecutionFeatures.advancedCpuCountedWavesRequested())
                    && isPinnedForge() && isPinnedAe2()
                    && !isUelmLoadedDuringBootstrap()
                    && matchesClass("crazyae2addons",
                            "net/oktawia/crazyae2addons/mixins/compat/MixinAdvancedAECraftingServiceCompat.class",
                            "b5a253429c87b5533c189ff05ed030ae50b4948590811ab7baf19542d0cdf3f4")
                    && matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/cluster/AdvCraftingCPUCluster.class",
                            "a7a0d700ac11fc08a576a0c8e5ad0caa7a7d2f786c4f47e091258c1e3fd07787");
        }
        if (simpleName.equals("GtCapabilityTraitsMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("gtceu", "com/gregtechceu/gtceu/api/machine/MetaMachine.class",
                            "d2849fb247b95c8b1b28151671c4ec9bff3e905156f31918e438d38ef6873ab6");
        }
        if (simpleName.equals("ProviderTransferTraceMixin")) {
            return Boolean.getBoolean("aco.measure.providerTransferTrace") && isPinnedAe2() && isPinnedForge()
                    && !isUelmLoadedDuringBootstrap();
        }
        if (simpleName.startsWith("DirectPush")) {
            if (!OrderedExecutionFeatures.boundProviderRequested() || !isPinnedAe2() || !isPinnedForge()
                    || isUelmLoadedDuringBootstrap()) return false;
            if (simpleName.equals("DirectPushProviderBackoffMixin") || simpleName.equals("DirectPushProviderTickerMixin")) {
                String provider = "appeng.helpers.patternprovider.PatternProviderLogic";
                String ticker = provider + "$Ticker";
                String expectedTarget = simpleName.equals("DirectPushProviderTickerMixin") ? ticker : provider;
                return !OrderedExecutionFeatures.boundProviderSharesExecution() && targetClassName.equals(expectedTarget)
                        && Boolean.parseBoolean(System.getProperty("aco.measure.mekanismFaceBackoff", "true"))
                        && matchesClass("ae2", provider.replace('.', '/') + ".class",
                            "77132116b776d1ac237759986878758f5083d6ddfaec6cd163b71c7886c3fff6")
                        && matchesClass("ae2", ticker.replace('.', '/') + ".class",
                            "107f3cd8f54603764e1545bbc866f3a4d1fccf6e6eed1f09ff21dddc9d861d1f");
            }
            if (simpleName.equals("DirectPushChunkGenerationMixin")) return true;
            if (simpleName.equals("DirectPushForgeLookupMixin")) return switch (targetClassName) {
                case "net.minecraftforge.common.capabilities.CapabilityProvider" -> matchesClass("forge",
                        targetClassName.replace('.', '/') + ".class", "91d7ff7fd801cbbd2f2db9da73b522660a9f449aca0a5c6ff7b90155116d483b");
                case "net.minecraftforge.common.capabilities.CapabilityDispatcher" -> matchesClass("forge",
                        targetClassName.replace('.', '/') + ".class", "a846d830c797746a864a9c34093612b0e9f76d2902a2fde705115fda0b9e46ad");
                case "appeng.init.InitCapabilities$1" -> matchesClass("ae2", "appeng/init/InitCapabilities$1.class",
                        "8a6ec9c9711121d335d94ebebcc26661006e697daef49b6e875673b60328476a");
                case "net.fabricmc.fabric.impl.transfer.compat.TransferApiForgeCompat$1" -> matchesClass("fabric_transfer_api_v1",
                        "net/fabricmc/fabric/impl/transfer/compat/TransferApiForgeCompat$1.class",
                        "6e08f14df043115541b06fa27f516c2017a989fe9f2dff4f713a052ffb9a37da");
                case "com.gregtechceu.gtceu.api.capability.compat.EUToFEProvider" -> matchesClass("gtceu",
                        targetClassName.replace('.', '/') + ".class", "7fe83cfbe0a2acb890280af588250f30a736face1eb0db90e5d7369199a023f4");
                case "com.glodblock.github.appflux.AppFlux$1" -> matchesClass("appflux",
                        targetClassName.replace('.', '/') + ".class", "6d24759b01d6a35fbf6b180d4cf29ee722fd5c0e1d1f82892e20cbfaa9f9d79a");
                case "me.ramidzkh.mekae2.AppliedMekanistics$1" -> matchesClass("appmek",
                        targetClassName.replace('.', '/') + ".class", "c3f93b751643ae447329b1c469e5fba33e35129d0c8e39453cc696a1e89f7c71");
                case "org.cyclops.integratedmekanism.capability.recipehandler.MekanismCapabilityLoader$3$1" ->
                        matchesClass("integratedmekanism", targetClassName.replace('.', '/') + ".class",
                                "f1df1131c30c4b0fe738227a2f102cb474f01666255280450b9f6a8e5dc35f9c");
                case "com.moakiee.thunderbolt.core.eject.EjectEndpointIndex" -> true;
                default -> false;
            };
            if (simpleName.equals("DirectPushGtLookupMixin")) return switch (targetClassName) {
                case "com.gregtechceu.gtceu.api.blockentity.MetaMachineBlockEntity" -> matchesClass("gtceu",
                        targetClassName.replace('.', '/') + ".class", "c064409d7d2c12da965155b652e5388ca15bc45bcd1a90e4c77697b88e1be9cc");
                case "com.gregtechceu.gtceu.api.machine.trait.NotifiableItemStackHandler" -> matchesClass("gtceu",
                        targetClassName.replace('.', '/') + ".class", "76a00f847d5b9bf59216aa24bedec791cdd104e4a0c1776fb3cae9f1b4554446");
                default -> false;
            };
            if (simpleName.equals("DirectPushAirMachineLookupMixin")) return matchesClass("ae2",
                    "appeng/api/implementations/blockentities/ICraftingMachine.class",
                    "145343d8cb604eb8c3faad0aca4feec28ea8a6059970aea357f7554aa6f7cab5");
            if (simpleName.equals("DirectPushExtendedInterfaceLookupMixin")) return switch (targetClassName) {
                case "com.glodblock.github.extendedae.common.parts.PartExInterface" -> matchesClass("expatternprovider",
                        targetClassName.replace('.', '/') + ".class", "0add6a96124c01c426afb52c4067fa07bdc2b16fcc2a00ddb155f364b7aaa83e");
                case "com.glodblock.github.extendedae.common.parts.PartOversizeInterface" -> matchesClass("expatternprovider",
                        targetClassName.replace('.', '/') + ".class", "a75efb418e4c79e5316fc9e66ac20790edfcc10693830ea3a34d9385c8436e29");
                default -> false;
            };
            if (simpleName.equals("DirectPushInterfaceLookupMixin")) return switch (targetClassName) {
                case "appeng.blockentity.misc.InterfaceBlockEntity" -> matchesClass("ae2", targetClassName.replace('.', '/') + ".class",
                        "44a0d265b0ac3ac4a2c5901072b8aa8975350e9c6d3a955b3512df214c82a4f1");
                case "appeng.blockentity.networking.CableBusBlockEntity" -> matchesClass("ae2", targetClassName.replace('.', '/') + ".class",
                        "1d337aa870ca3cb2d0d7835654cd72753e36a88b46892cee88bf3da9958c38f2");
                case "appeng.helpers.InterfaceLogic" -> matchesClass("ae2", targetClassName.replace('.', '/') + ".class",
                        "41033ac70cdf2c5f1f263293ec17d2adb00577215ee7696dbc22d610c1fbdbc6");
                case "appeng.parts.misc.InterfacePart" -> matchesClass("ae2", targetClassName.replace('.', '/') + ".class",
                        "42c5b24a2516c498d842cdf8ec069b1586140f0f8c752dfb7c38c080a807a667");
                default -> false;
            };
            if (simpleName.equals("DirectPushStorageFactoriesMixin")) return matchesClass("ae2",
                    "appeng/parts/automation/StackWorldBehaviors.class",
                    "78333cce98b932c9fd2113df3fe7a8510e0ed0573f86ff5ea151f69bd426c01e");
            return switch (targetClassName) {
                case "appeng.helpers.patternprovider.PatternProviderLogic" ->
                    matchesClass("ae2", "appeng/helpers/patternprovider/PatternProviderLogic.class",
                            "77132116b776d1ac237759986878758f5083d6ddfaec6cd163b71c7886c3fff6");
                case "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic" ->
                    matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogic.class",
                            "7b15bd2f31481cc10e2ac70ba72a62130dda38b5d2d38d2defae8f53493c5946");
                default -> false;
            };
        }
        if (simpleName.equals("PatternProviderEmptyLaneExitMixin")) {
            return Boolean.getBoolean("aco.measure.providerEmptyLaneExit")
                    && com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("ae2", "appeng/helpers/patternprovider/PatternProviderTargetCache.class",
                            "a74e9c4e6888aac85dfb297caf746f4ca2cc70264d194c5b7dd559b633cee6b6");
        }
        if (simpleName.equals("AdvancedAeProviderTransferHandoffMixin")) {
            return shouldApplyMixin("appeng.helpers.patternprovider.PatternProviderLogic", "ProviderTransferTraceMixin")
                    && hasAdvancedCpuContract()
                    && matchesClass("ae2machines", "com/syaru/ae2machines/mixin/AdvancedCpuHandoffMixin.class",
                            "af83b14b8a72d1512b725c6d2f14a82d01a5363fc19f4bb603ac8b4beee82887");
        }
        if (simpleName.startsWith("LevelEmitterTrace")) {
            return Boolean.getBoolean("aco.measure.levelEmitterTrace")
                    && isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("ae2", "appeng/me/service/StorageService.class",
                            "b45c1a905dc209ce7b786555f6b22397e746fd0957f364cb7598460a0461a3a7")
                    && matchesClass("ae2", "appeng/parts/AEBasePart.class",
                            "af51b8fbacf89279113b110a19e2cba9a842aa97490e264881c617adcf450e4a")
                    && matchesClass("ae2", "appeng/parts/automation/StorageLevelEmitterPart$1.class",
                            "3490ea4627b07c4f6fe1aa90361e08658162c6f6e2d9c817acc0ba5559ec9e3f")
                    && matchesClass("ae2", "appeng/util/Platform.class",
                            "f768af3642aad2c2559c5fd812c8ce5926c94822a4300967a0d439264d6cac6e")
                    && matchesClass("ae2", "appeng/util/BlockUpdate.class",
                            "e063710613a28519575b2c9eb78b7b86a2875c2581a69223fecba0fc7b25c093");
        }
        if (simpleName.equals("AdvancedAeCraftingOutputTraceMixin")) {
            return Boolean.getBoolean("aco.measure.craftingOutputTrace") && isPinnedForge()
                    && isPinnedAe2()
                    && matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/logic/AdvCraftingCPULogic.class",
                            "e6b7bb60ebef133ada86b5bcd40c68c2e4a505c8fe5d8631d9c734191c149b19");
        }
        if (simpleName.equals("StorageServiceLevelEmitterContinuationMixin")) {
            return (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested()
                    || Boolean.getBoolean("aco.measure.levelEmitterWatcherContinuation")
                        && Boolean.getBoolean("aco.measure.publishedDeltaRefresh"))
                    && shouldApplyMixin(targetClassName, "StorageServiceWatcherHistoryMixin")
                    && shouldApplyMixin(targetClassName, "StorageServiceCraftingPlanGenerationMixin")
                    && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("ae2", "appeng/me/service/StorageService.class",
                            "b45c1a905dc209ce7b786555f6b22397e746fd0957f364cb7598460a0461a3a7")
                    && matchesClass("ae2", "appeng/api/stacks/KeyCounter.class",
                            "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66")
                    && matchesClass("ae2", "appeng/api/stacks/VariantCounter.class",
                            "b4284a2f46dd3f88ca2ed97ef6da1ccd14562c014aea3188733ddfa80ad99dbe");
        }
        if (simpleName.equals("ApotheosisSocketHashMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && matchesClass("apotheosis",
                            "dev/shadowsoffire/apotheosis/adventure/socket/SocketHelper.class",
                            "85e1aad82512073e0e2577222b6ba1368c6b8cf414c10dbdbf4c838e54fa938e");
        }
        if (simpleName.equals("PassiveSkillTreeSocketClassificationMixin")
                || simpleName.equals("PassiveSkillTreeSocketTagSnapshotMixin")) {
            return (Boolean.getBoolean("aco.experimental.pstSocketClassification")
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                    && isPinnedPassiveSkillTree();
        }
        if (simpleName.equals("PassiveSkillTreeDurabilityReductionMixin")
                || simpleName.equals("PassiveSkillTreeDurabilityBonusMixin")) {
            return Boolean.getBoolean("aco.measure.pstDurabilityReduction") && isPinnedForge()
                    && matchesClass("skilltree", "daripher/skilltree/mixin/minecraft/ItemStackMixin.class",
                            "0ae6bba2660cc41c0c399a457210fc4e8704b3f3e5bec1d21914253d64f1507b")
                    && matchesClass("skilltree", "daripher/skilltree/item/ItemHelper.class",
                            "b3cf275022a32096b95cf2d747c0dfb99da8a1380a492e9cf196d99052b9f5fb")
                    && matchesClass("skilltree", "daripher/skilltree/skill/bonus/item/ItemDurabilityBonus.class",
                            "aa4780c5d9c90de414970a5178f8af62a916b7d311862dd9d30feec8a6aaba05");
        }
        if (simpleName.equals("MekanismRegistrationCacheMixin") || simpleName.equals("MekanismRegisteredTileRouteMixin")) {
            return (Boolean.getBoolean("aco.measure.mekanismRegisteredRoute")
                    || OrderedExecutionFeatures.boundProviderRequested()
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                    && isPinnedForge()
                    && matchesClass("mekanism", "mekanism/common/capabilities/CapabilityCache.class",
                            "a0ec206e5b64b5b89bee7400e2322f1708d0d217ec1600dcde02779413f08776")
                    && matchesClass("mekanism", "mekanism/common/tile/base/CapabilityTileEntity.class",
                            "03dacce64e76aca1b761c963674da8f163185a62046fd0b770d274f0fcd45fd7");
        }
        if (simpleName.equals("MekanismConfigSlotTableMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge()
                    && matchesClass("mekanism", "mekanism/common/tile/component/config/ConfigInfo.class",
                            "a886f9571777569aa97820a50a9fbbbe3a953d20d7f267275ded6ddda57e96bc");
        }
        if (simpleName.equals("MekanismRecipeBucketSearchMixin")) {
            return Boolean.getBoolean("aco.measure.mekanismRecipeBucketSearch") && isPinnedForge()
                    && matchesClass("mekanism", "mekanism/common/recipe/lookup/cache/type/BaseInputCache.class",
                            "5a46468da6cb6fd7237d5b2dd25064e10b9cca5ce1cb2db05681440c54966870");
        }
        if (simpleName.equals("MekanismFaceSlotsMixin")) {
            return Boolean.getBoolean("aco.measure.mekanismFaceSlots") && isPinnedForge()
                    && matchesClass("mekanism", "mekanism/common/capabilities/holder/ConfigHolder.class",
                            "c99e5544b2b86342e9f35322006f0f422b5fd170b7baea636840226c03ce4942");
        }
        if (simpleName.equals("AppliedFluxProviderLookupMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && isPinnedAe2() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("appflux", "com/glodblock/github/appflux/common/me/strategy/FEExternalStorageStrategy.class",
                            "22cb78ab294409d4cab0c09c2fa1b59af6059b631d7dd78b5eda0800f3aad8d2")
                    && matchesClass("ae2", "appeng/util/BlockApiCache.class",
                            "1214b1edc4e57816c0dcd16bc7bc31fdc55f712ee4806fd28d70356d127f7e8b");
        }
        if (simpleName.equals("AppMekProviderLookupMixin")) {
            return (Boolean.getBoolean("aco.measure.appMekProviderLookup")
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                    && isPinnedForge() && isPinnedAe2()
                    && matchesClass("appmek", "me/ramidzkh/mekae2/ae2/stack/MekanismExternalStorageStrategy.class",
                            "507c16e924f7062fce1cf5085acb4c71451944d450d0dadd1434187c5948a7d8")
                    && matchesClass("ae2", "appeng/util/BlockApiCache.class",
                            "1214b1edc4e57816c0dcd16bc7bc31fdc55f712ee4806fd28d70356d127f7e8b");
        }
        if (simpleName.equals("NativeCraftingProviderIndexMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.ProviderRouteOwnership.requested()
                    && !isUelmLoadedDuringBootstrap() && providerResourcesMatch();
        }
        if (simpleName.equals("MekanismDirectProviderMixin")) {
            return useMekanismDirectIngress() && isPinnedAe2() && !isUelmLoadedDuringBootstrap()
                    && OptionalAddonMixinContracts.receiptClassesMatch()
                    && (targetClassName.equals("appeng.helpers.patternprovider.PatternProviderLogic")
                        || matchesClass("advanced_ae", targetClassName.replace('.', '/') + ".class",
                                "7b15bd2f31481cc10e2ac70ba72a62130dda38b5d2d38d2defae8f53493c5946"));
        }
        if (simpleName.equals("OrderedFluidTransferMixin")) {
            return (OrderedExecutionFeatures.boundProviderRequested()
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                    && isPinnedForge()
                    && com.syaru.ae2craftingoptimizer.mekanism.OrderedFluidTransfer.proxyClassMatches(targetClassName);
        }
        if (simpleName.equals("MekanismFluidInputPermissionMixin") || simpleName.equals("MekanismFluidTankReadMixin")) {
            String hash = simpleName.equals("MekanismFluidTankReadMixin")
                    ? "08b9e5bc55f26f1685c684e37715552f3e13c6fef882266e123c2234da9544c0"
                    : "efb58c9e5be82fe1885b2a63a326ff1771d6c98fc246ec273d68538ff7444bf9";
            return OrderedExecutionFeatures.boundProviderRequested() && isPinnedForge()
                    && matchesClass("mekanism", targetClassName.replace('.', '/') + ".class", hash);
        }
        if (simpleName.equals("OrderedChemicalTransferMixin")) {
            return (OrderedExecutionFeatures.boundProviderRequested()
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                    && isPinnedForge()
                    && com.syaru.ae2craftingoptimizer.mekanism.OrderedChemicalTransfer.proxyClassMatches(targetClassName);
        }
        if (simpleName.equals("MekanismChemicalAdmissionPermissionMixin") || simpleName.equals("MekanismChemicalTankPreviewMixin")) {
            return OrderedExecutionFeatures.boundProviderRequested() && isPinnedForge()
                    && com.syaru.ae2craftingoptimizer.mekanism.MekanismChemicalAdmission.canInstall(targetClassName);
        }
        if (simpleName.equals("MekanismNativeSlotFactoryMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && useMekanismNativeSlotDispatch()
                    && com.syaru.ae2craftingoptimizer.mekanism.MekanismFactoryFacingOwnership.factoryClassMatches(targetClassName);
        }
        if (simpleName.equals("MekanismNativeSlotAdmissionMixin")) {
            return useMekanismNativeSlotDispatch() && !useMekanismDirectIngress()
                    && (OrderedExecutionFeatures.boundProviderRequested()
                        || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                    && matchesClass("mekanism", "mekanism/common/inventory/slot/BasicInventorySlot.class",
                            "dd99378675582f46a17ee4cff5b756be4697d5b398cf92f0a208d692b05a8dff");
        }
        if (simpleName.startsWith("MekanismNativeSlot")) return useMekanismNativeSlotDispatch();
        if (simpleName.startsWith("Receipt")) {
            if (simpleName.equals("ReceiptTargetMixin") && targetClassName.equals(
                    "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache$1")) {
                return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                        && isPinnedAe2() && !isUelmLoadedDuringBootstrap()
                        && matchesClass("advanced_ae", targetClassName.replace('.', '/') + ".class",
                                "d29849e7e82e04ea93ed356a59bd872a98d9b51aad91193a17ac44032e505a2e");
            }
            if (simpleName.equals("ReceiptTargetMixin")
                    && com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()) {
                // Used as a passive AE2 target/source marker for mixed admission independently of direct ingress.
                return isPinnedAe2() && !isUelmLoadedDuringBootstrap()
                        && matchesClass("ae2", "appeng/helpers/patternprovider/PatternProviderTargetCache$1.class",
                            "a6035bbf68b220cb585fa243026155aeaee005b9641ea0a98951f0dbfe37bf17");
            }
            if ((simpleName.equals("ReceiptCompositeMixin") || simpleName.equals("ReceiptItemFacadeMixin"))
                    && com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()) {
                return isPinnedAe2() && !isUelmLoadedDuringBootstrap() && OptionalAddonMixinContracts.receiptClassesMatch();
            }
            boolean legacy = Boolean.getBoolean("aco.measure.mekanismPatternReceipt")
                    || Boolean.getBoolean("aco.measure.ownedCraftingFlow");
            if (simpleName.equals("ReceiptProviderMixin") && !legacy) return false;
            return (legacy || useMekanismDirectIngress())
                    && useMekanismNativeSlotDispatch()
                    && isPinnedAe2() && !isUelmLoadedDuringBootstrap() && OptionalAddonMixinContracts.receiptClassesMatch();
        }
        if (simpleName.equals("SparseProviderInputCopyMixin") || simpleName.equals("SparseProviderRecordCopyMixin")) {
            boolean payloadProgram = simpleName.equals("SparseProviderInputCopyMixin")
                    && (Boolean.getBoolean("aco.measure.providerPayloadProgram")
                        || Boolean.getBoolean("aco.measure.nativeCraftingProviderIndex")
                        || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested());
            if (payloadProgram) {
                var loading = FMLLoader.getLoadingModList();
                if (loading == null || loading.getModFileById("extendedae_plus") != null
                        && !matchesClass("extendedae_plus", "com/extendedae_plus/mixin/ae2/AEProcessingPatternMixin.class",
                                "56a24b0836436dad809037d549a41b90bfee9f73d384b394d5b8042249dc8d11")) return false;
            }
            return (Boolean.getBoolean("aco.measure.sparseProviderInputCopy")
                    || payloadProgram)
                    && isPinnedAe2() && isPinnedForge()
                    && !isUelmLoadedDuringBootstrap()
                    && matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern.class",
                            "95c86cb277a3fd2233b51110af201697f9020e36b59931ea9e8f20c14ba4a794")
                    && matchesClass("ae2", "appeng/api/stacks/KeyCounter.class",
                            "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66")
                    && matchesClass("ae2", "appeng/api/stacks/VariantCounter$UnorderedVariantMap.class",
                            "ba9f9da3e2a8f66295f67cc525544a98145526d2937a97d7aaeadbb712d3866e")
                    && matchesClass("ae2", "appeng/api/stacks/AEKey2LongMap$OpenHashMap.class",
                            "84f4990858340b8bb4e93ad656e075cbf09e23b7a853c7effd07187078c0644a");
        }
        if (simpleName.equals("ProcessingInputLookupMixin")) {
            return (Boolean.getBoolean("aco.measure.directProcessingInputLookup") || Boolean.getBoolean("aco.measure.ownedCraftingFlow")
                    || Boolean.getBoolean("aco.measure.compiledProcessingExecution")
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                    && isPinnedAe2() && isPinnedForge()
                    && !isUelmLoadedDuringBootstrap()
                    && matchesClass("ae2", "appeng/api/stacks/AEKey.class",
                            "d92a48b5d62fc5edf3fba3593e32bb86b8a653aa5d404375d622518e5de727f6")
                    && matchesClass("ae2", "appeng/api/stacks/AEItemKey.class",
                            "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1")
                    && matchesClass("ae2", "appeng/api/stacks/AEFluidKey.class",
                            "6e95b71a6758f0bd7af54f7623611f66b554bbba2b464352f35fed256d67613b")
                    && matchesClass("ae2", "appeng/api/stacks/KeyCounter.class",
                            "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66")
                    && matchesClass("ae2", "appeng/api/stacks/VariantCounter$UnorderedVariantMap.class",
                            "ba9f9da3e2a8f66295f67cc525544a98145526d2937a97d7aaeadbb712d3866e")
                    && matchesClass("ae2", "appeng/api/stacks/AEKey2LongMap$OpenHashMap.class",
                            "84f4990858340b8bb4e93ad656e075cbf09e23b7a853c7effd07187078c0644a")
                    && matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern$Input.class",
                            "f56ae4827a6aadc7edc4241ce4ea8f1a18b96f61199465f992fdc9d52a461b11")
                    && matchesClass("ae2", "appeng/crafting/inv/ListCraftingInventory.class",
                            "2865a5653331f4e3fbb4e04f73dec6d7a0e69ceee15a3bff7cc926ba6043cfb1");
        }
        if (simpleName.equals("NativeCraftingSlotExtractionMixin")) {
            if (OrderedExecutionFeatures.advancedCpuCountedWavesRequested()
                    && isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap() && slotResourcesMatch()) {
                CraftingMaterialFlowOwnership.registerOrderedItemSlot();
                CraftingMaterialFlowOwnership.registerAdvancedPattern(matchesClass("advanced_ae",
                        "net/pedroksl/advanced_ae/common/patterns/AdvProcessingPattern.class",
                        "effd4b7d0d07cf51d9260fdb4593c933f5a1d48bc62457023d5e3503afec92d6"));
                CraftingMaterialFlowOwnership.registerCrazyTracker(matchesClass("crazyae2addons",
                        CraftingMaterialFlowOwnership.CRAZY_TRACKER.replace('.', '/') + ".class",
                        "edabb8576d27c72857cec025aa50a703a3f03c38c1fa37877bf48e2674883d0e"));
                return true;
            }
            return Boolean.getBoolean("aco.measure.nativeSlotExtraction")
                    && Boolean.getBoolean("aco.measure.compiledProcessingExecution")
                    && shouldApplyMixin(targetClassName, "CraftingCpuInputReadinessMixin");
        }
        if (simpleName.equals("CraftingCpuInputReadinessMixin")
                || simpleName.equals("CraftingReadinessInventoryMixin")
                || simpleName.equals("AdvancedAeInputReadinessMixin")) {
            boolean material = simpleName.equals("CraftingCpuInputReadinessMixin")
                    && (Boolean.getBoolean("aco.measure.nativeCpuMaterialFlow") || Boolean.getBoolean("aco.measure.ownedCraftingFlow")
                        || Boolean.getBoolean("aco.measure.compiledProcessingExecution")
                        || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested());
            boolean readiness = (Boolean.getBoolean("aco.measure.advancedCraftingReadiness")
                    || Boolean.getBoolean("aco.measure.ownedCraftingFlow")
                    || OrderedExecutionFeatures.advancedCpuOrdinaryFirstRequested()
                    || OrderedExecutionFeatures.advancedCpuCountedWavesRequested())
                    && matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/logic/AdvCraftingCPULogic.class",
                            "e6b7bb60ebef133ada86b5bcd40c68c2e4a505c8fe5d8631d9c734191c149b19");
            boolean verified = (material || readiness) && isPinnedAe2() && isPinnedForge()
                    && !isUelmLoadedDuringBootstrap()
                    && matchesClass("ae2", "appeng/crafting/execution/CraftingCpuHelper.class",
                            "8ccaa48e2303abbe23ee25067ba9d44f7044e21af81775e8b21d30922a3eda73")
                    && matchesClass("ae2", "appeng/crafting/inv/ListCraftingInventory.class",
                            "2865a5653331f4e3fbb4e04f73dec6d7a0e69ceee15a3bff7cc926ba6043cfb1")
                    && matchesClass("ae2", "appeng/api/stacks/KeyCounter.class",
                            "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66")
                    && matchesClass("ae2", "appeng/crafting/pattern/AECraftingPattern.class",
                            "3d2af1d6a691f5c5bd222e45ebcdea8c7f875dac16f5b71e5e1e3c3241904e93")
                    && matchesClass("ae2", "appeng/crafting/pattern/AECraftingPattern$Input.class",
                            "a626d9a566170bab021c97cb838db7993b6efbed4da7cd58ce26e059aa9f1dce")
                    && matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern.class",
                            "95c86cb277a3fd2233b51110af201697f9020e36b59931ea9e8f20c14ba4a794")
                    && matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern$Input.class",
                            "f56ae4827a6aadc7edc4241ce4ea8f1a18b96f61199465f992fdc9d52a461b11");
            if (material && verified) {
                CraftingMaterialFlowOwnership.registerAdvancedPattern(
                        matchesClass("advanced_ae",
                                "net/pedroksl/advanced_ae/common/patterns/AdvProcessingPattern.class",
                                "effd4b7d0d07cf51d9260fdb4593c933f5a1d48bc62457023d5e3503afec92d6"));
                // The pinned CrazyAE tracker observes tryExtractInitialItems, outside this slice.
                CraftingMaterialFlowOwnership.registerCrazyTracker(matchesClass("crazyae2addons",
                        CraftingMaterialFlowOwnership.CRAZY_TRACKER.replace('.', '/') + ".class",
                        "edabb8576d27c72857cec025aa50a703a3f03c38c1fa37877bf48e2674883d0e"));
            }
            return verified;
        }
        if (simpleName.equals("ThunderboltSharedInputScanMixin")) {
            return isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("thunderbolt", "com/moakiee/thunderbolt/core/crafting/batch/SharedBatchInputs.class",
                            "fcbdba55a7efff10f7e100a032683c49af146af7772f173b04c72cd6b6230415")
                    && matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern$Input.class",
                            "f56ae4827a6aadc7edc4241ce4ea8f1a18b96f61199465f992fdc9d52a461b11")
                    && matchesClass("ae2", "appeng/api/stacks/AEItemKey.class",
                            "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1")
                    && matchesClass("ae2", "appeng/api/stacks/AEFluidKey.class",
                            "6e95b71a6758f0bd7af54f7623611f66b554bbba2b464352f35fed256d67613b")
                    && matchesClass("ae2", "appeng/crafting/pattern/AECraftingPattern.class",
                            "3d2af1d6a691f5c5bd222e45ebcdea8c7f875dac16f5b71e5e1e3c3241904e93")
                    && matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern.class",
                            "95c86cb277a3fd2233b51110af201697f9020e36b59931ea9e8f20c14ba4a794");
        }
        if (simpleName.equals("ThunderboltToolInputMixin") || simpleName.equals("ThunderboltReturnItemKeyInvoker")) {
            return Boolean.getBoolean("aco.measure.thunderboltToolProbe") && isPinnedForge() && isPinnedAe2()
                    && !isUelmLoadedDuringBootstrap()
                    && matchesClass("thunderbolt", "com/moakiee/thunderbolt/core/crafting/batch/SharedBatchInputs.class",
                            "fcbdba55a7efff10f7e100a032683c49af146af7772f173b04c72cd6b6230415")
                    && matchesClass("gtceu", "com/gregtechceu/gtceu/api/item/tool/GTToolItem.class",
                            "25985db708a66c7c67ca9335c9aa7deb69dafc2b8b4111e3d2f5425c7d3d10a7")
                    && matchesClass("ae2", "appeng/crafting/pattern/AECraftingPattern.class",
                            "3d2af1d6a691f5c5bd222e45ebcdea8c7f875dac16f5b71e5e1e3c3241904e93")
                    && matchesClass("ae2", "appeng/crafting/pattern/AECraftingPattern$Input.class",
                            "a626d9a566170bab021c97cb838db7993b6efbed4da7cd58ce26e059aa9f1dce")
                    && matchesClass("ae2", "appeng/api/stacks/AEItemKey.class",
                            "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1")
                    && matchesClass("ae2", "appeng/api/stacks/AEItemKey$InternedTag.class",
                            "141b897cfc4661be4e4bf2a498b97a6615b2f9f185c8b483a4ebb3cab40606d1");
        }
        if (simpleName.equals("Ae2OverclockEnergyRuntimeCacheMixin")) {
            return isPinnedForge() && matchesClass("ae2_overclocked", "moakiee/support/EnergyCardRuntime.class",
                    "8f1fda35f3ad704b6bd998cf58a7430013bd226939048d31de72c0fe93bf90dc");
        }
        if (simpleName.equals("GridWorldConnectionSnapshotMixin")
                || simpleName.equals("GridConnectionRouteObservationMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && isPinnedAe2()
                    && matchesClass("ae2", "appeng/me/GridNode.class",
                            "25779dcaa7c4420ffff5d55c728d95785913e6ec840b93d122f6d3a8be3f00a5")
                    && matchesClass("ae2", "appeng/me/InWorldGridNode.class",
                            "1ec21776207ff794d3cc9fb07cd8cb1678bdaae20ce38e905dc7ab40d312f649")
                    && matchesClass("ae2", "appeng/me/GridConnection.class",
                            "192d1a70261225b071cfc4bb1a2128d2de2b79991bcc3f0569281d178efbce89");
        }
        if (simpleName.equals("AdvancedProviderPushDirectionMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && isPinnedAe2()
                    && matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/entities/AdvPatternProviderEntity.class",
                            "bc39e2508cf3bd6692405ffa12e715b045499d6c08d3dfdc44ffb6a842af2814");
        }
        if (simpleName.equals("ProviderTargetDirectionsMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && isPinnedAe2() && switch (targetClassName) {
                        case "appeng.blockentity.crafting.PatternProviderBlockEntity" ->
                                matchesClass("ae2", "appeng/blockentity/crafting/PatternProviderBlockEntity.class",
                                        "dee14c15b54ada1fccc257b186217a4e6bba2b67b74505072a0c655c1cfab71b");
                        case "appeng.parts.crafting.PatternProviderPart" ->
                                matchesClass("ae2", "appeng/parts/crafting/PatternProviderPart.class",
                                        "2ece63d564152663ff0bd71b07d2628a1f33521de55ad15f56a1f49cecf89ad4");
                        case "com.glodblock.github.extendedae.common.parts.PartExPatternProvider" ->
                                matchesClass("expatternprovider",
                                        "com/glodblock/github/extendedae/common/parts/PartExPatternProvider.class",
                                        "4071c2112de559bc9515c278514ef9f7b7f604235a318ab903c3c79f1dd23270");
                        default -> false;
                    };
        }
        if (simpleName.equals("EnergyProviderIteratorMixin")) {
            return OrderedExecutionFeatures.advancedCpuCountedWavesRequested()
                    && isPinnedForge() && isPinnedAe2()
                    && matchesClass("ae2", "appeng/me/service/EnergyService.class",
                            "a14a36cd900c075bac9dd22427f091e9d179e221db6b41a5866644fb558e0a9b");
        }
        if (simpleName.equals("EnergyCellWaveAccessor")) {
            return OrderedExecutionFeatures.advancedCpuCountedWavesRequested()
                    && isPinnedAe2() && matchesClass("ae2", "appeng/blockentity/networking/EnergyCellBlockEntity.class",
                            "dbecfb580d209a62adde241cce49e76ef067226b4fb1675ac8dba5559307f06f");
        }
        if (simpleName.equals("ServerGridRepoIdleUpdateMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && isPinnedAe2()
                    && matchesClass("ae2", "appeng/hooks/ticking/ServerGridRepo.class",
                            "0c18464280abfe9a73917b0db237d9a4eaab9662dd9463a3d1120ccd3dddea68");
        }
        if (simpleName.equals("NativeInventoryIteratorMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && isPinnedAe2()
                    && matchesClass("ae2", "appeng/api/inventories/InternalInventoryIterator.class",
                            "9f1d98f1144111d98e187af4585ae66762e8e27df1ef56ad5070b58774a0e4ac")
                    && matchesClass("ae2", "appeng/util/inv/AppEngInternalInventory.class",
                            "1db8a46597116bdc96bff34f79462e657b80368eded980f9c74d8aead086af0b");
        }
        if (simpleName.equals("ProviderBulkMembershipMixin")) {
            return hasPinnedProviderMembership() && (OrderedExecutionFeatures.advancedCpuOrdinaryFirstRequested()
                    || hasPinnedInsaneProviderScan() || hasPinnedFactoryProviderScan());
        }
        if (simpleName.equals("InsaneAeBulkProviderScanMixin")) {
            return hasPinnedProviderMembership() && hasPinnedInsaneProviderScan();
        }
        if (simpleName.equals("InsaneAeFixedTemplateMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && matchesPinnedInsaneBulkCrafting();
        }
        if (simpleName.equals("ExtendedAeMatrixAwakeThreadsMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && matchesClass("expatternprovider",
                        "com/glodblock/github/extendedae/common/tileentities/matrix/TileAssemblerMatrixCrafter.class",
                        "b1eac2a88c9f20cc18af3b63de20e2e2aadf2694033f6374450e3b6afce3a7e0");
        }
        if (simpleName.equals("ExtendedAePlusMatrixWakeMaskMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                    && isPinnedForge() && matchesClass("extendedae_plus",
                    "com/extendedae_plus/content/matrix/CrafterCorePlusBlockEntity.class",
                    "f08c13408274dd915bd58a55225964cbdc6d18db5ba886f395beb9c7cf192b08");
        }
        if (simpleName.equals("FactorySessionProviderScanMixin")) {
            return hasPinnedProviderMembership() && hasPinnedFactoryProviderScan();
        }
        if (simpleName.equals("CompoundTagCopyMixin")) {
            return (Boolean.getBoolean("aco.measure.directCraftingTagCopy")
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                    && isPinnedAe2() && isPinnedForge();
        }
        if (simpleName.equals("FilteredStorageGroupMergeMixin")) {
            return (Boolean.getBoolean("aco.measure.filteredStockGroups")
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested())
                    && isPinnedAe2() && isPinnedForge()
                    && !isUelmLoadedDuringBootstrap()
                    && matchesClass("ae2", "appeng/me/storage/MEInventoryHandler.class",
                            "f648e395b82cf9a44b8bd8ce7400944d511086285133e2d1a0be11113bfbf768")
                    && matchesClass("ae2", "appeng/parts/storagebus/StorageBusPart$StorageBusInventory.class",
                            "134e3ad912558334395c7620a1c5c19cf59f6e11a2f6aaeabe433bb606b7da28")
                    && matchesClass("ae2", "appeng/api/stacks/KeyCounter.class",
                            "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66")
                    && matchesClass("ae2", "appeng/api/stacks/VariantCounter.class",
                            "b4284a2f46dd3f88ca2ed97ef6da1ccd14562c014aea3188733ddfa80ad99dbe")
                    && matchesClass("ae2", "appeng/api/stacks/VariantCounter$UnorderedVariantMap.class",
                            "ba9f9da3e2a8f66295f67cc525544a98145526d2937a97d7aaeadbb712d3866e")
                    && matchesClass("ae2", "appeng/api/stacks/AEKey2LongMap$OpenHashMap.class",
                            "84f4990858340b8bb4e93ad656e075cbf09e23b7a853c7effd07187078c0644a")
                    && matchesClass("ae2", "appeng/util/prioritylist/DefaultPriorityList.class",
                            "63673f6ec18f5ce2601d2311fe34f6d1787d1b20e33d8075a76ba525d072fb0c")
                    && matchesClass("ae2", "appeng/util/prioritylist/IPartitionList.class",
                            "81d55cb11bd4511a8c00cd03e190d2784061d3e89721c7c63e12aa95aec4393d")
                    && matchesRuntimeClass("it/unimi/dsi/fastutil/objects/Reference2ObjectOpenHashMap.class",
                            "e78caa1a40b973fadeced8b78703135d49f993567ef48dcc5e093711003c3fa9");
        }
        if (simpleName.equals("L2StorageEnchantmentIdMixin")) {
            return Boolean.getBoolean("aco.measure.infinityKeyIngress") && isPinnedAe2() && isPinnedForge()
                    && matchesClass("l2complements", "dev/xkmc/l2complements/events/EnchUtils.class",
                            "6d89009e878ff5b3d167d44c002185cd924fcebce2f53318a8a462bdcd341987");
        }
        if (simpleName.equals("ExtendedAePlusBigIntegerCellListingMixin")
                && !hasInfinityCellListing()) {
            return false;
        }
        if (simpleName.equals("ExtendedAePlusInfinityStockOwnerMixin")) {
            return hasPinnedInfinityStockOwner();
        }
        if (simpleName.equals("DiskCellMixin")) {
            var mods = FMLLoader.getLoadingModList();
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested()
                    && isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && mods != null
                    && (mods.getModFileById("ae2_mega_things") == null
                        || matchesClass("ae2_mega_things", "io/github/lapis256/ae2_mega_things/storage/AE2MTDISKCellInventory.class",
                                "0855473227845b18dd58383bf5e5bd2268167abcb45f303ab9914d898270ac2e")
                        && matchesClass("ae2_mega_things", "io/github/lapis256/ae2_mega_things/mixin/MixinDISKCellInventory.class",
                                "f219052b503a6d44c38dc92b0d4cd00c8dede18d0d80c5435b33d3af6295ea98"))
                    && matchesClass("ae2things", "io/github/projectet/ae2things/storage/DISKCellInventory.class",
                            "606207b6a1e8adec6661086360912a3d08ddb91d0ba53390190e306c756b5e52");
        }
        if (simpleName.equals("RadioactiveStockMixin")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested()
                    && isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("megacells", "gripe/_90/megacells/integration/appmek/item/RadioactiveCellInventory.class",
                            "ece1db62cd413562acf8122cc3cb75616f6758f43f58c973f2b2f5680f70d543");
        }
        if (simpleName.equals("PreciseStockFilterAccessor")) {
            return com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested()
                    && !Boolean.getBoolean("aco.measure.infinityBusDelta")
                    && isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("ae2", "appeng/util/prioritylist/PrecisePriorityList.class",
                            "2565c2f2baa8c1021e348d3aae9656d19a934d16e50ed94ccdac4b290a4988ea")
                    && matchesClass("ae2", "appeng/util/prioritylist/IPartitionList.class",
                            "81d55cb11bd4511a8c00cd03e190d2784061d3e89721c7c63e12aa95aec4393d");
        }
        if (simpleName.equals("InfinityBusDeltaMixin")) {
            if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested()
                    && !Boolean.getBoolean("aco.measure.infinityBusDelta")) {
                return isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                        && matchesClass("ae2", "appeng/api/storage/MEStorage.class", "b9ae84633bb714f9a224ed073555b0826670c13e2ed58bf8ea6dec91838d9fd5")
                        && matchesClass("ae2", "appeng/api/stacks/KeyCounter.class", "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66")
                        && matchesClass("ae2", "appeng/me/storage/NetworkStorage.class", "e29819916d3575179b4489a475b528f6701800eed4e8416daa7e2ed24751858e")
                        && matchesClass("ae2", "appeng/me/storage/MEInventoryHandler.class", "f648e395b82cf9a44b8bd8ce7400944d511086285133e2d1a0be11113bfbf768")
                        && matchesClass("ae2", "appeng/parts/storagebus/StorageBusPart$StorageBusInventory.class", "134e3ad912558334395c7620a1c5c19cf59f6e11a2f6aaeabe433bb606b7da28")
                        && matchesClass("ae2", "appeng/me/storage/CompositeStorage.class", "8823a1827bd0dfddb3c7093e15f614864d9838688c842f0ea9279f62984218c9")
                        && matchesClass("ae2", "appeng/me/storage/CompositeStorage$InventoryCache.class", "86ab4ffafbf012f7c760d7f470e1ab7870fd4b48acd9875ded3aa9e0aab46893");
            }
            return Boolean.getBoolean("aco.measure.infinityBusDelta") && hasPinnedInfinityStockOwner()
                    && matchesClass("ae2", "appeng/util/prioritylist/PrecisePriorityList.class",
                            "2565c2f2baa8c1021e348d3aae9656d19a934d16e50ed94ccdac4b290a4988ea")
                    && matchesClass("ae2", "appeng/util/prioritylist/IPartitionList.class",
                            "81d55cb11bd4511a8c00cd03e190d2784061d3e89721c7c63e12aa95aec4393d");
        }
        if (simpleName.equals("CrazyAe2TrackingStockDelegateAccessor")) {
            return (Boolean.getBoolean("aco.measure.infinityStockOwner") || Boolean.getBoolean("aco.measure.infinityBusDelta")
                    || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested())
                    && hasPinnedInfinityStockOwner()
                    && matchesClass("crazyae2addons", "net/oktawia/crazyae2addons/tracking/TrackingMEStorage.class",
                            "23a3c6e50507c7417990954c3aea37847e4959f7b831a1a925a9000d0551d640");
        }
        if (simpleName.equals("NativeKeyCounterStockMixin") || simpleName.equals("NativeVariantCounterStockMixin")) {
            return isPinnedAe2() && hasInfinityCellListing() && !isUelmLoadedDuringBootstrap();
        }
        if (PINNED_AE2_MIXINS.contains(simpleName)) {
            if (!isPinnedAe2() || isUelmLoadedDuringBootstrap()) {
                return false;
            }
            if (simpleName.equals("PatternProviderInputIterationMixin")
                    && targetClassName.equals("net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic")) {
                return matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogic.class",
                        "7b15bd2f31481cc10e2ac70ba72a62130dda38b5d2d38d2defae8f53493c5946");
            }
            return switch (simpleName) {
                case "ExternalFluidStorageSimulationMixin" -> isPinnedForge() && hasGtFluidSimulationContract();
                case "ProviderBlockApiLookupMixin", "ProviderBlockEntityAbsenceMixin",
                        "ForgeExternalStrategyCacheAccessor", "ProviderLevelChunkLookupMixin",
                        "ProviderFullChunkCacheMixin" -> isPinnedForge();
                default -> true;
            };
        }
        if (simpleName.equals("AdvancedAeDirectionalTargetCacheMixin")) {
            return targetClassName.equals("net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache")
                    && isPinnedAe2() && !isUelmLoadedDuringBootstrap()
                    && matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/logic/AdvPatternProviderTargetCache.class",
                            "2d6a8f26c14f4275316f15fa824bfd553410f258064ceccd13d3c4040803dab6");
        }
        if (targetClassName.equals("net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic")
                && simpleName.equals("AdvancedAeCraftingCpuExecutionMixin")
                && !hasAdvancedCpuContract()) {
            return false;
        }
        if (simpleName.equals("AdvancedAeTaskProgressAccessor") || simpleName.equals("AdvancedAeWideLogicMixin")
                || simpleName.equals("AdvancedAeWideCpuMixin") || simpleName.equals("AdvancedAeWideClusterMixin")
                || (simpleName.equals("ExecutingCraftingJobTransactionAccessMixin")
                    && targetClassName.equals("net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob"))) {
            return hasAdvancedWidePersistenceContract();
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

    private static boolean hasAdvancedCpuContract() {
        return matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/logic/AdvCraftingCPULogic.class",
                        "e6b7bb60ebef133ada86b5bcd40c68c2e4a505c8fe5d8631d9c734191c149b19")
                && matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/logic/ExecutingCraftingJob.class",
                        "8d81eee8a5c102badcf5360e61f30327c94e58f381d12f6e3ab20d2ace177556");
    }

    private static boolean hasAdvancedWidePersistenceContract() {
        return hasAdvancedCpuContract()
                && matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/cluster/AdvCraftingCPUCluster.class",
                        "a7a0d700ac11fc08a576a0c8e5ad0caa7a7d2f786c4f47e091258c1e3fd07787")
                && matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/cluster/AdvCraftingCPU.class",
                        "d338cfe59ea1737c0c64aa52d8b937fd6f8178bb9f0a0ffad751772e0ec415ef")
                && matchesClass("advanced_ae", "net/pedroksl/advanced_ae/common/logic/ExecutingCraftingJob$TaskProgress.class",
                        "a00b40bb9e5e337aa1d28cbeb6cc05c27dd79f20e01cae7ca2cc769af41d822e");
    }

    private static boolean hasGtFluidSimulationContract() {
        return matchesClass("gtceu", "com/gregtechceu/gtceu/api/machine/trait/NotifiableFluidTank.class",
                        "2eed5767fcb8e01cd6b2df7dcfe90bda9af19b3b4087d818cb7c5c982dfa7cc4")
                && matchesClass("gtceu", "com/gregtechceu/gtceu/api/transfer/fluid/CustomFluidTank.class",
                        "d475b185499f48b934d64ec0e7f0df7ae8fe1e31c4f16c26648d7e10753b64c9")
                && matchesClass("gtceu", "com/gregtechceu/gtceu/api/machine/trait/ICapabilityTrait.class",
                        "237a70071e81b0319579ba4c3c52e60195deb216f027958b21655d306f24ad69")
                && matchesClass("gtceu", "com/gregtechceu/gtceu/api/machine/trait/NotifiableRecipeHandlerTrait.class",
                        "5a7e4d3f08f1aa11eb89c2f001868f70d69578de3f8ec3dcd8b6880c67380acf");
    }

    private static boolean hasInfinityCellListing() {
        return matchesClass("extendedae_plus", "com/extendedae_plus/api/storage/InfinityBigIntegerCellInventory.class",
                "95f71c0423eeb2d721a1560fb0276068f74114c765e3e69bd4469b2a505d10d4");
    }

    private static boolean isPinnedAe2() {
        return hasPinnedModVersion("ae2", "15.4.10");
    }

    private static boolean hasPinnedInfinityStockOwner() {
        return (Boolean.getBoolean("aco.measure.infinityStockOwner") || Boolean.getBoolean("aco.measure.infinitySourceRows")
                || Boolean.getBoolean("aco.measure.infinityBusDelta")
                || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested())
                && isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                && matchesClass("extendedae_plus", "com/extendedae_plus/ExtendedAEPlus.class",
                        "8b7301c421f6ce61dea02c179826e23d8cf2492002eb1737ea7e56b6110160e7")
                && matchesClass("extendedae_plus", "com/extendedae_plus/util/storage/InfinityStorageManager.class",
                        "15a512b3e4dc895bbd6dca699812f777446d87065a61633d38e081721c1249e8")
                && matchesClass("extendedae_plus", "com/extendedae_plus/util/storage/InfinityDataStorage.class",
                        "36d1304f83f146aa4c4e15b929bb4de553a81d86a02e3e5bf4e3756103de279b")
                && hasInfinityCellListing()
                && matchesClass("ae2", "appeng/me/storage/NetworkStorage.class",
                        "e29819916d3575179b4489a475b528f6701800eed4e8416daa7e2ed24751858e")
                && matchesClass("ae2", "appeng/me/storage/DriveWatcher.class",
                        "1c3dbe67c6e693055b43d54e293ac19555e6712cde8dd2495e8d587bf21facfa")
                && matchesClass("ae2", "appeng/me/storage/MEInventoryHandler.class",
                        "f648e395b82cf9a44b8bd8ce7400944d511086285133e2d1a0be11113bfbf768")
                && matchesClass("ae2", "appeng/me/storage/DelegatingMEInventory.class",
                        "30411049999c8a43231d747fdcd975153c7444bc2cebaa5a6d24fd1ae697b375")
                && matchesClass("ae2", "appeng/parts/storagebus/StorageBusPart$StorageBusInventory.class",
                        "134e3ad912558334395c7620a1c5c19cf59f6e11a2f6aaeabe433bb606b7da28")
                && matchesRuntimeClass("it/unimi/dsi/fastutil/objects/Object2ObjectOpenHashMap.class",
                        "7c27b2384364ef62063bdedf3f3848def52f871e8001485c719a87898af0ed12");
    }

    private static boolean isPinnedPassiveSkillTree() {
        return isPinnedForge()
                && matchesClass("skilltree", "daripher/skilltree/item/ItemHelper.class",
                        "b3cf275022a32096b95cf2d747c0dfb99da8a1380a492e9cf196d99052b9f5fb")
                && matchesClass("skilltree", "daripher/skilltree/skill/bonus/condition/item/EquipmentCondition.class",
                        "b8a9dac50358cbf762bd62817f17a9e3e17077cc3c9b3699b278a949e1dd1d88")
                && matchesClass("skilltree", "daripher/skilltree/init/PSTTags.class",
                        "5ad063aa7f82dcb0ba0f22bc92c6df7fd6f431c3f8736070d91a1ee464888eff")
                && matchesClass("skilltree", "daripher/skilltree/config/Config.class",
                        "f9028f4a404cd1d7c7bcb28de1d7b08ff1097d547135ebb86be4b01f86233ffa")
                && matchesClass("gtceu", "com/gregtechceu/gtceu/api/item/tool/GTToolItem.class",
                        "25985db708a66c7c67ca9335c9aa7deb69dafc2b8b4111e3d2f5425c7d3d10a7");
    }

    private static Boolean physicalResources, counterResources, slotResources, providerResources;

    private static synchronized boolean providerResourcesMatch() {
        if (providerResources != null) return providerResources;
        providerResources = isPinnedForge() && isPinnedAe2()
                && matchesClass("ae2", "appeng/me/service/helpers/NetworkCraftingProviders.class",
                        "5988d695c9ed3b0502cb5b57b16e1cda35d6b6346aa0e2338de63f5b91420893")
                && matchesClass("ae2", "appeng/me/service/helpers/NetworkCraftingProviders$ProviderState.class",
                        "eb7265a0ecdda0fee4416b13ee851142fdf8662ad77a5e23590d2760241fe59e")
                && matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern.class",
                        "95c86cb277a3fd2233b51110af201697f9020e36b59931ea9e8f20c14ba4a794")
                && matchesClass("ae2", "appeng/crafting/pattern/AECraftingPattern.class",
                        "3d2af1d6a691f5c5bd222e45ebcdea8c7f875dac16f5b71e5e1e3c3241904e93")
                && matchesClass("ae2", "appeng/api/stacks/AEItemKey.class",
                        "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1");
        return providerResources;
    }

    private static synchronized boolean counterResourcesMatch() {
        if (counterResources != null) return counterResources;
        counterResources = matchesClass("ae2", "appeng/api/stacks/KeyCounter.class",
                        "258f11fbc64f46612ccaf811ebf207c882cb6d1d8f2d0afc4a58887289c62d66")
                && matchesClass("ae2", "appeng/api/stacks/VariantCounter.class",
                        "b4284a2f46dd3f88ca2ed97ef6da1ccd14562c014aea3188733ddfa80ad99dbe")
                && matchesClass("ae2", "appeng/api/stacks/VariantCounter$UnorderedVariantMap.class",
                        "ba9f9da3e2a8f66295f67cc525544a98145526d2937a97d7aaeadbb712d3866e")
                && matchesClass("ae2", "appeng/api/stacks/AEKey2LongMap$OpenHashMap.class",
                        "84f4990858340b8bb4e93ad656e075cbf09e23b7a853c7effd07187078c0644a")
                && matchesClass("ae2", "appeng/api/stacks/AEItemKey.class",
                        "63e61c0a9bf6b820e2b2706c1f0625a65a9ba76d2034bb09e13d30b7385f29c1")
                && matchesRuntimeClass("it/unimi/dsi/fastutil/objects/Object2LongOpenHashMap.class",
                        "fea2d1d6ee52178554c7bcbd2085b24459fc05c63d055afd753383bfe5d1d388")
                && matchesRuntimeClass("it/unimi/dsi/fastutil/objects/Reference2ObjectOpenHashMap.class",
                        "e78caa1a40b973fadeced8b78703135d49f993567ef48dcc5e093711003c3fa9");
        return counterResources;
    }

    private static synchronized boolean slotResourcesMatch() {
        if (slotResources != null) return slotResources;
        slotResources = counterResourcesMatch()
                && matchesClass("ae2", "appeng/crafting/execution/InputTemplate.class",
                        "0eb7d5990f3ad859586cbabfc116083e714357a6801d051710137d5037bb037d")
                && matchesClass("ae2", "appeng/crafting/execution/CraftingCpuHelper.class",
                        "8ccaa48e2303abbe23ee25067ba9d44f7044e21af81775e8b21d30922a3eda73")
                && matchesClass("ae2", "appeng/crafting/inv/ListCraftingInventory.class",
                        "2865a5653331f4e3fbb4e04f73dec6d7a0e69ceee15a3bff7cc926ba6043cfb1");
        return slotResources;
    }

    private static synchronized boolean physicalResourcesMatch() {
        if (physicalResources != null) return physicalResources;
        physicalResources = counterResourcesMatch()
                && matchesClass("ae2", "appeng/crafting/pattern/AEProcessingPattern.class",
                        "95c86cb277a3fd2233b51110af201697f9020e36b59931ea9e8f20c14ba4a794")
                && matchesClass("ae2", "appeng/api/stacks/GenericStack.class",
                        "e0e320d9b046c67fa7582c60b27ab6b99738ba82f0f5974dd3068e9eb20f9145")
                && matchesClass("ae2", "appeng/api/stacks/AEFluidKey.class",
                        "6e95b71a6758f0bd7af54f7623611f66b554bbba2b464352f35fed256d67613b")
                && matchesClass("ae2", "appeng/api/crafting/IPatternDetails.class",
                        "fe6b949d8fdb618e6939cf2d4f1b5f4b4080c9e5e7848f546130ba50f6b91fbb")
                && matchesClass("extendedae_plus", "com/extendedae_plus/mixin/MixinConditions.class",
                        "aa9d1bf617449a290671a6f34d31f1cfd4e868198fee1ed17368c8c8384b8255")
                && matchesClass("extendedae_plus", "com/extendedae_plus/mixin/ae2/AEProcessingPatternMixin.class",
                        "56a24b0836436dad809037d549a41b90bfee9f73d384b394d5b8042249dc8d11");
        return physicalResources;
    }

    private static boolean matchesRuntimeClass(String resource, String expected) {
        try (var bytes = AcoMixinPlugin.class.getClassLoader().getResourceAsStream(resource)) {
            return bytes != null
                    && HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.readAllBytes()))
                            .equals(expected);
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

    private static boolean hasPinnedProviderMembership() {
        return isPinnedAe2() && isPinnedForge() && !isUelmLoadedDuringBootstrap()
                && matchesClass("ae2", "appeng/me/service/helpers/NetworkCraftingProviders$CraftingProviderList.class",
                        "8e72f2d608d5f0260933b4e5ec94d4354c0ec71c8034b8a3b0d510ff8d4f8b25");
    }

    private static boolean hasPinnedInsaneProviderScan() {
        return (Boolean.getBoolean("aco.measure.bulkProviderMembership")
                || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                && matchesPinnedInsaneBulkCrafting();
    }

    private static boolean matchesPinnedInsaneBulkCrafting() {
        return matchesClass("insaneae", "jp/main/taikun/insaneae/quantum/QuantumBulkCrafting.class",
                        "596a8da6099f274f015318a28eab32dfbb6455b302b4a0abc2a5d7dc1d1c31ed");
    }

    private static boolean hasPinnedFactoryProviderScan() {
        return Boolean.getBoolean("aco.measure.factoryProviderMembership")
                && hasAdvancedCpuContract()
                && matchesClass("ae2machines", "com/syaru/ae2machines/mixin/AdvancedCpuHandoffMixin.class",
                        "af83b14b8a72d1512b725c6d2f14a82d01a5363fc19f4bb603ac8b4beee82887")
                && matchesClass("ae2machines", "com/syaru/ae2machines/runtime/FactorySession.class",
                        "d5c89168f8b4d445d0aa663609192a16e223502008506b17576104cb70036606");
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
        if (simpleMixinName(mixinClassName).equals("MekanismConfigSlotTableMixin")) {
            com.syaru.ae2craftingoptimizer.mekanism.DeclaredTransmissionTypes.observeProviderSlotLayout(targetClass);
        }
    }

    @Override public void postApply(
            String targetClassName,
            ClassNode targetClass,
            String mixinClassName,
            IMixinInfo mixinInfo) {
        String name = simpleMixinName(mixinClassName);
        if (name.equals("DirectPushProviderTickerMixin")) {
            com.syaru.ae2craftingoptimizer.optimization.ProviderBackoffTicker.markTickerApplied();
        }
        if (name.equals("ThunderboltGtOriginMixin")) {
            com.syaru.ae2craftingoptimizer.integration.GtThunderboltBridge.bindAdvancedCall(targetClass);
        }
        if (name.equals("AdvancedAeInputReadinessMixin")
                && com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()) {
            com.syaru.ae2craftingoptimizer.integration.PhysicalMethodBindings.observeAdvancedCpu(
                    targetClass, hasAdvancedCpuContract());
        }
        if (name.equals("MekanismConfigSlotTableMixin")) {
            com.syaru.ae2craftingoptimizer.mekanism.DeclaredTransmissionTypes.installProviderSlotRoutes(targetClass);
        }
        if (name.equals("MekanismNativeSlotAdmissionMixin") || name.equals("MekanismChemicalTankPreviewMixin")) {
            com.syaru.ae2craftingoptimizer.integration.MekanismSlotMethodWitness.observe(targetClass);
        }
        if (name.equals("DirectPushAirMachineLookupMixin")) {
            com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness.observe(targetClass);
        }
        if (name.equals("DirectPushForgeLookupMixin")) {
            com.syaru.ae2craftingoptimizer.integration.ForgeCapabilityLookupWitness.observe(targetClass);
        }
        if (name.equals("DirectPushGtLookupMixin")) {
            com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness.observeGt(targetClass);
        }
        if (name.equals("DirectPushInterfaceLookupMixin") || name.equals("DirectPushExtendedInterfaceLookupMixin")) {
            com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness.observeInterface(targetClass);
        }
        if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                && !name.equals("PatternProviderTargetQueryCacheMixin")) {
            com.syaru.ae2craftingoptimizer.integration.ProviderLookupWitness.observe(targetClass, name);
        }
        if (name.equals("MekanismRegistrationCacheMixin")) {
            com.syaru.ae2craftingoptimizer.integration.PhysicalMethodBindings.observeMekanismRegistrations(
                    targetClass, matchesClass("mekanism", targetClass.name + ".class",
                            "a0ec206e5b64b5b89bee7400e2322f1708d0d217ec1600dcde02779413f08776"));
        }
        if (name.equals("AdvancedAeProviderTransferHandoffMixin")) {
            if (com.syaru.ae2craftingoptimizer.integration.AdvancedAeProviderTraceRewrite.apply(targetClass)) {
                LogManager.getLogger("ACO").info("Observing ordinary AdvancedAE provider handoff for JFR");
            } else {
                LogManager.getLogger("ACO").warn("Ordinary AdvancedAE provider handoff did not match the JFR probe");
            }
            if (Boolean.getBoolean("aco.measure.providerTransferSharedTrace")) {
                boolean applied = com.syaru.ae2craftingoptimizer.integration.AdvancedAeProviderTraceRewrite
                        .observeAccounting(targetClass);
                LogManager.getLogger("ACO").info("Observing AdvancedAE native task accounting for JFR: {}", applied);
            }
        }
        if (name.equals("AdvancedAeCraftingCpuExecutionMixin")
                && Boolean.getBoolean("aco.measure.advancedProviderRefill") && hasAdvancedCpuContract()) {
            if (com.syaru.ae2craftingoptimizer.integration.AdvancedAeProviderRefillRewrite.apply(targetClass)) {
                LogManager.getLogger("ACO").info("AdvancedAE terminal provider refill is connected");
            } else {
                LogManager.getLogger("ACO").debug("AdvancedAE retains its native provider refill");
            }
        }
        if (name.equals("GtCapabilityTraitsMixin")) {
            if (OrderedExecutionFeatures.boundProviderRequested()) {
                com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness.observeGtPorts(targetClass);
            }
            if (!com.syaru.ae2craftingoptimizer.integration.GtCapabilityTraitsRewrite.apply(targetClass)) {
                LogManager.getLogger("ACO").debug("GTm capabilities retain the installed trait collection");
            }
        }
        if (name.equals("ThunderboltGtReceiverMixin")
                && (OnlyTargetMarker.isOnlyMixinOnTarget(
                        targetClass.name, mixinClassName, "ae2_crafting_optimizer.mixins.json")
                    || ScopedTransformOwners.matchesSingleApplyingMixin(targetClassName,
                        "ae2_crafting_optimizer.mixins.json:ThunderboltGtReceiverMixin"))) {
            if (!com.syaru.ae2craftingoptimizer.integration.GtThunderboltBridge.install(targetClass)) {
                LogManager.getLogger("ACO").debug("Thunderbolt retains its native provider selection");
            }
        }
        if (name.equals("CountedProviderListMixin")
                && (OrderedExecutionFeatures.craftingRequested() && OrderedExecutionFeatures.gtBufferBatchRequested()
                    || OrderedExecutionFeatures.advancedCpuEmptyBatchCycleRequested())
                && hasPinnedProviderMembership()
                && com.syaru.ae2craftingoptimizer.integration.GtThunderboltBridge.hasProviderCycleOwners(targetClassName)) {
            com.syaru.ae2craftingoptimizer.integration.GtThunderboltBridge.installProviderCycle(targetClass);
        }
        if (name.equals("NativeCraftingProviderIndexMixin") || name.equals("SparseProviderInputCopyMixin")
                || name.equals("CraftingPatternExecutionRemainderMixin") || name.equals("ThunderboltReturnItemKeyInvoker")) {
            com.syaru.ae2craftingoptimizer.integration.ProviderRouteOwnership.observe(
                    targetClass, mixinClassName, providerResourcesMatch());
        }
        if (name.equals("FactoryRegularMaterialWriteMixin") || name.equals("FactorySingleMaterialMixin")
                || name.equals("FactorySingleRecipeMixin")) {
            com.syaru.ae2craftingoptimizer.integration.FactoryMaterialOwners.observe(targetClass, mixinClassName,
                    com.syaru.ae2craftingoptimizer.integration.OnlyTargetMarker.isOnlyMixinOnTarget(
                            targetClass.name, mixinClassName, "ae2_crafting_optimizer.mixins.json"));
        }
        if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()) {
            if (name.equals("ReceiptCompositeMixin") || name.equals("CompositeStoragePublicationMixin")) {
                com.syaru.ae2craftingoptimizer.integration.PhysicalMethodBindings.observeComposite(targetClass,
                        matchesClass("ae2", "appeng/me/storage/CompositeStorage.class",
                                "8823a1827bd0dfddb3c7093e15f614864d9838688c842f0ea9279f62984218c9"));
            }
            if (name.equals("PatternProviderTargetQueryMixin") || name.equals("PatternProviderTargetQueryCacheMixin")
                    || name.equals("PatternProviderInitialBlockLookupMixin")
                    || name.equals("PatternProviderLazyTargetMixin") || name.equals("PatternProviderEmptyLaneExitMixin")
                    || name.equals("AdvancedAeDirectionalTargetCacheMixin")) {
                com.syaru.ae2craftingoptimizer.integration.ProviderReceiverContinuation.observe(targetClass);
            }
            if (name.equals("AdvancedAeCraftingCpuExecutionMixin") && hasAdvancedCpuContract()
                    && !com.syaru.ae2craftingoptimizer.integration.AdvancedAeOrdinaryCommitRewrite.apply(targetClass)) {
                LogManager.getLogger("ACO").debug("AdvancedAE retains its installed delivery accounting");
            }
            if (name.equals("PatternProviderTargetQueryCacheMixin")
                    && matchesClass("ae2", "appeng/helpers/patternprovider/PatternProviderTargetCache.class",
                        "a74e9c4e6888aac85dfb297caf746f4ca2cc70264d194c5b7dd559b633cee6b6")
                    && !com.syaru.ae2craftingoptimizer.integration.DeferredProviderTargets.install(targetClass)) {
                LogManager.getLogger("ACO").debug("The provider target retains its installed lane table allocation");
            }
            if (name.equals("PatternProviderTargetQueryCacheMixin") && Boolean.getBoolean("aco.measure.providerEmptyLaneExit")) {
                com.syaru.ae2craftingoptimizer.integration.ProviderLookupWitness.observe(targetClass, name);
            }
            if (name.equals("NativeCraftingSlotExtractionMixin")
                    && !com.syaru.ae2craftingoptimizer.integration.OrderedSlotLoopRewrite.apply(targetClass)) {
                LogManager.getLogger("ACO").debug("The native CPU retains its installed input selection loop");
            }
        }
        boolean stockTarget = targetClass.name.startsWith("appeng/api/stacks/")
                || targetClass.name.equals("com/extendedae_plus/api/storage/InfinityBigIntegerCellInventory");
        if (Boolean.getBoolean("aco.measure.compiledProcessingExecution")
                && !com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                && (name.equals("CraftingCpuInputReadinessMixin") || name.equals("ListCraftingInventoryExactCountsMixin")
                    || name.equals("KeyCounterEntryIterationMixin"))) {
            com.syaru.ae2craftingoptimizer.integration.PhysicalMethodBindings.observeCompiledCraftingInputs(
                    targetClass, slotResourcesMatch());
        }
        if (com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested()
                || stockTarget && com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.storageRequested()) {
            com.syaru.ae2craftingoptimizer.integration.PhysicalMethodBindings.observe(
                    targetClass, mixinClassName, () -> switch (targetClass.name) {
                        case "appeng/crafting/execution/CraftingCpuHelper", "appeng/crafting/inv/ListCraftingInventory" -> slotResourcesMatch();
                        case "appeng/crafting/pattern/AEProcessingPattern" -> physicalResourcesMatch();
                        case "com/extendedae_plus/api/storage/InfinityBigIntegerCellInventory" -> hasInfinityCellListing();
                        default -> counterResourcesMatch();
                    });
        }
        if (name.equals("OrderedBalmWitnessMixin")) {
            com.syaru.ae2craftingoptimizer.integration.RouteWitness.observe(targetClass,
                    com.syaru.ae2craftingoptimizer.integration.OnlyTargetMarker.isOnlyMixinOnTarget(
                            targetClass.name, mixinClassName, "ae2_crafting_optimizer.mixins.json"));
        }
        if (name.equals("HashedItemInvoker") || name.equals("OrderedRecipeIndexOwnerMarker")
                || name.equals("OrderedRecipeCacheMixin")) {
            com.syaru.ae2craftingoptimizer.integration.OrderedRecipeOwners.observe(targetClass,
                    com.syaru.ae2craftingoptimizer.integration.OnlyTargetMarker.isOnlyMixinOnTarget(
                            targetClass.name, mixinClassName, "ae2_crafting_optimizer.mixins.json"));
        }
        if (name.equals("CompoundTagCopyMixin") && !CompoundTagCopyPatch.install(targetClass)) {
            LogManager.getLogger("ACO").warn("NBT copying uses the installed implementation");
        }
        if (name.equals("ApotheosisSocketHashMixin")) {
            boolean ownSocketHelper = OnlyTargetMarker.isOnlyMixinOnTarget(targetClass.name, mixinClassName,
                    "ae2_crafting_optimizer.mixins.json") || ScopedTransformOwners.matchesSingleApplyingMixin(
                            targetClassName, "ae2_crafting_optimizer.mixins.json:ApotheosisSocketHashMixin");
            if (!ownSocketHelper || !ApotheosisSocketHashPatch.install(targetClass)) {
                LogManager.getLogger("ACO").warn("Apotheosis socket hashing uses the installed implementation");
            }
        }
        if (name.equals("CrazyCraftingResultCpuOrderMixin")
                && !CraftingResultCpuOrderRewrite.apply(targetClass)) {
            LogManager.getLogger("ACO").warn("Crafting result CPU ordering uses the installed implementation");
        }
        if (name.equals("FactorySessionProviderScanMixin") && !FactorySessionProviderScanRewrite.apply(targetClass)) {
            LogManager.getLogger("ACO").warn("Factory-session provider scan uses the installed implementation");
        }
        if (name.equals("MekanismFaceSlotsMixin") && !MekanismFaceSlotsRewrite.apply(targetClass,
                getClass().getPackageName() + ".MekanismNativeSlotFaceMixin")) {
            LogManager.getLogger("ACO").warn("Mekanism face slots use the installed implementation");
        }
        if (name.equals("MekanismNativeSlotReceiverMixin") && !MekanismNativeSlotDispatchRewrite.apply(targetClass)) {
            LogManager.getLogger("ACO").warn("Mekanism item dispatch uses the installed slot lookup");
        }
        if (name.equals("ReceiptProviderMixin") && !PatternProviderReceiptRewrite.apply(targetClass)) {
            LogManager.getLogger("ACO").warn("Mekanism pattern receipts use the installed provider path");
        }
        if (name.equals("MekanismDirectProviderMixin") && !PatternProviderDirectRewrite.apply(targetClass)) {
            LogManager.getLogger("ACO").warn("Mekanism direct ingress could not locate the native offer");
        }
    }

    private static boolean useMekanismNativeSlotDispatch() {
        return (Boolean.getBoolean("aco.measure.mekanismNativeSlotDispatch")
                || Boolean.getBoolean("aco.measure.ownedCraftingFlow") || useMekanismDirectIngress()
                || OrderedExecutionFeatures.boundProviderRequested()
                || com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures.craftingRequested())
                && isPinnedForge()
                && OptionalAddonMixinContracts.mekanismSlotClassesMatch();
    }

    private static boolean useMekanismDirectIngress() {
        return Boolean.getBoolean("aco.measure.mekanismDirectIngress") && isPinnedForge()
                && !Boolean.getBoolean("aco.measure.mekanismNativeSlotDispatch")
                && !Boolean.getBoolean("aco.measure.mekanismPatternReceipt")
                && !Boolean.getBoolean("aco.measure.ownedCraftingFlow")
                && OptionalAddonMixinContracts.mekanismSlotClassesMatch();
    }
}
