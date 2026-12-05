package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.PatternProviderTargetAccess;
import com.syaru.ae2craftingoptimizer.optimization.DirectPushRouter;
import com.syaru.ae2craftingoptimizer.optimization.ProviderSideTable;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = {"appeng.helpers.patternprovider.PatternProviderLogic",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic"}, remap = false, priority = 850)
public abstract class DirectPushRouterMixin implements DirectPushRouter.Host {
    @Shadow(remap = false) @Final private IManagedGridNode mainNode;
    @Shadow(remap = false) @Final private List<IPatternDetails> patterns;
    @Shadow(remap = false) @Final private List<GenericStack> sendList;
    @Shadow(remap = false) @Final private IActionSource actionSource;
    @Shadow(remap = false) private Direction sendDirection;
    @Shadow(remap = false) private int roundRobinIndex;
    @Shadow(remap = false) public abstract LockCraftingMode getCraftingLockedReason();
    @Shadow(remap = false) private Set<Direction> getActiveSides() { throw new AssertionError(); }
    @Shadow(remap = false) private void onPushPatternSuccess(IPatternDetails pattern) { throw new AssertionError(); }
    @Shadow(remap = false) private void addToSendList(AEKey key, long amount) { throw new AssertionError(); }
    @Shadow(remap = false) private boolean sendStacksOut() { throw new AssertionError(); }

    @Unique private ProviderSideTable aco$directSides;

    @Inject(method = "pushPattern", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void aco$pushThroughDirectRouter(IPatternDetails pattern, KeyCounter[] inputs,
            CallbackInfoReturnable<Boolean> ci) {
        if (aco$directSides == null) aco$directSides = new ProviderSideTable();
        int result = DirectPushRouter.push(this, aco$directSides, pattern, inputs);
        if (result != DirectPushRouter.FALLBACK) ci.setReturnValue(result == DirectPushRouter.ACCEPTED);
    }

    @Inject(method = "sendStacksOut", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void aco$sendThroughDirectRouter(CallbackInfoReturnable<Boolean> ci) {
        if (aco$directSides == null) return;
        int result = DirectPushRouter.send(this, aco$directSides);
        if (result != DirectPushRouter.FALLBACK) ci.setReturnValue(result == DirectPushRouter.ACCEPTED);
    }

    @Override public boolean aco$directSupportsMode() {
        String logic = getClass().getName();
        if (!(logic.equals("appeng.helpers.patternprovider.PatternProviderLogic")
                || logic.equals("net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic"))
                || !(this instanceof PatternProviderTargetAccess access)) return false;
        Object host = access.aco$getProviderHost();
        if (host == null) return false;
        boolean nativeHost = switch (host.getClass().getName()) {
            case "appeng.blockentity.crafting.PatternProviderBlockEntity",
                    "appeng.parts.crafting.PatternProviderPart",
                    "net.pedroksl.advanced_ae.common.entities.AdvPatternProviderEntity",
                    "net.pedroksl.advanced_ae.common.entities.SmallAdvPatternProviderEntity",
                    "net.pedroksl.advanced_ae.common.parts.AdvPatternProviderPart",
                    "net.pedroksl.advanced_ae.common.parts.SmallAdvPatternProviderPart" -> true;
            default -> false;
        };
        return nativeHost && !access.aco$hasDirectionalSend() && !access.aco$isProviderBlocking();
    }

    @Override public BlockEntity aco$directHostBlock() {
        return ((PatternProviderTargetAccess) this).aco$getProviderBlockEntity();
    }
    @Override public Set<Direction> aco$directActiveSides() { return getActiveSides(); }
    @Override public boolean aco$directCanPush(IPatternDetails pattern) {
        return sendList.isEmpty() && mainNode.isActive() && patterns.contains(pattern)
                && getCraftingLockedReason() == LockCraftingMode.NONE;
    }
    @Override public IActionSource aco$directSource() { return actionSource; }
    @Override public void aco$directRoundRobinIndex(int index) { roundRobinIndex = index; }
    @Override public void aco$directAdvanceRoundRobin() { roundRobinIndex++; }
    @Override public void aco$directOnSuccess(IPatternDetails pattern) { onPushPatternSuccess(pattern); }
    @Override public void aco$directQueue(AEKey key, long amount) { addToSendList(key, amount); }
    @Override public void aco$directSetSendDirection(Direction direction) {
        sendDirection = direction;
        ((PatternProviderTargetAccess) this).aco$clearDirectionalSend();
    }
    @Override public Direction aco$directSendDirection() { return sendDirection; }
    @Override public List<GenericStack> aco$directSendList() { return sendList; }
    @Override public void aco$directSend() { sendStacksOut(); }
}
