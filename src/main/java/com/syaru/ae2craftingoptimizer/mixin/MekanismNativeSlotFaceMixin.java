package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import mekanism.api.inventory.IInventorySlot;
import mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.holder.ConfigHolder", remap = false)
public abstract class MekanismNativeSlotFaceMixin implements MekanismNativeSlotAccess.Face {
    @Shadow public abstract boolean canInsert(Direction side);

    @Override
    public IInventorySlot aco$selectInputSlot(Direction side, int index) {
        if (!canInsert(side)) return null;
        // The permission callback can change the facing or invalidate this face.
        // Keep the live native slot selection after that callback.
        var available = ((ConfigInventorySlotHolder) (Object) this).getInventorySlots(side);
        return index >= 0 && index < available.size() ? available.get(index) : null;
    }
}
