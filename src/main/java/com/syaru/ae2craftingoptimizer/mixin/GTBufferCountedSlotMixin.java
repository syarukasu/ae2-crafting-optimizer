package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.optimization.GTCountedInputPush;
import com.syaru.ae2craftingoptimizer.optimization.GtReceiverProgram;
import com.syaru.ae2craftingoptimizer.optimization.GtReceiverRows;
import com.syaru.ae2craftingoptimizer.access.CountedPatternBufferSlot;
import com.syaru.ae2craftingoptimizer.access.SharedPatternBufferAmounts;
import com.syaru.ae2craftingoptimizer.integration.GtThunderboltBridge;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenCustomHashMap;
import it.unimi.dsi.fastutil.objects.Object2LongOpenHashMap;
import java.math.BigInteger;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.fluids.FluidStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine$InternalSlot", remap = false)
public abstract class GTBufferCountedSlotMixin implements CountedPatternBufferSlot, SharedPatternBufferAmounts {
    @Redirect(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lappeng/api/crafting/IPatternDetails;pushInputsToExternalInventory([Lappeng/api/stacks/KeyCounter;Lappeng/api/crafting/IPatternDetails$PatternInputSink;)V"),
            require = 1)
    private void aco$pushCountedInputs(IPatternDetails pattern, KeyCounter[] inputs,
            IPatternDetails.PatternInputSink sink) {
        GTCountedInputPush.toSlot(pattern, inputs, sink);
    }

    @Unique private boolean aco$itemTotalValid;
    @Unique private boolean aco$fluidTotalValid;
    @Unique private double aco$itemTotal;
    @Unique private double aco$fluidTotal;

    @Inject(method = "onContentsChanged", at = {@At("HEAD"), @At("RETURN")}, require = 1)
    private void aco$invalidateSharedTotals(CallbackInfo ci) {
        aco$itemTotalValid = false;
        aco$fluidTotalValid = false;
    }

    @Inject(method = "deserializeNBT(Lnet/minecraft/nbt/CompoundTag;)V",
            at = {@At("HEAD"), @At("RETURN")}, require = 1)
    private void aco$invalidateLoadedTotals(net.minecraft.nbt.CompoundTag tag, CallbackInfo ci) {
        aco$itemTotalValid = false;
        aco$fluidTotalValid = false;
    }

    @Override public double aco$totalItemAmount() {
        if (!aco$itemTotalValid) {
            aco$itemTotal = aco$sumPositiveCounts(itemInventory, ItemStack::isEmpty);
            aco$itemTotalValid = true;
        }
        return aco$itemTotal;
    }

    @Override public double aco$totalFluidAmount() {
        if (!aco$fluidTotalValid) {
            aco$fluidTotal = aco$sumPositiveCounts(fluidInventory, FluidStack::isEmpty);
            aco$fluidTotalValid = true;
        }
        return aco$fluidTotal;
    }

    @Unique
    private static <K> double aco$sumPositiveCounts(Object2LongMap<K> inventory, Predicate<K> isEmpty) {
        long subtotal = 0;
        BigInteger wide = null;
        // Accumulate exact long chunks and round only once, at the GT API boundary.
        for (var entry : inventory.object2LongEntrySet()) {
            long count = entry.getLongValue();
            if (count <= 0 || isEmpty.test(entry.getKey())) continue;
            if (count > Long.MAX_VALUE - subtotal) {
                var chunk = BigInteger.valueOf(subtotal);
                wide = wide == null ? chunk : wide.add(chunk);
                subtotal = 0;
            }
            subtotal += count;
        }
        return wide == null ? (double) subtotal : wide.add(BigInteger.valueOf(subtotal)).doubleValue();
    }

    @Shadow @Final private Object2LongOpenCustomHashMap<ItemStack> itemInventory;
    @Shadow @Final private Object2LongOpenHashMap<FluidStack> fluidInventory;
    @Shadow private Runnable onContentsChanged;
    @Shadow public abstract void onContentsChanged();
    @Unique private boolean aco$batchNoticeFault;
    @Unique private boolean aco$committingBatch;
    @Unique private Runnable aco$defaultReceiverNotice;

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void aco$bindDefaultReceiverNotice(CallbackInfo ci) {
        // The pinned GT constructor installs a native no-op. A replacement observer retains per-delivery behavior.
        aco$defaultReceiverNotice = onContentsChanged;
    }

    @Override public boolean aco$canUseReceiverProgram() {
        return !aco$batchNoticeFault && !aco$committingBatch && aco$defaultReceiverNotice != null
                && onContentsChanged == aco$defaultReceiverNotice && GtReceiverRows.ownsSlot(getClass())
                && GtReceiverRows.supported(itemInventory, fluidInventory);
    }

    @Override public long aco$receiverProgramCapacity(GtReceiverProgram offer) {
        return aco$canUseReceiverProgram() ? GtReceiverRows.capacity(offer, itemInventory, fluidInventory) : 0;
    }

    @Override public long aco$acceptReceiverProgram(GtReceiverProgram.Prepared offer, long offered) {
        if (!aco$canUseReceiverProgram()) return 0;
        aco$committingBatch = true;
        try {
            long accepted = GtReceiverRows.commit(offer, itemInventory, fluidInventory, offered);
            if (accepted > 0) aco$notifyCommittedBatch();
            return accepted;
        } finally {
            aco$committingBatch = false;
        }
    }

    @Override
    public GtReceiverRows.ResidentWrite aco$stageOrdinaryWaves(GtReceiverProgram offer) {
        return aco$canUseReceiverProgram() ? GtReceiverRows.stageResident(offer, itemInventory, fluidInventory) : null;
    }

    @Override
    public void aco$finishOrdinaryWaves() {
        aco$notifyCommittedBatch();
    }

    @Override public long aco$batchItemCapacity(ItemStack material, long units) {
        if (aco$batchNoticeFault || aco$committingBatch
                || itemInventory.getClass() != Object2LongOpenCustomHashMap.class
                || itemInventory.defaultReturnValue() != 0) return 0;
        return GtThunderboltBridge.accepted(itemInventory.getLong(material), units, Long.MAX_VALUE);
    }

    @Override public long aco$acceptBatchItem(ItemStack material, long units, long offered) {
        if (aco$batchNoticeFault || aco$committingBatch
                || itemInventory.getClass() != Object2LongOpenCustomHashMap.class
                || itemInventory.defaultReturnValue() != 0) return 0;
        aco$committingBatch = true;
        try {
            long present = itemInventory.getLong(material);
            long accepted = GtThunderboltBridge.accepted(present, units, offered);
            if (accepted == 0) return 0;
            // Updating one already present row is the receipt boundary. No stack conversion,
            // resizing or other material writes can happen after this assignment.
            itemInventory.put(material, present + units * accepted);
            aco$notifyCommittedBatch();
            return accepted;
        } finally {
            aco$committingBatch = false;
        }
    }

    @Unique
    private void aco$notifyCommittedBatch() {
        try {
            onContentsChanged();
        } catch (Throwable notificationError) {
            // Thunderbolt would refund on an exception. The physical delivery already owns these copies.
            aco$batchNoticeFault = true;
            try {
                System.getLogger("ACO.GTBatch").log(System.Logger.Level.ERROR,
                        "GT buffer accepted a batch but its change listener failed", notificationError);
            } catch (Throwable loggingError) {
                // The material receipt must still reach the source.
            }
        }
    }

    @Override public long aco$countedHeadroom(Map<AEKey, BigInteger> inputs, long offered) {
        if (offered < 0) return 0;
        for (var entry : inputs.entrySet()) {
            long stored;
            if (entry.getKey() instanceof AEItemKey item) stored = itemInventory.getLong(item.toStack());
            else if (entry.getKey() instanceof AEFluidKey fluid) stored = fluidInventory.getLong(fluid.toStack(1));
            else return 0;
            BigInteger required = entry.getValue();
            if (stored < 0 || required.signum() <= 0 || required.bitLength() > 63) return 0;
            long available = Long.MAX_VALUE - stored;
            offered = Math.min(offered, available / required.longValue());
        }
        return offered;
    }
}
