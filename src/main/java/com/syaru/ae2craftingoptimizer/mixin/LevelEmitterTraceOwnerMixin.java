package com.syaru.ae2craftingoptimizer.mixin;

import appeng.parts.automation.StorageLevelEmitterPart;
import com.syaru.ae2craftingoptimizer.diagnostics.LevelEmitterTrace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(targets = "appeng.parts.automation.StorageLevelEmitterPart$1", remap = false)
public interface LevelEmitterTraceOwnerMixin extends LevelEmitterTrace.EmitterOwner {
    @Override
    @Accessor(value = "this$0", remap = false)
    StorageLevelEmitterPart aco$emitter();
}
