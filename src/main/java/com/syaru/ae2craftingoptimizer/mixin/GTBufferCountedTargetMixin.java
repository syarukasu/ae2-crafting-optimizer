package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine;
import com.google.common.collect.BiMap;
import com.google.common.collect.HashBiMap;
import com.syaru.ae2craftingoptimizer.access.CountedPatternBufferSlot;
import com.syaru.ae2craftingoptimizer.access.OrdinaryWaveReceiver;
import com.syaru.ae2craftingoptimizer.optimization.CountedNativeContracts;
import com.syaru.ae2craftingoptimizer.integration.GtThunderboltBridge;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.api.batch.CountedPatternBatchTarget;
import com.syaru.ae2craftingoptimizer.optimization.GTCountedInputPush;
import com.syaru.ae2craftingoptimizer.optimization.GtReceiverProgram;
import com.syaru.ae2craftingoptimizer.optimization.GtInputAdmission;
import java.math.BigInteger;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine", remap = false)
public abstract class GTBufferCountedTargetMixin implements CountedPatternBatchTarget, GtThunderboltBridge.Buffer,
        OrdinaryWaveReceiver {
    @Shadow @Final private BiMap<IPatternDetails, ?> detailsSlotMap;
    @Shadow private boolean checkInput(KeyCounter[] inputs) { throw new AssertionError(); }
    @Unique private Object aco$batchView;
    @Unique private GtReceiverProgram aco$receiverProgram;
    @Unique private boolean aco$pushingValidatedSlot;
    @Unique private static final boolean aco$oldSingleBatch = Boolean.getBoolean("aco.measure.thunderboltGtBufferBatch");

    @Inject(method = "pushPattern", at = @At(value = "FIELD", ordinal = 0, target =
            "Lcom/gregtechceu/gtceu/integration/ae2/machine/MEPatternBufferPartMachine;detailsSlotMap:Lcom/google/common/collect/BiMap;"),
            cancellable = true, require = 1, allow = 1)
    private void aco$pushToValidatedSlot(IPatternDetails pattern, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        // Formation and grid activity have already been evaluated by GT.
        if (aco$pushingValidatedSlot || !GtInputAdmission.enabled(getClass())
                || detailsSlotMap.getClass() != HashBiMap.class || !GtInputAdmission.canBypassDuplicateLookup(pattern)) return;
        if (!(detailsSlotMap.get(pattern) instanceof MEPatternBufferPartMachine.InternalSlot slot)
                || slot.getClass() != MEPatternBufferPartMachine.InternalSlot.class
                || !GtInputAdmission.confirms(inputs)) return;
        aco$pushingValidatedSlot = true;
        try {
            slot.pushPattern(pattern, inputs);
            cir.setReturnValue(true);
        } finally {
            aco$pushingValidatedSlot = false;
        }
    }

    @Inject(method = "checkInput", at = @At("HEAD"), cancellable = true, require = 1, allow = 1)
    private void aco$admitNativeItemAndFluidRows(KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        if (GtInputAdmission.enabled(getClass()) && GtInputAdmission.confirms(inputs)) {
            cir.setReturnValue(true);
        }
    }

    @Unique private GtReceiverProgram aco$compileReceiver(IPatternDetails pattern) {
        return aco$receiverProgram = GtReceiverProgram.compile(pattern, aco$receiverProgram, 1);
    }

    @Unique
    private static AEItemKey aco$batchMaterial(IPatternDetails pattern) {
        if (pattern == null || pattern.getClass() != AEProcessingPattern.class) return null;
        var inputs = pattern.getInputs();
        if (inputs.length != 1) return null;
        var alternatives = inputs[0].getPossibleInputs();
        if (alternatives.length != 1 || alternatives[0] == null || alternatives[0].amount() != 1
                || !(alternatives[0].what() instanceof AEItemKey item) || item.hasTag()
                || item.getItem().getClass() != Item.class) return null;
        return item;
    }

    @Unique
    private CountedPatternBufferSlot aco$liveBatchSlot(IPatternDetails pattern) {
        var machine = (MEPatternBufferPartMachine) (Object) this;
        if (machine.getClass() != MEPatternBufferPartMachine.class
                || !(machine.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !machine.isFormed() || !machine.getMainNode().isActive()) return null;
        return detailsSlotMap.get(pattern) instanceof CountedPatternBufferSlot slot ? slot : null;
    }

    @Override public Object aco$batchView() {
        if (aco$batchView == null) aco$batchView = GtThunderboltBridge.view(this);
        return aco$batchView;
    }

    @Override public long aco$batchCapacity(IPatternDetails pattern) {
        var key = aco$oldSingleBatch ? aco$batchMaterial(pattern) : null;
        var program = key == null ? aco$compileReceiver(pattern) : null;
        if (program != null) {
            var slot = aco$liveBatchSlot(pattern);
            if (slot == null || !slot.aco$canUseReceiverProgram()) return 0;
            return slot.aco$receiverProgramCapacity(program);
        }
        if (key == null) return 0;
        var material = key.toStack();
        var slot = aco$liveBatchSlot(pattern);
        if (slot == null) return 0;
        long capacity = slot.aco$batchItemCapacity(material, pattern.getInputs()[0].getMultiplier());
        return capacity >= 2 ? capacity : 0;
    }

    /** Thunderbolt supplies exactly one extracted copy and expects unaccepted copies back. */
    @Override public long aco$pushBatch(IPatternDetails pattern, KeyCounter[] single, long offered) {
        var key = aco$oldSingleBatch ? aco$batchMaterial(pattern) : null;
        var program = key == null ? aco$compileReceiver(pattern) : null;
        if (program != null) {
            if (offered <= 0 || !program.matchesExtracted(single)
                    || !GtInputAdmission.confirmsProgramTypes(getClass(), program) && !checkInput(single)) return offered;
            var slot = aco$liveBatchSlot(pattern);
            if (slot == null || !slot.aco$canUseReceiverProgram()) return offered;
            var prepared = program.prepare();
            if (!program.matches(pattern) || !program.matchesExtracted(single) || aco$liveBatchSlot(pattern) != slot) return offered;
            long accepted = slot.aco$acceptReceiverProgram(prepared, offered);
            if (accepted > 0 && InfinityRefreshTrace.TICKS > 0) {
                var scope = program.size() == 1 ? "craft.gtSingleInput" : "craft.gtMultiInput";
                InfinityRefreshTrace.count(scope + ".acceptedPushes", 1);
                InfinityRefreshTrace.count(scope + ".acceptedExecutions", accepted);
            }
            return offered - accepted;
        }
        if (offered <= 0 || key == null || single == null || single.length != 1 || single[0] == null
                || single[0].getClass() != KeyCounter.class) return offered;
        long units = pattern.getInputs()[0].getMultiplier();
        if (units <= 0 || !aco$matchesSingle(single[0], key, units) || !checkInput(single)) return offered;
        var material = key.toStack();
        // Conversion and installed input validation may run owner callbacks. Recheck the
        // actual inputs and route before any physical write.
        if (aco$batchMaterial(pattern) != key || pattern.getInputs()[0].getMultiplier() != units
                || single[0] == null || single[0].getClass() != KeyCounter.class
                || !aco$matchesSingle(single[0], key, units)) return offered;
        var slot = aco$liveBatchSlot(pattern);
        if (slot == null) return offered;
        return offered - slot.aco$acceptBatchItem(material, units, offered);
    }

    @Unique
    private static boolean aco$matchesSingle(KeyCounter counter, AEItemKey key, long units) {
        var iterator = counter.iterator();
        if (!iterator.hasNext()) return false;
        var row = iterator.next();
        return row.getKey().equals(key) && row.getLongValue() == units && !iterator.hasNext();
    }

    @Override public boolean aco$supportsCountedPattern(IPatternDetails pattern) {
        // Issue #161: subclasses may change acceptance or retain inputs; require the audited provider.
        return getClass().getName().equals("com.gregtechceu.gtceu.integration.ae2.machine.MEPatternBufferPartMachine")
                && (pattern.getClass() == AEProcessingPattern.class
                        || CountedNativeContracts.usesDefaultInputPush(pattern));
    }

    @Override public long aco$countedExecutionLimit(IPatternDetails pattern, Map<AEKey, BigInteger> inputs, long offered) {
        if (!aco$supportsCountedPattern(pattern) || !GTCountedInputPush.supported(pattern)) return -1;
        var slot = detailsSlotMap.get(pattern);
        return slot instanceof CountedPatternBufferSlot counted ? counted.aco$countedHeadroom(inputs, offered) : -1;
    }

    @Override public boolean aco$canCombineOrdinaryDelivery(IPatternDetails pattern) {
        if (!GtInputAdmission.enabledForWaves(getClass()) || aco$compileReceiver(pattern) == null) return false;
        var slot = aco$liveBatchSlot(pattern);
        return slot != null && slot.aco$canUseReceiverProgram();
    }

    @Override
    public Reservation aco$prepareOrdinaryWaves(IPatternDetails pattern) {
        if (!GtInputAdmission.enabledForWaves(getClass())) return null;
        var program = aco$compileReceiver(pattern);
        var slot = aco$liveBatchSlot(pattern);
        if (program == null || slot == null) return null;
        var write = slot.aco$stageOrdinaryWaves(program);
        if (write == null) return null;
        return new Reservation(program, slot, write.capacity(),
                () -> aco$liveBatchSlot(pattern) == slot && slot.aco$canUseReceiverProgram()
                        && program.matches(pattern) && write.isCurrent(),
                waves -> {
                    write.commit(waves);
                    slot.aco$finishOrdinaryWaves();
                });
    }
}
