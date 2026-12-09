package com.syaru.ae2craftingoptimizer.mixin;

import appeng.client.gui.AEBaseScreen;
import com.syaru.ae2craftingoptimizer.client.ScreenTextAccess;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** AE2's screen text slots, for the exact title of the craft confirm screen. */
@Mixin(value = AEBaseScreen.class, remap = false)
public interface AEBaseScreenInvoker extends ScreenTextAccess {
    @Override
    @Invoker("setTextContent")
    void aco$setTextContent(String id, Component content);
}
