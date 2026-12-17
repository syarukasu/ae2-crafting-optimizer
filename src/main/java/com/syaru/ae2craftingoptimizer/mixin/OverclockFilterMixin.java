package com.syaru.ae2craftingoptimizer.mixin;

import java.util.List;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.ForgeConfigSpec;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** AE2 Overclocked checks the config on every card read. An empty list cannot match any block ID. */
@Pseudo
@Mixin(targets = "moakiee.Ae2OcConfig", remap = false)
public abstract class OverclockFilterMixin {
    @Shadow
    @Final
    private static ForgeConfigSpec SPEC;
    @Shadow
    @Final
    private static ForgeConfigSpec.ConfigValue<List<? extends String>> DISABLED_MACHINE_IDS;

    @Inject(method = "isBlockIdDisabled", at = @At("HEAD"), cancellable = true, require = 0)
    private static void aco$noDisabledBlocks(Object machine, CallbackInfoReturnable<Boolean> cir) {
        if (machine instanceof BlockEntity && aco$emptyFilter()) {
            cir.setReturnValue(false);
        }
    }

    private static boolean aco$emptyFilter() {
        return SPEC.isLoaded() && DISABLED_MACHINE_IDS.get().isEmpty();
    }
}
