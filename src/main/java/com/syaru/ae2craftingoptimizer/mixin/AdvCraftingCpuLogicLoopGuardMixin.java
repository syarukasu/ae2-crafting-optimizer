package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.energy.IEnergyService;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.hooks.ticking.TickHandler;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.runtime.PushRefusals;
import com.syaru.ae2craftingoptimizer.runtime.LoopGuard;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Watchdog guard ({@link LoopGuard}, {@link PushRefusals}) around the Advanced AE CPU's {@code executeCrafting}, for
 * the jobs the logic keeps itself (the slow path; standard crafts otherwise run on the v3 engine), without
 * redirecting any call inside it: the task loop's {@code Iterator.next()} and the
 * {@code ICraftingProvider.pushPattern} call stay as compiled, so other mods (AE2 Machines, Thunderbolt)
 * can still redirect or wrap them. Each pass runs as compiled with AE2's own {@code maxPatterns}.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvCraftingCpuLogicLoopGuardMixin {
    @Shadow
    @Final
    private ListCraftingInventory inventory;

    @Unique
    private final LoopGuard aco$gate = new LoopGuard();

    @Unique
    private final PushRefusals aco$refusals = new PushRefusals();

    @Inject(method = "executeCrafting", at = @At("HEAD"), require = 1)
    private void aco$passStart(int maxPatterns, CraftingService crafting, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        long tick = TickHandler.instance().getCurrentTick();
        aco$gate.begin(this, inventory, crafting::getProviders, tick);
        aco$refusals.begin(tick);
    }

    @Inject(method = "executeCrafting", at = @At("RETURN"), require = 1)
    private void aco$passEnd(int maxPatterns, CraftingService crafting, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        aco$gate.end();
    }

    /** The tick's passes are over: the provider steps owed for tasks left out of them are taken. */
    @Inject(method = "tickCraftingLogic", at = @At("RETURN"), require = 1)
    private void aco$tickEnd(IEnergyService energy, CraftingService crafting, CallbackInfo ci) {
        aco$gate.tickEnd();
    }
}
