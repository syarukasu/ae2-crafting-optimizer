package com.syaru.ae2craftingoptimizer.integration;

import java.util.Set;

/** Ownership proofs called by transformed targets after their classes are defined. */
public final class ExecutionRouteOwners {
    private static final String MATRIX_CLUSTER = "com.glodblock.github.extendedae.common.me.matrix.ClusterAssemblerMatrix";
    private static final String MATRIX_CRAFTER = "com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixCrafter";
    private static final String MATRIX_PLUS_CRAFTER = "com.extendedae_plus.content.matrix.CrafterCorePlusBlockEntity";

    private ExecutionRouteOwners() {}

    public static boolean matrixRouting() {
        return MatrixRouteOwner.VERIFIED;
    }

    public static boolean matrixLanes() {
        return MatrixOwner.VERIFIED;
    }

    public static boolean plusLanes() {
        return PlusOwner.VERIFIED;
    }

    public static boolean quantumTemplates() {
        return QuantumOwner.VERIFIED;
    }

    public static boolean directionalTarget() {
        return RouteOwner.VERIFIED;
    }

    public static boolean directionalNativeStorage() {
        return RouteOwner.NATIVE_ORDINARY_STORAGE;
    }

    private static final class MatrixRouteOwner {
        private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
        private static final String ROUTING = ACO + "ExtendedAeAssemblerMatrixClusterCacheMixin";
        private static final String BUSY = ACO + "ExtendedAePlusAssemblerMatrixBusyCaptureMixin";
        private static final String PLUS = "extendedae_plus.mixins.json:extendedae.common.matrix.ClusterAssemblerMatrixMixin";
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("expatternprovider",
                MATRIX_CLUSTER.replace('.', '/') + ".class",
                "3f52b5686f7303c5aea730b020709b61fce36ae9d47d3ecb11ea5a5c17f5a1aa")
                && (ScopedTransformOwners.matchesPhysical(MATRIX_CLUSTER, Set.of(ROUTING), Set.of(ROUTING))
                    || OptionalAddonMixinContracts.matchesClass("extendedae_plus",
                            "com/extendedae_plus/mixin/extendedae/common/matrix/ClusterAssemblerMatrixMixin.class",
                            "efb7b67e5693da1b23ed9a74817ae7bcc2eae2f06450c4a763d5105f113ac81a")
                        && ScopedTransformOwners.matchesPhysical(
                            MATRIX_CLUSTER, Set.of(ROUTING, PLUS), Set.of(ROUTING, PLUS, BUSY)));
    }

    private static final class MatrixOwner {
        private static final String BASE_THREAD = "com.glodblock.github.extendedae.common.me.CraftingThread";
        private static final String MATRIX_THREAD = "com.glodblock.github.extendedae.common.me.CraftingMatrixThread";
        private static final String INSANE_POWER = "insaneae.compat.mixins.json:compat.ExCraftingThreadMixin";
        private static final String PLUS_ACCESSOR =
                "extendedae_plus.mixins.json:extendedae.accessor.TileAssemblerMatrixCrafterAccessor";
        private static final Set<String> ACO_OWNERS = Set.of(
                "ae2_crafting_optimizer.mixins.json:ExtendedAeAssemblerMatrixCrafterCacheMixin",
                "ae2_crafting_optimizer.mixins.json:ExtendedAeMatrixAwakeThreadsMixin");
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            if (!OptionalAddonMixinContracts.matchesClass("expatternprovider", BASE_THREAD.replace('.', '/') + ".class",
                    "440624d1074affa5ecd1b0c4ee6e01a91d2d656284b9e03eec364a4891896136")
                    || !OptionalAddonMixinContracts.matchesClass("expatternprovider", MATRIX_THREAD.replace('.', '/') + ".class",
                            "d54969c9b2f15fe2f91fc69234be77c1c4442e5d8e838a824e93660dc838c9dd")) return false;
            if (!verifyCrafter()
                    || !ScopedTransformOwners.matchesPhysical(MATRIX_THREAD, Set.of(), Set.of())) return false;
            if (ScopedTransformOwners.matchesPhysical(BASE_THREAD, Set.of(), Set.of())) return true;
            // The pinned InsaneAE hook only changes the argument to userPower.
            var power = Set.of(INSANE_POWER);
            return OptionalAddonMixinContracts.matchesClass("insaneae",
                            "jp/main/taikun/insaneae/mixin/compat/ExCraftingThreadMixin.class",
                            "1d243aacdc1c4e0f1f1d3576ccacb7851e811689208c8455fe2adce35909e48e")
                    && ScopedTransformOwners.matchesPhysical(BASE_THREAD, power, power);
        }

