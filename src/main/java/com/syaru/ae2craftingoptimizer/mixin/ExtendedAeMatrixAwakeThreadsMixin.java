package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.inventories.InternalInventory;
import com.syaru.ae2craftingoptimizer.access.MatrixPlusWakeMaskAccess;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.optimization.AssemblerMatrixInventoryRoutes;
import java.lang.invoke.MethodHandles;
import java.util.Set;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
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
    @Unique private static final String ACO$PLUS_CRAFTER =
            "com.extendedae_plus.content.matrix.CrafterCorePlusBlockEntity";
    @Unique private AssemblerMatrixInventoryRoutes aco$inventoryRoutes;

    @ModifyVariable(method = "onChangeInventory", at = @At(value = "LOAD", ordinal = 0),
            index = 5, require = 1, allow = 1)
    private int aco$routeInventoryChange(int index, InternalInventory inventory, int slot) {
        if (!OrderedExecutionFeatures.crafting() || !MatrixOwner.VERIFIED
                || !((Object) this instanceof BlockEntity host)
                || !(host.getLevel() instanceof ServerLevel server) || !server.getServer().isSameThread()) return index;
        String type = getClass().getName();
        if (!ACO$CRAFTER.equals(type) && !(ACO$PLUS_CRAFTER.equals(type) && PlusOwner.VERIFIED)) return index;
        if (aco$inventoryRoutes == null) {
            aco$inventoryRoutes = AssemblerMatrixInventoryRoutes.create(MethodHandles.lookup());
        }
        return aco$inventoryRoutes.firstLane(this, inventory, index);
    }

    @ModifyVariable(
            method = "tickingRequest(Lappeng/api/networking/IGridNode;I)Lappeng/api/networking/ticking/TickRateModulation;",
            at = @At(value = "LOAD", ordinal = 0), index = 6, require = 1, allow = 1)
    private int aco$skipSleepingLanes(int index) {
        // The first load of the loop index is its bounds test. Read the native wake bits
        // at each visit so a callback can still wake a later lane in the current tick.
        if (!OrderedExecutionFeatures.crafting() || !MatrixOwner.VERIFIED) return index;
        String type = getClass().getName();
        if (ACO$CRAFTER.equals(type)) return aco$nextAwakeLane(index, states & 0xff, 8);
        if (ACO$PLUS_CRAFTER.equals(type) && this instanceof MatrixPlusWakeMaskAccess plus
                && PlusOwner.VERIFIED) {
            return aco$nextAwakeLane(index, plus.aco$matrixPlusWakeMask(), 32);
        }
        return index;
    }

    @Unique
    private static int aco$nextAwakeLane(int index, int mask, int laneCount) {
        if (index >= laneCount) return index;
        return Math.min(laneCount, Integer.numberOfTrailingZeros(mask >>> index) + index);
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
            if (ScopedTransformOwners.matchesPhysical(ACO$CRAFTER, ACO_OWNERS, ACO_OWNERS)) return true;
            return OptionalAddonMixinContracts.matchesClass("extendedae_plus",
                    "com/extendedae_plus/mixin/extendedae/accessor/TileAssemblerMatrixCrafterAccessor.class",
                    "931d6255eb4c01b3fac51bbc6a644e23164b36e7531cfbeb62c334975aebeb19")
                    && ScopedTransformOwners.matchesPhysical(ACO$CRAFTER, ACO_OWNERS, Set.of(
                    PLUS_ACCESSOR, "ae2_crafting_optimizer.mixins.json:ExtendedAeAssemblerMatrixCrafterCacheMixin",
                    "ae2_crafting_optimizer.mixins.json:ExtendedAeMatrixAwakeThreadsMixin"));
        }
    }

    private static final class PlusOwner {
        private static final Set<String> ACCESSOR = Set.of(
                "ae2_crafting_optimizer.mixins.json:ExtendedAePlusMatrixWakeMaskMixin");
        private static final boolean VERIFIED = ScopedTransformOwners.matchesPhysical(
                ACO$PLUS_CRAFTER, ACCESSOR, ACCESSOR);
    }
}
