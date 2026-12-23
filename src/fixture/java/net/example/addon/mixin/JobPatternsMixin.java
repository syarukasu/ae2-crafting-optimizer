package net.example.addon.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.crafting.execution.ExecutingCraftingJob;
import java.util.Map;
import net.example.addon.MadePattern;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An add-on saves the patterns it made with AE2's job, and makes them again as AE2 reads the job back. */
@Mixin(value = ExecutingCraftingJob.class, remap = false)
public abstract class JobPatternsMixin {
    @Shadow
    @Final
    Map<IPatternDetails, ?> tasks;

    @Unique
    private CompoundTag addon$task;

    @Inject(method = "writeToNBT", at = @At("RETURN"))
    private void addon$write(CallbackInfoReturnable<CompoundTag> cir) {
        ListTag saved = cir.getReturnValue().getList("tasks", Tag.TAG_COMPOUND);
        int next = 0;
        for (IPatternDetails details : tasks.keySet()) {
            if (details instanceof MadePattern made) {
                saved.getCompound(next).putLong("times", made.times());
            }
            next++;
        }
    }

    @Redirect(method = "<init>(Lnet/minecraft/nbt/CompoundTag;Lappeng/crafting/execution/ExecutingCraftingJob$CraftingDifferenceListener;Lappeng/crafting/execution/CraftingCpuLogic;)V",
            at = @At(value = "INVOKE", target = "Lappeng/api/stacks/AEItemKey;fromTag(Lnet/minecraft/nbt/CompoundTag;)Lappeng/api/stacks/AEItemKey;"))
    private AEItemKey addon$definition(CompoundTag task) {
        addon$task = task;
        return AEItemKey.fromTag(task);
    }

    @Redirect(method = "<init>(Lnet/minecraft/nbt/CompoundTag;Lappeng/crafting/execution/ExecutingCraftingJob$CraftingDifferenceListener;Lappeng/crafting/execution/CraftingCpuLogic;)V",
            at = @At(value = "INVOKE", target = "Lappeng/api/crafting/PatternDetailsHelper;decodePattern(Lappeng/api/stacks/AEItemKey;Lnet/minecraft/world/level/Level;)Lappeng/api/crafting/IPatternDetails;"))
    private IPatternDetails addon$pattern(AEItemKey definition, Level level) {
        IPatternDetails encoded = PatternDetailsHelper.decodePattern(definition, level);
        long times = addon$task.getLong("times");
        return times > 0L ? new MadePattern(encoded, times) : encoded;
    }
}
