package com.syaru.ae2craftingoptimizer.mixin;

import appeng.client.gui.me.crafting.CraftConfirmTableRenderer;
import appeng.menu.me.crafting.CraftingPlanSummaryEntry;
import com.syaru.ae2craftingoptimizer.client.BigConfirmScreens;
import java.util.List;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The confirm table of an exact plan shows each row's exact amounts in place of AE2's saturated longs. */
@Mixin(value = CraftConfirmTableRenderer.class, remap = false)
public abstract class CraftConfirmTableRendererBigMixin {
    private static final String ENTRY = "(Lappeng/menu/me/crafting/CraftingPlanSummaryEntry;)";

    @Inject(method = "getEntryDescription" + ENTRY + "Ljava/util/List;", at = @At("HEAD"), cancellable = true,
            require = 1)
    private void aco$exactDescription(CraftingPlanSummaryEntry entry, CallbackInfoReturnable<List<Component>> cir) {
        List<Component> lines = BigConfirmScreens.description(entry);
        if (lines != null) {
            cir.setReturnValue(lines);
        }
    }

    @Inject(method = "getEntryTooltip" + ENTRY + "Ljava/util/List;", at = @At("HEAD"), cancellable = true,
            require = 1)
    private void aco$exactTooltip(CraftingPlanSummaryEntry entry, CallbackInfoReturnable<List<Component>> cir) {
        List<Component> lines = BigConfirmScreens.tooltip(entry);
        if (lines != null) {
            cir.setReturnValue(lines);
        }
    }

    @Inject(method = "getEntryOverlayColor" + ENTRY + "I", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$exactOverlay(CraftingPlanSummaryEntry entry, CallbackInfoReturnable<Integer> cir) {
        Integer color = BigConfirmScreens.overlay(entry);
        if (color != null) {
            cir.setReturnValue(color);
        }
    }
}
