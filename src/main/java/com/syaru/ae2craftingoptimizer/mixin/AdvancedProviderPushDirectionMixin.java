package com.syaru.ae2craftingoptimizer.mixin;

import appeng.block.crafting.PatternProviderBlock;
import appeng.block.crafting.PushDirection;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.util.Map;
import java.util.Set;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.entities.AdvPatternProviderEntity", remap = false)
public abstract class AdvancedProviderPushDirectionMixin {
    @Unique private volatile Map.Entry<BlockState, PushDirection> aco$direction;
    @Unique private static volatile byte aco$ownership;

    @Redirect(method = "getPushDirection", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/state/BlockState;m_61143_(Lnet/minecraft/world/level/block/state/properties/Property;)Ljava/lang/Comparable;"),
            require = 0, allow = 1)
    private Comparable<?> aco$directionFromLiveState(BlockState state, Property<?> property) {
        if (state != null && property == PatternProviderBlock.PUSH_DIRECTION
                && OrderedExecutionFeatures.crafting() && aco$ownsStateLookup()) {
            var cached = aco$direction;
            if (cached != null && state == cached.getKey()) {
                return cached.getValue();
            }
            var direction = state.getValue(PatternProviderBlock.PUSH_DIRECTION);
            aco$direction = Map.entry(state, direction);
            return direction;
        }
        return state.getValue(property);
    }

    @Unique
    private static boolean aco$ownsStateLookup() {
        byte verdict = aco$ownership;
        if (verdict == 0) {
            try {
                verdict = ScopedTransformOwners.matchesPhysical("net.minecraft.world.level.block.state.StateHolder",
                        Set.of(), Set.of())
                        && ScopedTransformOwners.matchesPhysical("net.minecraft.world.level.block.state.BlockState",
                                Set.of(), Set.of()) ? (byte) 1 : (byte) -1;
            } catch (RuntimeException | LinkageError unavailable) {
                verdict = -1;
            }
            aco$ownership = verdict;
        }
        return verdict > 0;
    }
}
