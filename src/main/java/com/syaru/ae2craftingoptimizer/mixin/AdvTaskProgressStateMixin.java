package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.api.TaskState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** M4: task count and failure record of an Advanced AE crafting task. */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob$TaskProgress", remap = false)
public abstract class AdvTaskProgressStateMixin implements TaskState {
    @Shadow
    long value;

    @Unique
    private long aco$failedVersion;

    @Unique
    private long aco$failedTick;

    @Unique
    private long aco$dormantTick;

    @Override
    public long aco$value() {
        return value;
    }

    @Override
    public void aco$consume(long copies) {
        value -= copies;
    }

    @Override
    public long aco$failedVersion() {
        return aco$failedVersion;
    }

    @Override
    public long aco$failedTick() {
        return aco$failedTick;
    }

    @Override
    public void aco$markFailed(long versionPlusOne, long tick) {
        aco$failedVersion = versionPlusOne;
        aco$failedTick = tick;
    }

    @Override
    public long aco$dormantTick() {
        return aco$dormantTick;
    }

    @Override
    public void aco$markDormant(long tickPlusOne) {
        aco$dormantTick = tickPlusOne;
    }
}
