package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.hooks.ticking.TickHandler;
import appeng.me.service.CraftingService;
import appeng.crafting.inv.ListCraftingInventory;
import com.syaru.ae2craftingoptimizer.unified.FrontLogic;
import com.syaru.ae2craftingoptimizer.unified.Fronts;
import com.syaru.ae2craftingoptimizer.unified.OwnJob;
import com.syaru.ae2craftingoptimizer.unified.OwnJobs;
import com.syaru.ae2craftingoptimizer.unified.ShownLogic;
import com.syaru.ae2craftingoptimizer.unified.StandardFront;
import com.syaru.ae2craftingoptimizer.unified.StandardSubmit;
import com.syaru.ae2craftingoptimizer.unified.UnifiedHost;
import com.syaru.ae2craftingoptimizer.unified.UnifiedTicker;
import com.syaru.ae2craftingoptimizer.unified.UnifiedSubmit;
import java.util.Set;
import java.util.function.Consumer;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.Level;
import net.pedroksl.advanced_ae.common.cluster.AdvCraftingCPU;
import net.pedroksl.advanced_ae.common.logic.ElapsedTimeTracker;
import net.pedroksl.advanced_ae.common.logic.ExecutingCraftingJob;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The logic of an Advanced AE sub-CPU of a quantum computer fronts its standard craft running as a v3 job ({@link FrontLogic}):
 * {@code trySubmitJob} starts the job on the v3 engine (or leaves it to the logic, see
 * {@link StandardSubmit}), and while it runs the logic holds no job of its own and answers AE2, its menus
 * and the crafting service from the v3 job. No call inside the logic is redirected: each hook returns
 * early at HEAD only while the logic fronts a job, so the logic's own jobs run exactly as compiled (its
 * {@code cancel}: {@link AdvCraftingCpuLogicCancelMixin}). A job
 * the logic runs itself (read from an older save) moves to the v3 engine at the start of its tick
 * ({@link OwnJobs}). The tick then runs the CPU's v3 jobs, once per server tick
 * ({@link UnifiedTicker#tickHost}), where AE2 would run the logic's own job, and open menus then hear of
 * that tick's changes.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public abstract class AdvCraftingCpuLogicFrontMixin implements FrontLogic {
    @Shadow
    @Final
    AdvCraftingCPU cpu;

    @Shadow
    private ExecutingCraftingJob job;

    @Shadow
    @Final
    private ListCraftingInventory inventory;

    @Shadow
    @Final
    private Set<Consumer<AEKey>> listeners;

    @Shadow
    private long lastModifiedOnTick;

    @Unique
    private StandardFront aco$front;

    @Inject(method = "trySubmitJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$submitV3(IGrid grid, ICraftingPlan plan, IActionSource src, ICraftingRequester requester,
            CallbackInfoReturnable<ICraftingSubmitResult> cir) {
        ICraftingSubmitResult result = StandardSubmit.submit(this,
                new StandardSubmit.Request(grid, plan, src, requester));
        if (result != null) {
            cir.setReturnValue(result);
        }
    }

    @Inject(method = "tickCraftingLogic", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$tickFront(IEnergyService energy, CraftingService crafting,
            CallbackInfo ci) {
        OwnJobs.adopt(this);
        Fronts.tick(this);
        UnifiedTicker.tickHost(aco$host(), TickHandler.instance().getCurrentTick());
        Fronts.refresh(this);
        if (((ShownLogic) this).aco$shows()) {
            ci.cancel();
        }
    }

    @Inject(method = "hasJob", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontHasJob(CallbackInfoReturnable<Boolean> cir) {
        if (aco$front != null) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "getFinalJobOutput", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontOutput(CallbackInfoReturnable<GenericStack> cir) {
        if (aco$front != null) {
            cir.setReturnValue(Fronts.output(this));
        }
    }

    @Inject(method = "getElapsedTimeTracker", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontTracker(CallbackInfoReturnable<ElapsedTimeTracker> cir) {
        if (aco$front != null) {
            cir.setReturnValue(new ElapsedTimeTracker(Fronts.tracker(this)));
        }
    }

    @Inject(method = "getLastLink", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontLink(CallbackInfoReturnable<ICraftingLink> cir) {
        if (aco$front != null) {
            cir.setReturnValue((ICraftingLink) Fronts.link(this));
        }
    }

    @Inject(method = "getStored", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontStored(AEKey key, CallbackInfoReturnable<Long> cir) {
        if (aco$front != null) {
            cir.setReturnValue(Fronts.stored(this, key));
        }
    }

    @Inject(method = "getWaitingFor", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontWaiting(AEKey key, CallbackInfoReturnable<Long> cir) {
        if (aco$front != null) {
            cir.setReturnValue(Fronts.waiting(this, key));
        }
    }

    @Inject(method = "getPendingOutputs", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontPending(AEKey key, CallbackInfoReturnable<Long> cir) {
        if (aco$front != null) {
            cir.setReturnValue(Fronts.pending(this, key));
        }
    }

    @Inject(method = "getAllItems", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontItems(KeyCounter out, CallbackInfo ci) {
        if (aco$front != null) {
            Fronts.allItems(this, out);
            ci.cancel();
        }
    }

    @Inject(method = "getAllWaitingFor", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$frontAllWaiting(Set<AEKey> out, CallbackInfo ci) {
        if (aco$front != null) {
            Fronts.allWaiting(this, out);
            ci.cancel();
        }
    }

    @Inject(method = "writeToNBT", at = @At("TAIL"), require = 1)
    private void aco$saveFront(CompoundTag data, CallbackInfo ci) {
        Fronts.save(this, data);
    }

    @Inject(method = "readFromNBT", at = @At("TAIL"), require = 1)
    private void aco$loadFront(CompoundTag data, CallbackInfo ci) {
        Fronts.load(this, data);
    }

    @Override
    public StandardFront aco$front() {
        return aco$front;
    }

    @Override
    public void aco$front(StandardFront front) {
        aco$front = front;
    }

    @Override
    public boolean aco$ownJob() {
        return job != null && !((ShownLogic) this).aco$shows();
    }

    @Override
    public OwnJob aco$ownJobParts() {
        if (job == null) {
            return null;
        }
        AdvExecutingCraftingJobAccessor access = (AdvExecutingCraftingJobAccessor) (Object) job;
        return new OwnJob(access, inventory, access.aco$timeTracker().writeToNBT());
    }

    @Override
    public void aco$dropOwnJob() {
        job = null;
        inventory.clear();
    }

    @Override
    public UnifiedHost aco$host() {
        return UnifiedSubmit.host(cpu);
    }

    @Override
    public ICraftingCPU aco$cpu() {
        return cpu;
    }

    @Override
    public boolean aco$cpuActive() {
        return cpu.isActive();
    }

    @Override
    public long aco$freeBytes() {
        return cpu.getAvailableStorage();
    }

    @Override
    public Level aco$level() {
        return cpu.getLevel();
    }

    @Override
    public void aco$updateOutput(GenericStack stack) {
        cpu.updateOutput(stack);
    }

    @Override
    public boolean aco$watched() {
        return !listeners.isEmpty();
    }

    @Override
    public void aco$changed(AEKey key) {
        for (Consumer<AEKey> listener : listeners) {
            listener.accept(key);
        }
    }

    @Override
    public void aco$touch() {
        lastModifiedOnTick = TickHandler.instance().getCurrentTick();
        cpu.markDirty();
    }
}
