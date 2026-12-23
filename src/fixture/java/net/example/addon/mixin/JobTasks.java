package net.example.addon.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.crafting.inv.ListCraftingInventory;
import java.util.Map;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** An add-on's accessor to a job's tasks. */
@Mixin(value = ExecutingCraftingJob.class, remap = false)
public interface JobTasks {
    @Accessor("tasks")
    Map<IPatternDetails, Object> addon$tasks();

    @Accessor("waitingFor")
    ListCraftingInventory addon$waitingFor();
}
