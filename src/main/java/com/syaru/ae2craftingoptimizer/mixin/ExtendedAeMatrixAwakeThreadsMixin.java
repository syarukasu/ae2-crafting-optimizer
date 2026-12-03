package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.inventories.InternalInventory;
import com.syaru.ae2craftingoptimizer.access.MatrixPlusWakeMaskAccess;
import com.syaru.ae2craftingoptimizer.integration.ExecutionRouteOwners;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.AssemblerMatrixInventoryRoutes;
import java.lang.invoke.MethodHandles;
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
        if (!OrderedExecutionFeatures.crafting() || !ExecutionRouteOwners.matrixLanes()
                || !((Object) this instanceof BlockEntity host)
                || !(host.getLevel() instanceof ServerLevel server) || !server.getServer().isSameThread()) return index;
        String type = getClass().getName();
        if (!ACO$CRAFTER.equals(type) && !(ACO$PLUS_CRAFTER.equals(type) && ExecutionRouteOwners.plusLanes())) return index;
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
        if (!OrderedExecutionFeatures.crafting() || !ExecutionRouteOwners.matrixLanes()) return index;
        String type = getClass().getName();
        if (ACO$CRAFTER.equals(type)) return aco$nextAwakeLane(index, states & 0xff, 8);
        if (ACO$PLUS_CRAFTER.equals(type) && this instanceof MatrixPlusWakeMaskAccess plus
                && ExecutionRouteOwners.plusLanes()) {
            return aco$nextAwakeLane(index, plus.aco$matrixPlusWakeMask(), 32);
        }
        return index;
    }

    @Unique
    private static int aco$nextAwakeLane(int index, int mask, int laneCount) {
        if (index >= laneCount) return index;
        return Math.min(laneCount, Integer.numberOfTrailingZeros(mask >>> index) + index);
    }


}
