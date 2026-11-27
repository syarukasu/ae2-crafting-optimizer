package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.service.CraftingService;
import com.syaru.ae2craftingoptimizer.access.KeyCounterPrimaryGroupsAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.optimization.CraftingInputReadiness;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvancedAeInputReadinessMixin {
    @Shadow private ExecutingCraftingJob job;
    @Shadow @Final private ListCraftingInventory inventory;
    @Unique private ExecutingCraftingJob aco$readinessJob;

    @Inject(method = "executeCrafting", at = @At("HEAD"), require = 1)
    private void aco$attachReadiness(int grant, CraftingService service, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        if (!(level instanceof ServerLevel server) || !server.getServer().isSameThread()
                || !(inventory instanceof CraftingInputReadiness.Inventory access)) return;
        var current = ACOConfig.nativeExecutionQueriesEnabled() ? job : null;
        if (aco$readinessJob == current) return;
        aco$readinessJob = current;
        access.aco$setReadiness(current != null && inventory.getClass() == ListCraftingInventory.class
                && (Object) inventory.list instanceof KeyCounterPrimaryGroupsAccess stock
                        ? new CraftingInputReadiness(stock) : null);
    }

    @Inject(method = "postChange", at = @At("HEAD"), require = 1)
    private void aco$invalidateInputReadiness(AEKey key, CallbackInfo ci) {
        if (inventory instanceof CraftingInputReadiness.Inventory access) {
            var readiness = access.aco$readiness();
            if (readiness != null) readiness.changed(key);
        }
    }

    @Inject(method = "finishJob", at = @At("HEAD"), require = 1)
    private void aco$releaseReadiness(boolean cancel, CallbackInfo ci) {
        aco$readinessJob = null;
        if (inventory instanceof CraftingInputReadiness.Inventory access) access.aco$setReadiness(null);
    }
}
