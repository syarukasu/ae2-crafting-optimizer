package com.syaru.ae2craftingoptimizer.mixin;

import appeng.client.gui.me.crafting.CraftConfirmScreen;
import appeng.client.gui.me.crafting.CraftConfirmTableRenderer;
import com.syaru.ae2craftingoptimizer.client.BigConfirmScreens;
import com.syaru.ae2craftingoptimizer.client.ScreenTextAccess;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The craft confirm screen of an exact plan: the exact requested amount and bytes; Ctrl+C copies a row. */
@Mixin(value = CraftConfirmScreen.class, remap = false)
public abstract class CraftConfirmScreenBigMixin {
    @Shadow
    @Final
    private CraftConfirmTableRenderer table;

    @Inject(method = "updateBeforeRender", at = @At("RETURN"), require = 1)
    private void aco$showExactTitle(CallbackInfo ci) {
        CraftConfirmScreen screen = (CraftConfirmScreen) (Object) this;
        Component title = BigConfirmScreens.title(screen.getMenu());
        if (title != null) {
            ((ScreenTextAccess) screen).aco$setTextContent("dialog_title", title);
        }
    }

    @Inject(method = {"keyPressed", "m_7933_"}, at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$copyExactRow(int keyCode, int scanCode, int modifiers, CallbackInfoReturnable<Boolean> cir) {
        if (BigConfirmScreens.copy(keyCode, table.getHoveredStack())) {
            cir.setReturnValue(true);
        }
    }
}
