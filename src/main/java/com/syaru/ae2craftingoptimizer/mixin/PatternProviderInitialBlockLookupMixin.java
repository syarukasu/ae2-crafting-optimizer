package com.syaru.ae2craftingoptimizer.mixin;

import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Lets addon-owned adjacency redirects retain their native lookup. */
@Mixin(value = PatternProviderLogic.class, remap = false, priority = 900)
public abstract class PatternProviderInitialBlockLookupMixin {
    @Redirect(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;m_7702_(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
            require = 0, expect = 0, allow = 1)
    private BlockEntity aco$firstMachineBlock(Level level, BlockPos pos) {
        return ((Object) this).getClass() == PatternProviderLogic.class
                ? ProviderBlockObservation.initialProviderBlock(this, level, pos) : level.getBlockEntity(pos);
    }

    @Redirect(method = "pushPattern", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getBlockEntity(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/entity/BlockEntity;"),
            require = 0, expect = 0, allow = 1)
    private BlockEntity aco$firstMappedMachineBlock(Level level, BlockPos pos) {
        return aco$firstMachineBlock(level, pos);
    }
}
