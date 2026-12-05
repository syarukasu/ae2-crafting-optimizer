package com.syaru.ae2craftingoptimizer.mixin;

import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.optimization.ProviderTargetDirections;
import java.util.EnumSet;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = { "appeng.blockentity.crafting.PatternProviderBlockEntity", "appeng.parts.crafting.PatternProviderPart",
        "com.glodblock.github.extendedae.common.parts.PartExPatternProvider" }, remap = false)
public abstract class ProviderTargetDirectionsMixin {
    @Redirect(method = "getTargets", at = @At(value = "INVOKE",
            target = "Ljava/util/EnumSet;allOf(Ljava/lang/Class;)Ljava/util/EnumSet;"), require = 0, allow = 1)
    private <E extends Enum<E>> EnumSet<E> aco$allTargets(Class<E> type) {
        if (Direction.class.equals(type) && OrderedExecutionFeatures.crafting()) {
            @SuppressWarnings("unchecked")
            var directions = (EnumSet<E>) (EnumSet<?>) ProviderTargetDirections.all();
            return directions;
        }
        return EnumSet.allOf(type);
    }

    @Redirect(method = "getTargets", at = @At(value = "INVOKE",
            target = "Ljava/util/EnumSet;of(Ljava/lang/Enum;)Ljava/util/EnumSet;"), require = 0, allow = 1)
    private <E extends Enum<E>> EnumSet<E> aco$singleTarget(E target) {
        if (target instanceof Direction direction && OrderedExecutionFeatures.crafting()) {
            @SuppressWarnings("unchecked")
            var directions = (EnumSet<E>) (EnumSet<?>) ProviderTargetDirections.one(direction);
            return directions;
        }
        return EnumSet.of(target);
    }
}
