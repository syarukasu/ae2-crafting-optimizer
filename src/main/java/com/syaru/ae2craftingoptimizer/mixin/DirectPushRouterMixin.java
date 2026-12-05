package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import com.syaru.ae2craftingoptimizer.access.PatternProviderTargetAccess;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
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
    @Unique private static final ClassValue<Boolean> ACO$EXTENDED_PROVIDER_HOST = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            String name = type.getName();
            String digest = switch (name) {
                case "com.glodblock.github.extendedae.common.tileentities.TileExPatternProvider" ->
                        "b00db85dae04cb58e884e968a94f9fdfce9afe7330bc66f653006d90ae0d9f42";
                case "com.glodblock.github.extendedae.common.parts.PartExPatternProvider" ->
                        "4071c2112de559bc9515c278514ef9f7b7f604235a318ab903c3c79f1dd23270";
                default -> null;
            };
            return digest != null && OptionalAddonMixinContracts.matchesClass(
                    "expatternprovider", name.replace('.', '/') + ".class", digest)
                    && ScopedTransformOwners.matchesPhysical(name, Set.of(),
                            Set.of("ae2_crafting_optimizer.mixins.json:ProviderTargetDirectionsMixin"));
        }
    };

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
                || !(this instanceof PatternProviderTargetAccess access)) {
            return InfinityRefreshTrace.decline("directPush.unownedLogic", this);
        }
        Object host = access.aco$getProviderHost();
        if (host == null) return false;
        boolean nativeHost = switch (host.getClass().getName()) {
            case "appeng.blockentity.crafting.PatternProviderBlockEntity",
                    "appeng.parts.crafting.PatternProviderPart",
                    "net.pedroksl.advanced_ae.common.entities.AdvPatternProviderEntity",
                    "net.pedroksl.advanced_ae.common.entities.SmallAdvPatternProviderEntity",
                    "net.pedroksl.advanced_ae.common.parts.AdvPatternProviderPart",
                    "net.pedroksl.advanced_ae.common.parts.SmallAdvPatternProviderPart" -> true;
            default -> ACO$EXTENDED_PROVIDER_HOST.get(host.getClass());
        };
        if (!nativeHost) return InfinityRefreshTrace.decline("directPush.unownedHost", host);
        if (access.aco$hasDirectionalSend()) return InfinityRefreshTrace.decline("directPush.directionalSend", host);
        if (access.aco$isProviderBlocking()) return InfinityRefreshTrace.decline("directPush.blocking", host);
        return true;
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
