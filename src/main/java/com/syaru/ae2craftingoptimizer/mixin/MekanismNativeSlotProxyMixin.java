package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEItemKey;
import com.syaru.ae2craftingoptimizer.integration.MekanismIngressProfile;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismDirectIngress;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismNativeSlotAccess;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismPatternReceipt;
import com.syaru.ae2craftingoptimizer.optimization.DirectPushRouter;
import java.util.List;
import mekanism.api.Action;
import mekanism.api.inventory.IInventorySlot;
import mekanism.common.inventory.slot.BasicInventorySlot;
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
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "mekanism.common.capabilities.proxy.ProxyItemHandler", remap = false)
public abstract class MekanismNativeSlotProxyMixin
        implements MekanismPatternReceipt.Receiver, MekanismDirectIngress.Receiver, MekanismNativeSlotAccess.DirectSlots {
    @Unique private static final boolean ACO_LEGACY_SLOT_DISPATCH =
            Boolean.getBoolean("aco.measure.mekanismNativeSlotDispatch") || Boolean.getBoolean("aco.measure.ownedCraftingFlow");
    @Unique private ISidedItemHandler aco$slotInventory;
    @Unique private IHolder aco$slotHolder;
    @Unique private Direction aco$slotFace;
    @Unique private Thread aco$slotThread;
    @Unique private String aco$traceRefusal;
    @Unique private long aco$fullRejectedTick;
    @Unique private AEItemKey aco$fullRejectedKey;
    @Unique private ItemStack aco$fullWitness;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1, allow = 1)
    private void aco$captureSlotOwner(ISidedItemHandler inventory, Direction side, IHolder holder, CallbackInfo ci) {
        if (side != null && holder != null && holder.getClass() == ConfigInventorySlotHolder.class
                && inventory instanceof TileEntityMekanism && (Object) this instanceof ProxyItemHandler) {
            aco$slotInventory = inventory;
            aco$slotHolder = holder;
            aco$slotFace = side;
        } else if (MekanismPatternReceipt.TRACE) {
            aco$traceRefusal = "constructor inventory=" + aco$typeName(inventory)
                    + " holder=" + aco$typeName(holder) + " side=" + side;
        }
    }

    @Inject(method = "insertItem", at = @At("HEAD"), require = 1, allow = 1, cancellable = true)
    private void aco$insertThroughOwnedFace(int slot, ItemStack stack, boolean simulate,
            CallbackInfoReturnable<ItemStack> cir) {
        if (ACO_LEGACY_SLOT_DISPATCH) {
            if (!aco$ownsPatternReceipt()) return;
            var target = ((MekanismNativeSlotAccess.Face) aco$slotHolder).aco$selectInputSlot(aco$slotFace, slot);
            cir.setReturnValue(MekanismNativeSlotAccess.insertThroughOwnedSlot(target, stack, Action.get(!simulate)));
        } else {
            var target = aco$inspectionSlot(slot);
            if (target != MekanismNativeSlotAccess.USE_NATIVE_PERMISSION) {
                cir.setReturnValue(MekanismNativeSlotAccess.insertThroughOwnedSlot(
                        (IInventorySlot) target, stack, Action.get(!simulate)));
            }
        }
    }

    @Override
    public List<IInventorySlot> aco$liveInputSlots() {
        if (ACO_LEGACY_SLOT_DISPATCH || !aco$hasNativeSlotReader()
                || !(aco$slotHolder instanceof MekanismNativeSlotAccess.Face face)) return null;
        return face.aco$directInputSlots(aco$slotFace);
    }

    @Override
    public boolean aco$hasNativeSlotReader() {
        return !ACO_LEGACY_SLOT_DISPATCH && (aco$slotThread == Thread.currentThread()
                || DirectPushRouter.ENABLED && aco$slotThread == null && aco$slotHolder != null && aco$verifySlotOwner());
    }

    @Override
    public Object aco$inspectNativeSlot(int slot, ItemStack stack) {
        if (ACO_LEGACY_SLOT_DISPATCH) return MekanismPatternReceipt.Receiver.NATIVE_SLOT;
        var target = aco$inspectionSlot(slot);
        if (target == MekanismNativeSlotAccess.USE_NATIVE_PERMISSION && DirectPushRouter.ENABLED
                && aco$slotThread == Thread.currentThread()
                && aco$slotHolder instanceof MekanismNativeSlotAccess.Face face
                && OrderedExecutionFeatures.crafting()) {
            // The optional factory path declined before the holder permission callback.
            target = face.aco$selectInputSlot(aco$slotFace, slot);
        }
        if (target == MekanismNativeSlotAccess.USE_NATIVE_PERMISSION) return MekanismPatternReceipt.Receiver.NATIVE_SLOT;
        return MekanismNativeSlotAccess.insertThroughOwnedSlot((IInventorySlot) target, stack, Action.SIMULATE);
    }

    @Unique
    private Object aco$inspectionSlot(int slot) {
        if (aco$slotThread != Thread.currentThread() || !(aco$slotHolder instanceof MekanismNativeSlotAccess.Face face)
                || !OrderedExecutionFeatures.crafting()) return MekanismNativeSlotAccess.USE_NATIVE_PERMISSION;
        return face.aco$tryFactoryInputSlot((TileEntityMekanism) aco$slotInventory, aco$slotFace, slot);
    }

    @Redirect(method = "insertItem", at = @At(value = "INVOKE", target =
            "Lmekanism/api/inventory/ISidedItemHandler;insertItem("
                    + "ILnet/minecraft/world/item/ItemStack;Lnet/minecraft/core/Direction;"
                    + "Lmekanism/api/Action;)Lnet/minecraft/world/item/ItemStack;"), require = 0, allow = 1)
    private ItemStack aco$insertAfterNativePermission(ISidedItemHandler inventory, int slot, ItemStack stack,
            Direction side, Action action) {
        // The original supplier has already allowed this slot operation. Resolve its live
        // face now, even if a callback changed the configuration while testing permission.
        if (!ACO_LEGACY_SLOT_DISPATCH && aco$slotHolder != null && OrderedExecutionFeatures.crafting()
                && inventory == aco$slotInventory && side == aco$slotFace
                && (aco$slotThread != null || aco$verifySlotOwner())
                && aco$slotThread == Thread.currentThread()) {
            var target = MekanismNativeSlotAccess.inputSlot((ConfigInventorySlotHolder) aco$slotHolder, side, slot);
            return MekanismNativeSlotAccess.insertThroughOwnedSlot(target, stack, action);
        }
        return inventory.insertItem(slot, stack, side, action);
    }

    @Override public boolean aco$ownsPatternReceipt() {
        if (!ACO_LEGACY_SLOT_DISPATCH) return aco$ownsDirectIngress();
        return aco$slotHolder != null && (aco$slotThread != null || aco$verifySlotOwner())
                && aco$slotThread == Thread.currentThread();
    }

    @Override public boolean aco$directInput(AEItemKey key, long amount) {
        if (amount <= 0 || amount > Integer.MAX_VALUE || key.hasTag() || !key.equals(key.dropSecondary())
                || ACO_LEGACY_SLOT_DISPATCH || !aco$ownsPatternReceipt()
                || !(aco$slotHolder instanceof ConfigInventorySlotHolder holder)
                || !(aco$slotInventory instanceof TileEntityMekanism tile)
                || !MekanismIngressProfile.verified(tile.getClass())
                || !MekanismIngressProfile.verified(key.getItem().getClass())) return false;
        boolean factory = switch (tile.getClass().getName()) {
            case "mekanism.common.tile.factory.TileEntityItemStackToItemStackFactory",
                    "mekanism.common.tile.factory.TileEntityMetallurgicInfuserFactory",
                    "com.jerry.mekanism_extras.common.tile.factory.TileEntityItemStackToItemStackExtraFactory" -> true;
            default -> false;
        };
        if (!factory) return false;
        var slots = holder.getInventorySlots(aco$slotFace);
        if (slots.isEmpty()) return false;
        boolean occupiedSlots = MekanismIngressProfile.enabled("occupied");
        for (var slot : slots) {
            if (!MekanismIngressProfile.verified(slot.getClass()) || (!occupiedSlots && !slot.isEmpty())) return false;
        }
        return true;
    }

    @Unique
    private boolean aco$ownsDirectIngress() {
        // Revalidate the live server thread and manager. The legacy cached thread does not attest this path.
        return aco$slotHolder != null && ((Object) this).getClass() == ProxyItemHandler.class
                && aco$slotInventory instanceof TileEntityMekanism tile
                && tile.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()
                && !tile.isRemoved() && !level.dimension().location().getNamespace().equals("ae2machines")
                && MekanismIngressProfile.hasProof() && MekanismIngressProfile.verified(getClass())
                && aco$matchesSlotOwner(tile) && MekanismNativeSlotAccess.usesNativeInsert(tile.getClass());
    }

    @Override public boolean aco$stillFullThisTick(AEItemKey item) {
        if (item != aco$fullRejectedKey
                || !MekanismIngressProfile.enabled("fullWitness")
                || !aco$ownsDirectIngress()
                || aco$fullRejectedTick != ((TileEntityMekanism) aco$slotInventory).getLevel().getGameTime()) {
            return false;
        }
        if (aco$allInputSlotsFull(aco$fullWitness)) return true;
        aco$fullRejectedKey = null;
        aco$fullWitness = null;
        return false;
    }

    @Override public void aco$recordFullRejection(AEItemKey item) {
        if (!MekanismIngressProfile.enabled("fullWitness") || !aco$ownsDirectIngress()) return;
        var witness = item.toStack(1);
        if (witness.isEmpty() || !aco$allInputSlotsFull(witness)) return;
        aco$fullRejectedTick = ((TileEntityMekanism) aco$slotInventory).getLevel().getGameTime();
        aco$fullRejectedKey = item;
        aco$fullWitness = witness;
    }

    @Unique
    private boolean aco$allInputSlotsFull(ItemStack offered) {
        // getLimit and getCount must be pure in the reviewed fullWitness profile.
        var slots = ((ConfigInventorySlotHolder) aco$slotHolder).getInventorySlots(aco$slotFace);
        if (slots.isEmpty()) return false;
        for (var slot : slots) {
            if (!(slot instanceof BasicInventorySlot inventory)
                    || !MekanismIngressProfile.verified(slot.getClass())) return false;
            int limit = inventory.getLimit(offered);
            if (limit <= 0 || inventory.getCount() < limit) return false;
        }
        return true;
    }

    @Override public String aco$traceOwnerRefusal() {
        return aco$traceRefusal == null ? "thread mismatch" : aco$traceRefusal;
    }

    @Unique private static String aco$typeName(Object value) {
        return value == null ? "(absent)" : value.getClass().getName();
    }

    @Unique
    private boolean aco$matchesSlotOwner(TileEntityMekanism tile) {
        var manager = tile instanceof MekanismNativeSlotAccess.Receiver receiver
                ? receiver.aco$verifiedItemManager() : null;
        return manager != null && manager.getClass() == ItemHandlerManager.class
                && manager instanceof MekanismNativeSlotAccess.Manager access
                && access.aco$itemHolder() == aco$slotHolder && aco$slotHolder instanceof MekanismNativeSlotAccess.Face;
    }

    @Unique private boolean aco$verifySlotOwner() {
        var tile = (TileEntityMekanism) aco$slotInventory;
        if (((Object) this).getClass() != ProxyItemHandler.class || !(tile.getLevel() instanceof ServerLevel level)
                || !level.getServer().isSameThread()) {
            if (MekanismPatternReceipt.TRACE) aco$traceRefusal = "proxy/level/thread tile=" + aco$typeName(tile);
            return false;
        }
        var itemManager = tile instanceof MekanismNativeSlotAccess.Receiver receiver
                ? receiver.aco$verifiedItemManager() : null;
        if (itemManager == null || itemManager.getClass() != ItemHandlerManager.class
                || !(itemManager instanceof MekanismNativeSlotAccess.Manager manager)
                || manager.aco$itemHolder() != aco$slotHolder
                || !(aco$slotHolder instanceof MekanismNativeSlotAccess.Face)) {
            if (MekanismPatternReceipt.TRACE) aco$traceRefusal = "manager/holder tile=" + aco$typeName(tile)
                    + " manager=" + aco$typeName(itemManager) + " holder=" + aco$typeName(aco$slotHolder);
            aco$slotHolder = null;
            return false;
        }
        if (!MekanismNativeSlotAccess.usesNativeInsert(tile.getClass())) {
            if (MekanismPatternReceipt.TRACE) aco$traceRefusal = "insert implementation tile=" + aco$typeName(tile);
            aco$slotHolder = null;
            return false;
        }
        if (!MekanismPatternReceipt.verifiedSlotDispatch()) {
            if (MekanismPatternReceipt.TRACE) aco$traceRefusal = "mixin ownership tile=" + aco$typeName(tile);
            aco$slotHolder = null;
            return false;
        }
        aco$traceRefusal = null;
        aco$slotThread = Thread.currentThread();
        return true;
    }

}
