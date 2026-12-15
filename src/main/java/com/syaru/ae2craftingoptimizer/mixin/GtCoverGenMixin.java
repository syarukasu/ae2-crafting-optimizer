package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.compat.TargetUpdates;
import com.syaru.ae2craftingoptimizer.runtime.TargetStamp;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Push-target stamps ({@code TargetStamp}): a GTCEu cover placed or removed filters a side. */
@Pseudo
@Mixin(targets = "com.gregtechceu.gtceu.api.machine.MachineCoverContainer", remap = false)
public abstract class GtCoverGenMixin implements TargetUpdates {
    @Shadow
    public abstract Level getLevel();

    @Shadow
    public abstract BlockPos getPos();

    @Inject(method = "setCoverAtSide", at = @At("HEAD"), require = 1)
    private void aco$coverChanging(CallbackInfo ci) {
        TargetStamp.bump(getLevel(), getPos());
    }
}
