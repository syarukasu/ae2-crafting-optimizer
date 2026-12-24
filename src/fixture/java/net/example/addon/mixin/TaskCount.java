package net.example.addon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** An add-on's accessor to a task's count. */
@Mixin(targets = "appeng.crafting.execution.ExecutingCraftingJob$TaskProgress", remap = false)
public interface TaskCount {
    @Accessor("value")
    long addon$value();

    @Accessor("value")
    void addon$value(long value);
}
