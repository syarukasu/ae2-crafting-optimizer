package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.api.JobAccess;
import com.syaru.ae2craftingoptimizer.unified.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.Fronts;
import com.syaru.ae2craftingoptimizer.unified.OwnJobs;
import com.syaru.ae2craftingoptimizer.unified.ShownLogic;
import com.syaru.ae2craftingoptimizer.unified.StandardFront;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Where another mod looks at an AE2 CPU's logic, the logic keeps AE2's own job while the v3 engine runs the craft ({@link
 * ShownLogic}): the engine takes a job over as {@code trySubmitJob} returns, the logic neither pushes for it nor takes its
 * arrivals, and AE2's {@code finishJob}, whoever calls it, ends the v3 job with it. Nothing here acts otherwise.
 */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class CraftingCpuLogicShownMixin implements ShownLogic {
    @Shadow
    private ExecutingCraftingJob job;

    @Shadow
    @Final
    private ListCraftingInventory inventory;

    @Unique
    private boolean aco$shown;

    @Shadow
    private void finishJob(boolean success) {
        throw new AssertionError();
    }

    @Override
    public boolean aco$shows() {
        return aco$shown;
    }

    @Override
    public void aco$shows(boolean shown) {
        aco$shown = shown;
    }

    @Shadow
    public abstract void getAllWaitingFor(Set<AEKey> out);

    @Shadow
    public abstract long getWaitingFor(AEKey key);

    @Override
    public ListCraftingInventory aco$inventory() {
        return inventory;
    }

    /** The logic answers as AE2 wrote it while it has no front: from the emptied job, then the other mods' hooks. */
    @Override
    public KeyCounter aco$aside() {
        FrontLogic logic = (FrontLogic) (Object) this;
        StandardFront front = logic.aco$front();
        logic.aco$front(null);
        try {
            Set<AEKey> keys = new ObjectOpenHashSet<>();
            getAllWaitingFor(keys);
            KeyCounter aside = new KeyCounter();
            for (AEKey key : keys) {
                aside.add(key, getWaitingFor(key));
            }
            return aside;
        } finally {
            logic.aco$front(front);
        }
    }

    @Override
    public JobAccess aco$held() {
        return (JobAccess) (Object) job;
    }

    @Override
    public void aco$finishHeld(boolean success) {
        finishJob(success);
    }

    @Inject(method = "trySubmitJob", at = @At("RETURN"), require = 1)
    private void aco$takeOver(IGrid grid, ICraftingPlan plan, IActionSource src, ICraftingRequester requester,
            CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        OwnJobs.submitted((FrontLogic) (Object) this, plan, cir.getReturnValue());
    }

    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$pushNothing(CallbackInfoReturnable<Integer> cir) {
        if (aco$shown) {
            cir.setReturnValue(0);
        }
    }

    @Inject(method = "insert", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$insertIntoV3(AEKey what, long amount, Actionable type, CallbackInfoReturnable<Long> cir) {
        long taken = aco$shown ? Fronts.insert((FrontLogic) (Object) this, what, amount, type) : 0L;
        if (taken > 0L) {
            cir.setReturnValue(taken);
        }
    }

    @Inject(method = "finishJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$finishV3(boolean success, CallbackInfo ci) {
        if (aco$shown && Fronts.finish((FrontLogic) (Object) this, success)) {
            ci.cancel();
        }
    }

    @Inject(method = "readFromNBT", at = @At("HEAD"), require = 1)
    private void aco$unpackShown(CompoundTag data, CallbackInfo ci) {
        Fronts.beforeLoad((FrontLogic) (Object) this, data);
    }
}
