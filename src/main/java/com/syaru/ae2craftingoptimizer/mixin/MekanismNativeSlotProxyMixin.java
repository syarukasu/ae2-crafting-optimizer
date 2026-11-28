package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import mekanism.api.Action;
import mekanism.api.AutomationType;
import mekanism.api.inventory.ISidedItemHandler;
import mekanism.common.capabilities.holder.IHolder;
import mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder;
import mekanism.common.capabilities.proxy.ProxyItemHandler;
import mekanism.common.capabilities.resolver.manager.ItemHandlerManager;
import mekanism.common.tile.base.TileEntityMekanism;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mixins;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.proxy.ProxyItemHandler", remap = false)
public abstract class MekanismNativeSlotProxyMixin implements MekanismPatternReceipt.Receiver {
    @Unique private ISidedItemHandler aco$slotInventory;
    @Unique private IHolder aco$slotHolder;
    @Unique private Direction aco$slotFace;
    @Unique private Thread aco$slotThread;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1)
    private void aco$captureSlotOwner(ISidedItemHandler inventory, Direction side, IHolder holder, CallbackInfo ci) {
        if (side != null && holder != null && holder.getClass() == ConfigInventorySlotHolder.class
                && inventory instanceof TileEntityMekanism && (Object) this instanceof ProxyItemHandler) {
            aco$slotInventory = inventory;
            aco$slotHolder = holder;
            aco$slotFace = side;
        }
    }

    @Inject(method = "insertItem", at = @At("HEAD"), require = 1, allow = 1, cancellable = true)
    private void aco$insertThroughOwnedFace(int slot, ItemStack stack, boolean simulate,
            CallbackInfoReturnable<ItemStack> cir) {
        if (!aco$ownsPatternReceipt()) return;
        var target = ((MekanismNativeSlotAccess.Face) aco$slotHolder).aco$selectInputSlot(aco$slotFace, slot);
        if (target == null) {
            cir.setReturnValue(stack);
            return;
        }
        cir.setReturnValue(target.insertItem(stack, Action.get(!simulate), AutomationType.EXTERNAL));
    }

    @Override public boolean aco$ownsPatternReceipt() {
        return aco$slotHolder != null && (aco$slotThread != null || aco$verifySlotOwner())
                && aco$slotThread == Thread.currentThread();
    }

    @Unique private boolean aco$verifySlotOwner() {
        var tile = (TileEntityMekanism) aco$slotInventory;
        if (((Object) this).getClass() != ProxyItemHandler.class || !(tile.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) return false;
        var itemManager = tile instanceof MekanismNativeSlotAccess.Receiver receiver
                ? receiver.aco$verifiedItemManager() : null;
        if (itemManager == null || itemManager.getClass() != ItemHandlerManager.class
                || !(itemManager instanceof MekanismNativeSlotAccess.Manager manager)
                || manager.aco$itemHolder() != aco$slotHolder
                || !(aco$slotHolder instanceof MekanismNativeSlotAccess.Face)
                || !MekanismNativeSlotAccess.usesNativeInsert(tile.getClass())
                || !aco$onlySlotMixin("mekanism.common.capabilities.proxy.ProxyItemHandler", "MekanismNativeSlotProxyMixin")
                || !aco$onlySlotMixin("mekanism.common.capabilities.resolver.manager.CapabilityHandlerManager", "MekanismNativeSlotManagerMixin")
                || !aco$ownsFace()
                || !Mixins.getMixinsForClass("mekanism.common.capabilities.resolver.manager.ItemHandlerManager").isEmpty()
                || !Mixins.getMixinsForClass("mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder").isEmpty()
                || !Mixins.getMixinsForClass("mekanism.api.inventory.IMekanismInventory").isEmpty()
                || !Mixins.getMixinsForClass("mekanism.common.capabilities.proxy.ProxyHandler").isEmpty()
                || !Mixins.getMixinsForClass("mekanism.common.tile.component.config.slot.BaseSlotInfo").isEmpty()
                || !Mixins.getMixinsForClass("mekanism.common.tile.component.config.slot.InventorySlotInfo").isEmpty()) {
            aco$slotHolder = null;
            return false;
        }
        aco$slotThread = Thread.currentThread();
        return true;
    }

    @Unique private static boolean aco$onlySlotMixin(String target, String expected) {
        var mixins = Mixins.getMixinsForClass(target);
        return mixins.size() == 1 && mixins.stream().allMatch(mixin ->
                mixin.getClassName().equals("com.syaru.ae2craftingoptimizer.mixin." + expected)
                && mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json"));
    }

    @Unique private static boolean aco$ownsFace() {
        var mixins = Mixins.getMixinsForClass("mekanism.common.capabilities.holder.ConfigHolder");
        if (mixins.isEmpty() || mixins.size() > 2) return false;
        return mixins.stream().allMatch(mixin ->
                mixin.getConfig().getName().equals("ae2_crafting_optimizer.mixins.json")
                && (mixin.getClassName().equals("com.syaru.ae2craftingoptimizer.mixin.MekanismNativeSlotFaceMixin")
                    || mixin.getClassName().equals("com.syaru.ae2craftingoptimizer.mixin.MekanismFaceSlotsMixin")));
    }
}
