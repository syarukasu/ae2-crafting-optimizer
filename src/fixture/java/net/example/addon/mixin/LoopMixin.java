package net.example.addon.mixin;

import appeng.api.networking.energy.IEnergyService;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.service.CraftingService;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An add-on that hands its own providers crafts from the head of AE2's push loop. */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class LoopMixin {
    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true)
    private void addon$bulk(int most, CraftingService service, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> pushed) {
        if (most < 0) {
            pushed.setReturnValue(0);
        }
    }
}
