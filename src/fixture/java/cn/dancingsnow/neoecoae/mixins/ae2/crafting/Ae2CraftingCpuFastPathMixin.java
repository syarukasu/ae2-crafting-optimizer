package cn.dancingsnow.neoecoae.mixins.ae2.crafting;

import appeng.api.config.Actionable;
import appeng.api.config.PowerMultiplier;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.execution.CraftingCpuHelper;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.me.service.CraftingService;
import cn.dancingsnow.neoecoae.api.me.ECOFastPathFacade;
import cn.dancingsnow.neoecoae.grid.crafting.execution.external.ECOExternalCpuJob;
import java.util.Map;
import net.example.addon.mixin.JobTasks;
import net.example.addon.mixin.TaskCount;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Before AE2's push loop: one batch into a provider that takes them, as one operation; none while the player paused the
 * job. A stand-in written for the fixture: the names and shapes ACO links to, nothing of the mod's own code. */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public abstract class Ae2CraftingCpuFastPathMixin {
    @Shadow
    private ExecutingCraftingJob job;

    @Shadow
    private ListCraftingInventory inventory;

    @Shadow
    public abstract appeng.api.networking.crafting.ICraftingLink getLastLink();

    @Inject(method = "executeCrafting", at = @At("HEAD"), cancellable = true)
    private void eco$batch(int most, CraftingService service, IEnergyService energy, Level level,
            CallbackInfoReturnable<Integer> cir) {
        if (((ECOExternalCpuJob) (Object) job).neoecoae$suspended()) {
            cir.setReturnValue(0);
            return;
        }
        Map<IPatternDetails, Object> tasks = ((JobTasks) (Object) job).addon$tasks();
        for (Map.Entry<IPatternDetails, Object> task : tasks.entrySet()) {
            for (ICraftingProvider provider : service.getProviders(task.getKey())) {
                if (eco$push(provider, task, service, energy, level)) {
                    if (((TaskCount) task.getValue()).addon$value() <= 0L) {
                        tasks.remove(task.getKey());
                    }
                    cir.setReturnValue(1);
                    return;
                }
            }
        }
    }

    @Unique
    private boolean eco$push(ICraftingProvider provider, Map.Entry<IPatternDetails, Object> task, CraftingService service,
            IEnergyService energy, Level level) {
        ListCraftingInventory look = new ListCraftingInventory(key -> { });
        look.list.addAll(inventory.list);
        KeyCounter outputs = new KeyCounter();
        KeyCounter left = new KeyCounter();
        KeyCounter[] inputs = CraftingCpuHelper.extractPatternInputs(task.getKey(), look, level, outputs, left);
        TaskCount count = (TaskCount) task.getValue();
        if (inputs == null) {
            return false;
        }
        ECOFastPathFacade.PreparedBatch batch = ECOFastPathFacade.prepare(provider, task.getKey(), inputs, outputs, left,
                inventory, count.addon$value(), CraftingCpuHelper.calculatePatternPower(inputs), energy, level,
                getLastLink().getCraftingID());
        if (batch == null || batch.craftCount() < 2L || !batch.submit(amount -> new ECOFastPathFacade.Reservation() {
            @Override
            public void commit() {
                energy.extractAEPower(amount, Actionable.MODULATE, PowerMultiplier.CONFIG);
            }

            @Override
            public void refund() {
                // nothing drawn
            }
        })) {
            return false;
        }
        count.addon$value(count.addon$value() - batch.craftCount());
        for (GenericStack output : batch.outputs()) {
            ((JobTasks) (Object) job).addon$waitingFor().insert(output.what(), output.amount(), Actionable.MODULATE);
        }
        return true;
    }
}
