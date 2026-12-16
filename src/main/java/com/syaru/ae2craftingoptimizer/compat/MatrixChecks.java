package com.syaru.ae2craftingoptimizer.compat;

import java.util.List;

/**
 * Audited members of the ExtendedAE assembler matrix batch push ({@link MatrixBatch}), all or nothing per
 * implementation: the mixins of one implementation share one list, so they apply together or not at all.
 * <ul>
 *   <li>Pre-cache ({@code MatrixBatchMixin} and its views): ExtendedAE 1.4.12, whose matrix slices equal the
 *       pack's 1.4.15 ({@code MatrixInputsMixin}'s fingerprints match both), and AE2 15.4.10: the push path,
 *       the grid's change event ({@code recalculatePlan} only sets {@code reboot} while {@code forcePlan}
 *       holds) and the idempotent save. {@code AEBaseBlockEntity.saveChanges} names Minecraft members, so it
 *       has two audited fingerprints: the build Gradle resolves (Mojang names) and the release jar packs load
 *       (SRG names, GitHub and CurseForge 15.4.10; AE2 UELM 15.5.0 to 15.5.10 leave this class unchanged).</li>
 *   <li>Native cache ({@code MatrixNativeBatchMixin}): ExtendedAE 1.4.18, whose cached grid fill never reads
 *       the inputs and whose uncached fill consumes them whole.</li>
 * </ul>
 * Another audited build adds its fingerprint to the slice it matches (see {@link CompatSlice}).
 */
final class MatrixChecks {
    private static final String ROOT = "com/glodblock/github/extendedae/";
    private static final String MATRIX = ROOT + "common/tileentities/matrix/";
    private static final List<CompatSlice> PRE_CACHE = List.of(
            new CompatSlice(MATRIX + "TileAssemblerMatrixPattern", "pushPattern patterns",
                    "5db9987861b0f3c8480ac69fbd1c48fd70bbb132302a0d9eadcb210dd1ed74e9"),
            new CompatSlice(MATRIX + "TileAssemblerMatrixBase", "isFormed getCluster cluster saveChanges",
                    "441bb84d5ca5a20c2d42f5dac180001cf7d3a3a5c6505c5a6e56601ebfa3efca"),
            new CompatSlice(MATRIX + "TileAssemblerMatrixFunction", "saveChanges isFormed getCluster",
                    "3bc21c51edeea8ac9c96ac89989d8b7e1822412dfe39773931dd32afc8620b27"),
            new CompatSlice(ROOT + "common/me/matrix/ClusterAssemblerMatrix",
                    "pushCraftingJob getAvailableCrafter updateCrafter addCrafter availableCrafters busyCrafters "
                            + "crafterStatusCache",
                    "df4a9e5df3f9925b26884b4ce57d2900911d2d8c531b74c700df0181565a9010"),
            new CompatSlice(MATRIX + "TileAssemblerMatrixCrafter", "pushJob threads onChangeInventory saveChanges usedThread",
                    "c5c2553b40257c0078bd415563c1e80bff8a9cb6d088e7eaff318c13825ab037"),
            new CompatSlice(ROOT + "common/me/CraftingThread",
                    "acceptJob fillGrid recalculatePlan updateSleepiness saveChanges getInternalInventory hasMats "
                            + "canPush myPattern gridInv myPlan forcePlan pushDirection reboot isAwake",
                    "3baba5bf9bce828272f70989b448b03b152ab045305d8baf89e3e77598f58d10"),
            new CompatSlice(ROOT + "common/me/CraftingMatrixThread",
                    "acceptJob fillGrid recalculatePlan updateSleepiness saveChanges getInternalInventory hasMats canPush",
                    "ce13454628f3f7e99130903e508cd15b56e9e49bba8efb3cfb113cd90d135fb5"),
            new CompatSlice("appeng/util/inv/AppEngInternalInventory",
                    "setItemDirect notifyContentsChanged onContentsChanged eventsEnabled isEmpty stacks "
                            + "notifyingChanges host",
                    "0a9fbb242939e263c91f7000d97eca19a286da2030c6deff3c9ade0d813374c7"),
            new CompatSlice("appeng/blockentity/AEBaseBlockEntity", "saveChanges setChangedQueued",
                    "14e0cc6c055629a5540e117192c13761c398e222d49231dc5ba6f066192561c7",
                    "2cfdc27848e173474bffb29de1d15cbcf94bb2c9223bafc65333c5b3295682ba"));
    private static final List<CompatSlice> NATIVE = List.of(
            new CompatSlice(MATRIX + "TileAssemblerMatrixPattern", "pushPattern",
                    "70efe8109f925a50a41dd94317f42153c99108c15d2e7a7c1fad86f8bff42b2a"),
            new CompatSlice(ROOT + "common/me/matrix/ClusterAssemblerMatrix", "pushCraftingJob getAvailableCrafter",
                    "36d41ae064e54037dfe53ec68c3689601b59afdf96771e3499df2a139c28cd36"),
            new CompatSlice(MATRIX + "TileAssemblerMatrixCrafter", "pushJob",
                    "b4d267b8a3104b3593e9168f90c7fa3494f05fa6dda324476d8a695ad599f1cb"),
            new CompatSlice(ROOT + "common/me/CraftingThread", "acceptJob fillGrid",
                    "ddceeaf3e8b42330d3c101dc8e61c373a6ea7b4187b41cf60108be150e0e04ee"),
            new CompatSlice(ROOT + "common/me/CraftingMatrixThread", "fillGrid fillGridFromArray makeResult LRU",
                    "f98dc514915f43d5eefe28f591b10ef3d958f46837ae809b55e26f12c8919e70"),
            new CompatSlice(ROOT + "util/SingleThreadLRU", "get put",
                    "f4e89b5b4204ce72f06eaf58f6133d2e8d8e3e07f54a9a74b49c139926563770"));
    /** The mixins of the pre-cache batch: they apply together or not at all. */
    static final List<String> PRE_CACHE_MIXINS =
            List.of("MatrixBatchMixin", "MatrixClusterMixin", "MatrixCrafterMixin", "MatrixThreadMixin");
    /** The mixin of the cached batch. */
    static final String NATIVE_MIXIN = "MatrixNativeBatchMixin";

    private MatrixChecks() {
    }

    /** The slices of matrix batch mixin {@code mixin}; empty for any other name. */
    static List<CompatSlice> of(String mixin) {
        if (PRE_CACHE_MIXINS.contains(mixin)) {
            return PRE_CACHE;
        }
        return NATIVE_MIXIN.equals(mixin) ? NATIVE : List.of();
    }
}
