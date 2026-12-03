package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Pseudo
@Mixin(targets = "com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixCrafter", remap = false)
public abstract class ExtendedAeMatrixAwakeThreadsMixin {
    @Shadow private short states;

    @Unique private static final String ACO$CRAFTER =
            "com.glodblock.github.extendedae.common.tileentities.matrix.TileAssemblerMatrixCrafter";

    @ModifyVariable(
            method = "tickingRequest(Lappeng/api/networking/IGridNode;I)Lappeng/api/networking/ticking/TickRateModulation;",
            at = @At(value = "LOAD", ordinal = 0), index = 6, require = 1, allow = 1)
    private int aco$skipSleepingLanes(int index) {
        if (index >= 8 || !OrderedExecutionFeatures.crafting() || !ACO$CRAFTER.equals(getClass().getName())
                || !MatrixOwner.VERIFIED) return index;
        // The first load of the loop index is its bounds test. Read the native wake bits
        // at each visit so a callback can still wake a later lane in the current tick.
        return Math.min(8, Integer.numberOfTrailingZeros((states & 0xff) >>> index) + index);
    }

    private static final class MatrixOwner {
        private static final String BASE_THREAD = "com.glodblock.github.extendedae.common.me.CraftingThread";
        private static final String MATRIX_THREAD = "com.glodblock.github.extendedae.common.me.CraftingMatrixThread";
        private static final String INSANE_POWER = "insaneae.compat.mixins.json:compat.ExCraftingThreadMixin";
        private static final Set<String> ACO_OWNERS = Set.of(
                "ae2_crafting_optimizer.mixins.json:ExtendedAeAssemblerMatrixCrafterCacheMixin",
                "ae2_crafting_optimizer.mixins.json:ExtendedAeMatrixAwakeThreadsMixin");
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            if (!OptionalAddonMixinContracts.matchesClass("expatternprovider", BASE_THREAD.replace('.', '/') + ".class",
                    "440624d1074affa5ecd1b0c4ee6e01a91d2d656284b9e03eec364a4891896136")
                    || !OptionalAddonMixinContracts.matchesClass("expatternprovider", MATRIX_THREAD.replace('.', '/') + ".class",
                            "d54969c9b2f15fe2f91fc69234be77c1c4442e5d8e838a824e93660dc838c9dd")) return false;
            if (!ScopedTransformOwners.matchesPhysical(ACO$CRAFTER, ACO_OWNERS, ACO_OWNERS)
                    || !ScopedTransformOwners.matchesPhysical(MATRIX_THREAD, Set.of(), Set.of())) return false;
            if (ScopedTransformOwners.matchesPhysical(BASE_THREAD, Set.of(), Set.of())) return true;
            // The pinned InsaneAE hook only changes the argument to userPower.
            var power = Set.of(INSANE_POWER);
            return OptionalAddonMixinContracts.matchesClass("insaneae",
                            "jp/main/taikun/insaneae/mixin/compat/ExCraftingThreadMixin.class",
                            "1d243aacdc1c4e0f1f1d3576ccacb7851e811689208c8455fe2adce35909e48e")
                    && ScopedTransformOwners.matchesPhysical(BASE_THREAD, power, power);
        }
    }
}
