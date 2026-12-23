package cn.dancingsnow.neoecoae.mixins.ae2.crafting;

import appeng.crafting.execution.ExecutingCraftingJob;
import cn.dancingsnow.neoecoae.grid.crafting.execution.external.ECOExternalCpuJob;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Whether the player paused the job. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
@Mixin(value = ExecutingCraftingJob.class, remap = false)
public abstract class ExternalJobMixin implements ECOExternalCpuJob {
    @Unique
    private boolean eco$paused;

    @Override
    public boolean neoecoae$suspended() {
        return eco$paused;
    }

    @Override
    public void neoecoae$suspended(boolean suspended) {
        eco$paused = suspended;
    }
}