        private static boolean verifyCrafter() {
            if (ScopedTransformOwners.matchesPhysical(MATRIX_CRAFTER, ACO_OWNERS, ACO_OWNERS)) return true;
            return OptionalAddonMixinContracts.matchesClass("extendedae_plus",
                    "com/extendedae_plus/mixin/extendedae/accessor/TileAssemblerMatrixCrafterAccessor.class",
                    "931d6255eb4c01b3fac51bbc6a644e23164b36e7531cfbeb62c334975aebeb19")
                    && ScopedTransformOwners.matchesPhysical(MATRIX_CRAFTER, ACO_OWNERS, Set.of(
                    PLUS_ACCESSOR, "ae2_crafting_optimizer.mixins.json:ExtendedAeAssemblerMatrixCrafterCacheMixin",
                    "ae2_crafting_optimizer.mixins.json:ExtendedAeMatrixAwakeThreadsMixin"));
        }
    }

    private static final class PlusOwner {
        private static final Set<String> ACCESSOR = Set.of(
                "ae2_crafting_optimizer.mixins.json:ExtendedAePlusMatrixWakeMaskMixin");
        private static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical(
                MATRIX_PLUS_CRAFTER, ACCESSOR, ACCESSOR);
    }

    private static final class QuantumOwner {
        private static final String TEMPLATE = "ae2_crafting_optimizer.mixins.json:InsaneAeFixedTemplateMixin";
        private static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical(
                "jp.main.taikun.insaneae.quantum.QuantumBulkCrafting", Set.of(TEMPLATE),
                Set.of(TEMPLATE, "ae2_crafting_optimizer.mixins.json:InsaneAeBulkProviderScanMixin"));
    }

    private static final class RouteOwner {
        private static final String TARGET = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderTargetCache";
        private static final String ADAPTER = TARGET + "$1";
        private static final String COMPOSITE = "appeng.me.storage.CompositeStorage";
        private static final boolean VERIFIED = OptionalAddonMixinContracts.matchesClass("advanced_ae",
                TARGET.replace('.', '/') + ".class",
                "2d6a8f26c14f4275316f15fa824bfd553410f258064ceccd13d3c4040803dab6")
                && ScopedTransformOwners.matchesSingleWovenMixin(TARGET,
                        "ae2_crafting_optimizer.mixins.json:AdvancedAeDirectionalTargetCacheMixin");
        private static final boolean NATIVE_ORDINARY_STORAGE = verifyOrdinaryStorage();

        private static boolean verifyOrdinaryStorage() {
            if (!VERIFIED || !OptionalAddonMixinContracts.matchesClass("advanced_ae",
                    ADAPTER.replace('.', '/') + ".class",
                    "d29849e7e82e04ea93ed356a59bd872a98d9b51aad91193a17ac44032e505a2e")
                    || !OptionalAddonMixinContracts.matchesClass("ae2", COMPOSITE.replace('.', '/') + ".class",
                    "8823a1827bd0dfddb3c7093e15f614864d9838688c842f0ea9279f62984218c9")) return false;
            try {
                var loader = AdvancedAeDirectionalTargetStorage.class.getClassLoader();
                Class.forName(ADAPTER, false, loader);
                Class.forName(COMPOSITE, false, loader);
            } catch (ClassNotFoundException | LinkageError unavailable) {
                return false;
            }
            // The adapter's marker only exposes the storage and source held by the native insert method.
            return ScopedTransformOwners.matchesSingleWovenMixin(ADAPTER,
                            "ae2_crafting_optimizer.mixins.json:ReceiptTargetMixin")
                    && ScopedTransformOwners.matchesPhysical(COMPOSITE, Set.of(), Set.of(
                            "ae2_crafting_optimizer.mixins.json:ReceiptCompositeMixin",
                            "ae2_crafting_optimizer.mixins.json:CompositeStoragePublicationMixin"));
        }
    }
}

