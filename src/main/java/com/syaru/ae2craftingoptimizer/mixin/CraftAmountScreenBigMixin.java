package com.syaru.ae2craftingoptimizer.mixin;

import appeng.client.gui.me.crafting.CraftAmountScreen;
import appeng.client.gui.style.ScreenStyle;
import appeng.client.gui.widgets.NumberEntryWidget;
import appeng.menu.me.crafting.CraftAmountMenu;
import com.syaru.ae2craftingoptimizer.client.BigAmountScreens;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * AE2's craft amount screen takes any order up to {@code 10^1024}, in every notation ACO 1.x and 2.x
 * took ({@code 10^21}, {@code 1e21}, {@code 1E+21}, {@code =2^70}): up to AE2's int it confirms through
 * AE2's own packet, above it through ACO's ({@link BigAmountScreens}).
 */
@Mixin(value = CraftAmountScreen.class, remap = false)
public abstract class CraftAmountScreenBigMixin {
    @Shadow
    @Final
    private Button next;

    @Shadow
    @Final
    private NumberEntryWidget amountToCraft;

    @Shadow
    private boolean amountInitialized;

    @Shadow
    private void confirm() {
        throw new AssertionError();
    }

    @Inject(method = "<init>", at = @At("RETURN"), require = 1)
    private void aco$enableExactAmounts(CraftAmountMenu menu, Inventory inventory, Component title, ScreenStyle style,
            CallbackInfo ci) {
        BigAmountScreens.init(amountToCraft, () -> confirm());
    }

    @Inject(method = "updateBeforeRender", at = @At("RETURN"), require = 1)
    private void aco$updateExactAmount(CallbackInfo ci) {
        CraftAmountMenu menu = ((CraftAmountScreen) (Object) this).getMenu();
        next.active = BigAmountScreens.update(menu, amountToCraft, amountInitialized);
    }

    @Inject(method = "confirm", at = @At("HEAD"), cancellable = true, require = 1)
    private void aco$confirmExactAmount(CallbackInfo ci) {
        BigAmountScreens.confirm(((CraftAmountScreen) (Object) this).getMenu(), amountToCraft);
        ci.cancel();
    }
}
