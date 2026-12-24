package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.hooks.ticking.TickHandler;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.unified.front.QuantumWaits;
import java.util.Set;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The crafting service hears what the ACO orders of the grid's Advanced AE quantum computers await, at the places
 * where Advanced AE's own {@code CraftingService} mixin reports its sub-CPUs' jobs ({@link QuantumWaits}): before the
 * service compares its last processed change (where Advanced AE ticks its sub-CPUs, and forces a recount when one of
 * them changed in this tick), in the recount before the watchers hear of it (where Advanced AE adds its sub-CPUs'
 * awaited keys), and in the service's count of a key (where Advanced AE adds its sub-CPUs'). Priority 1100 applies it
 * after Advanced AE's mixin (1000), so each hook runs after Advanced AE's at the same place and the count adds to its
 * result, held at {@code Long.MAX_VALUE} where it would not fit a long. One of the quantum computer's mixins: it applies with them or not at all ({@code AdvShapes.Cpu}).
 */
@Mixin(value = CraftingService.class, remap = false, priority = 1100)
public abstract class CraftingServiceQuantumWaitsMixin {
    @Shadow
    @Final
    private IGrid grid;

    @Shadow
    @Final
    private Set<AEKey> currentlyCrafting;

    @Shadow
    private long lastProcessedCraftingLogicChangeTick;

    @Inject(method = "onServerEndTick", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 0,
            target = "Lappeng/me/service/CraftingService;lastProcessedCraftingLogicChangeTick:J"), require = 1)
    private void aco$quantumTick(CallbackInfo ci) {
        if (QuantumWaits.tick(grid, TickHandler.instance().getCurrentTick())) {
            lastProcessedCraftingLogicChangeTick = -1L;
        }
    }

    @Inject(method = "onServerEndTick", at = @At(value = "FIELD", opcode = Opcodes.GETFIELD, ordinal = 0,
            target = "Lappeng/me/service/CraftingService;interests:Lcom/google/common/collect/Multimap;"), require = 1)
    private void aco$quantumRecount(CallbackInfo ci) {
        QuantumWaits.addAll(grid, currentlyCrafting);
    }

    @Inject(method = "getRequestedAmount", at = @At("RETURN"), cancellable = true, require = 1)
    private void aco$quantumRequested(AEKey what, CallbackInfoReturnable<Long> cir) {
        long orders = QuantumWaits.requested(grid, what);
        if (orders != 0L) {
            cir.setReturnValue(QuantumWaits.plus(cir.getReturnValue(), orders));
        }
    }
}
