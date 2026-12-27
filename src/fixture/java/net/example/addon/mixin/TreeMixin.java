package net.example.addon.mixin;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.security.IActionSource;
import appeng.crafting.CraftingPlan;
import appeng.menu.me.crafting.CraftingPlanSummary;
import net.example.addon.TreeView;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** An add-on's own data on every plan summary, given where AE2 makes them. */
@Mixin(value = CraftingPlanSummary.class, remap = false)
public abstract class TreeMixin implements TreeView {
    @Unique
    private Long addon$crafts;

    @Inject(method = "fromJob", at = @At("TAIL"))
    private static void addon$give(IGrid grid, IActionSource source, ICraftingPlan job,
            CallbackInfoReturnable<CraftingPlanSummary> cir) {
        long crafts = 0L;
        for (long times : ((CraftingPlan) job).patternTimes().values()) {
            crafts += times;
        }
        ((TreeMixin) (Object) cir.getReturnValue()).addon$crafts = crafts;
    }

    @Override
    public long addon$crafts() {
        return addon$crafts;
    }
}
