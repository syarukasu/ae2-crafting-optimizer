package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.compat.shape.TargetUpdates;
import com.syaru.ae2craftingoptimizer.runtime.target.TargetStamp;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Push-target stamps ({@code TargetStamp}): a GTCEu machine turning changes which side its handlers face. */
@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.api.machine.MetaMachine", remap = false)
public abstract class GtMachineGenMixin implements TargetUpdates {
    @Shadow
    public abstract Level getLevel();

    @Inject(method = {"setFrontFacing", "setUpwardsFacing"}, at = @At("HEAD"), require = 2)
    private void aco$facingChanging(CallbackInfo ci) {
        TargetStamp.bump(getLevel());
    }
}
