package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import java.util.function.Supplier;
import mekanism.common.capabilities.holder.slot.InventorySlotHelper;
import mekanism.common.tile.base.TileEntityMekanism;
import mekanism.common.tile.component.TileComponentConfig;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = {"mekanism.common.tile.factory.TileEntityFactory",
        "com.jerry.mekanism_extras.common.tile.factory.TileEntityExtraFactory"}, remap = false)
public abstract class MekanismNativeSlotFactoryMixin {
    @Redirect(method = "getInitialInventory", at = @At(value = "INVOKE", target =
            "Lmekanism/common/capabilities/holder/slot/InventorySlotHelper;forSideWithConfig("
                    + "Ljava/util/function/Supplier;Ljava/util/function/Supplier;)"
                    + "Lmekanism/common/capabilities/holder/slot/InventorySlotHelper;"), require = 1, allow = 1)
    private InventorySlotHelper aco$bindFactoryFacing(Supplier<Direction> facing, Supplier<TileComponentConfig> config) {
        return InventorySlotHelper.forSideWithConfig(
                new MekanismNativeSlotAccess.FactoryFacing((TileEntityMekanism) (Object) this, facing), config);
    }
}
