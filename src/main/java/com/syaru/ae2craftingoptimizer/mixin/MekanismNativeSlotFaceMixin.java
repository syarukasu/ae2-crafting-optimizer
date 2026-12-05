package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.MekanismNativeSlotDispatchRewrite;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismFactoryFacingOwnership;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismFaceSlots;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import java.util.List;
import java.util.function.Supplier;
import mekanism.api.inventory.IInventorySlot;
import mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder;
import mekanism.common.tile.base.TileEntityMekanism;
import mekanism.common.tile.component.config.slot.InventorySlotInfo;
import mekanism.common.tile.component.config.slot.ISlotInfo;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.holder.ConfigHolder", remap = false)
public abstract class MekanismNativeSlotFaceMixin implements MekanismNativeSlotAccess.Face {
    @Shadow public abstract boolean canInsert(Direction side);
    @Shadow @Final private static ISlotInfo NO_CONFIG;
    @Shadow @Final private Supplier<Direction> facingSupplier;
    @Shadow @Final protected List<IInventorySlot> slots;
    @Shadow private ISlotInfo getSlotInfo(Direction side) { throw new AssertionError(); }

    @Unique
    private Object aco$readCachedFactoryInfo(Direction side, Direction liveDirection) {
        return MekanismFaceSlots.MISS;
    }

    @Override
    public IInventorySlot aco$selectInputSlot(Direction side, int index) {
        if (!canInsert(side)) return null;
        // The permission callback can change the facing or invalidate this face.
        // Keep the live native slot selection after that callback.
        return MekanismNativeSlotAccess.inputSlot((ConfigInventorySlotHolder) (Object) this, side, index);
    }

    @Override
    public List<IInventorySlot> aco$directInputSlots(Direction side) {
        var info = getSlotInfo(side);
        if (info == NO_CONFIG) return slots;
        if (info == null) return List.of();
        if (info.getClass() != InventorySlotInfo.class) return null;
        return info.canInput() ? ((InventorySlotInfo) info).getSlots() : List.of();
    }

    @Override
    public Object aco$tryFactoryInputSlot(TileEntityMekanism tile, Direction side, int index) {
        if (side == null || ((Object) this).getClass() != ConfigInventorySlotHolder.class
                || !(facingSupplier instanceof MekanismNativeSlotAccess.FactoryFacing facing) || facing.factory() != tile
                || !(tile instanceof MekanismNativeSlotAccess.Receiver receiver)
                || !MekanismFactoryFacingOwnership.verified(tile.getClass()) || !tile.isDirectional()) {
            return MekanismNativeSlotAccess.USE_NATIVE_PERMISSION;
        }

        var direction = receiver.aco$cachedDirection();
        if (direction == null) return MekanismNativeSlotAccess.USE_NATIVE_PERMISSION;
        // Read the holder's live cache, which is cleared by Mekanism's original side-change listener.
        var cached = MekanismNativeSlotDispatchRewrite.hasNativeWarmDirection()
                ? aco$readCachedFactoryInfo(side, direction) : MekanismFaceSlots.MISS;
        var info = cached == MekanismFaceSlots.MISS ? getSlotInfo(side) : (ISlotInfo) cached;
        // This is the same permission test as canInsert, including custom slot-info callbacks.
        if (info == null || info != NO_CONFIG && !info.canInput()) return null;
        if (receiver.aco$cachedDirection() == direction) {
            if (info == NO_CONFIG) return MekanismNativeSlotAccess.slotAt(slots, index);
            if (info.getClass() == InventorySlotInfo.class) {
                return MekanismNativeSlotAccess.slotAt(((InventorySlotInfo) info).getSlots(), index);
            }
        }
        // Permission has already run. A dynamic slot or facing change needs the native second read.
        return MekanismNativeSlotAccess.inputSlot((ConfigInventorySlotHolder) (Object) this, side, index);
    }
}
