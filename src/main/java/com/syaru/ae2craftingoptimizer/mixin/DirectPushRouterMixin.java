package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.helpers.patternprovider.PatternProviderLogic;
import com.syaru.ae2craftingoptimizer.access.PatternProviderTargetAccess;
import com.syaru.ae2craftingoptimizer.config.ACOConfig;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.optimization.DirectPushRouter;
import com.syaru.ae2craftingoptimizer.optimization.CraftingMachineAdmission;
import com.syaru.ae2craftingoptimizer.intent.PatternIntentCapture;
import com.syaru.ae2craftingoptimizer.intent.PatternIntentExtractor;
import com.syaru.ae2craftingoptimizer.optimization.ProviderSideTable;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBackoffTicker;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = {"appeng.helpers.patternprovider.PatternProviderLogic",
        "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic"}, remap = false, priority = 850)
public abstract class DirectPushRouterMixin implements DirectPushRouter.Host {
    @Shadow(remap = false) @Final private IManagedGridNode mainNode;
    @Shadow(remap = false) @Final private List<IPatternDetails> patterns;
    @Shadow(remap = false) @Final private List<GenericStack> sendList;
    @Shadow(remap = false) @Final private IActionSource actionSource;
    @Shadow(remap = false) @Final private Set<AEKey> patternInputs;
    @Shadow(remap = false) private Direction sendDirection;
    @Shadow(remap = false) private int roundRobinIndex;
    @Shadow(remap = false) public abstract LockCraftingMode getCraftingLockedReason();
    @Shadow(remap = false) private Set<Direction> getActiveSides() { throw new AssertionError(); }
    @Shadow(remap = false) private void onPushPatternSuccess(IPatternDetails pattern) { throw new AssertionError(); }
    @Shadow(remap = false) private void addToSendList(AEKey key, long amount) { throw new AssertionError(); }
    @Shadow(remap = false) private boolean sendStacksOut() { throw new AssertionError(); }
    @Shadow(remap = false) private PatternProviderTarget findAdapter(Direction side) { throw new AssertionError(); }
    @Shadow(remap = false) private boolean adapterAcceptsAll(PatternProviderTarget target, KeyCounter[] inputs) { throw new AssertionError(); }

    @Unique private ProviderSideTable aco$directSides;
    @Unique private boolean aco$directPushing;
    @Unique private boolean aco$directSending;
    @Unique private int aco$boundPushResult = DirectPushRouter.FALLBACK;
    @Unique private PatternIntentExtractor aco$directIntentDescriptions;
    @Unique private static final ClassValue<Boolean> ACO$PROVIDER_HOST = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            String name = type.getName();
            switch (name) {
                case "appeng.blockentity.crafting.PatternProviderBlockEntity",
                        "appeng.parts.crafting.PatternProviderPart",
                        "net.pedroksl.advanced_ae.common.entities.AdvPatternProviderEntity",
                        "net.pedroksl.advanced_ae.common.entities.SmallAdvPatternProviderEntity",
                        "net.pedroksl.advanced_ae.common.parts.AdvPatternProviderPart",
                        "net.pedroksl.advanced_ae.common.parts.SmallAdvPatternProviderPart":
                    return true;
                default:
            }
            String digest = switch (name) {
                case "com.glodblock.github.extendedae.common.tileentities.TileExPatternProvider" ->
                        "b00db85dae04cb58e884e968a94f9fdfce9afe7330bc66f653006d90ae0d9f42";
                case "com.glodblock.github.extendedae.common.parts.PartExPatternProvider" ->
                        "4071c2112de559bc9515c278514ef9f7b7f604235a318ab903c3c79f1dd23270";
                default -> null;
            };
            if (digest == null) return false;
            if (!OptionalAddonMixinContracts.matchesClass("expatternprovider", name.replace('.', '/') + ".class", digest)) {
                DirectPushRouter.count("directPush.extendedJar:" + name);
                return false;
            }
            // The pinned host creates standard AE2 logic. The router keeps calling
            // its live host methods for sides, block access and the success callback.
            // Only the provider's own ordinary transfer loop is replaced.
            return PatternProviderLogicHost.class.isAssignableFrom(type);
        }
    };

    @Inject(method = "pushPattern", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void aco$pushAtEntry(IPatternDetails pattern, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        if (ProviderTransferTrace.REQUESTED || aco$directPushing || aco$directSending
                || !(this instanceof ICraftingProvider provider) || CraftingMachineAdmission.ownsAttempt(provider)) return;
        if (OrderedExecutionFeatures.craftingRequested()) return;
        if (aco$directSides == null) aco$directSides = new ProviderSideTable(this::aco$wakeDirect,
                ProviderBackoffTicker.tickerApplied() && this instanceof ProviderBackoffTicker);
        aco$directPushing = true;
        try {
            int result = DirectPushRouter.push(this, aco$directSides, pattern, inputs);
            if (result == DirectPushRouter.FALLBACK) return;
            aco$captureDirectIntent(pattern, inputs, result);
            cir.setReturnValue(result == DirectPushRouter.ACCEPTED);
        } finally {
            aco$directPushing = false;
        }
    }

    @Redirect(method = "pushPattern", at = @At(value = "INVOKE", target =
            "Lappeng/helpers/patternprovider/PatternProviderLogic;getActiveSides()Ljava/util/Set;"),
            require = 0, allow = 1, remap = false)
    private Set<Direction> aco$routeAe2Sides(PatternProviderLogic provider, IPatternDetails pattern, KeyCounter[] inputs) {
        return aco$routeCheckedSides(pattern, inputs);
    }

    @Redirect(method = "pushPattern", at = @At(value = "INVOKE", target =
            "Lnet/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogic;getActiveSides()Ljava/util/Set;"),
            require = 0, allow = 1, remap = false)
    private Set<Direction> aco$routeAdvancedSides(AdvPatternProviderLogic provider, IPatternDetails pattern,
            KeyCounter[] inputs) {
        return aco$routeCheckedSides(pattern, inputs);
    }

    @Unique
    private Set<Direction> aco$routeCheckedSides(IPatternDetails pattern, KeyCounter[] inputs) {
        var active = getActiveSides();
        if (!OrderedExecutionFeatures.boundProviderSharesExecution() || !OrderedExecutionFeatures.crafting()
                || ProviderTransferTrace.REQUESTED && !ProviderTransferTrace.INCLUDE_SHARED
                || aco$directPushing || aco$directSending
                || !(active instanceof EnumSet<?>) || active.size() != 1
                || !(this instanceof ICraftingProvider provider) || CraftingMachineAdmission.ownsAttempt(provider)) {
            return active;
        }
        if (aco$directSides == null) aco$directSides = new ProviderSideTable(this::aco$wakeDirect, false);
        aco$directPushing = true;
        try {
            int result = DirectPushRouter.pushBoundFace(this, aco$directSides, pattern, inputs, active.iterator().next());
            aco$captureDirectIntent(pattern, inputs, result);
            aco$boundPushResult = result;
            return active;
        } finally {
            aco$directPushing = false;
        }
    }

    @Inject(method = "pushPattern", at = @At(value = "INVOKE", target = "Ljava/util/Set;iterator()Ljava/util/Iterator;",
            ordinal = 0), cancellable = true, require = 1, remap = false)
    private void aco$completeBoundPush(IPatternDetails pattern, KeyCounter[] inputs, CallbackInfoReturnable<Boolean> cir) {
        int result = aco$boundPushResult;
        aco$boundPushResult = DirectPushRouter.FALLBACK;
        if (result != DirectPushRouter.FALLBACK) cir.setReturnValue(result == DirectPushRouter.ACCEPTED);
    }

    @Unique
    private void aco$captureDirectIntent(IPatternDetails pattern, KeyCounter[] inputs, int result) {
        if (result == DirectPushRouter.ACCEPTED && ACOConfig.capturePatternProviderRecipeIntents()) {
            if (aco$directIntentDescriptions == null) aco$directIntentDescriptions = new PatternIntentExtractor();
            PatternIntentCapture.captureSuccessfulPushFromLogic(this, pattern, inputs, aco$directIntentDescriptions);
        }
    }

    @Inject(method = "sendStacksOut", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void aco$sendAtEntry(CallbackInfoReturnable<Boolean> cir) {
        if (ProviderTransferTrace.REQUESTED && !ProviderTransferTrace.INCLUDE_SHARED
                || aco$directPushing || aco$directSending) return;
        int result = aco$tryDirectSend();
        if (result != DirectPushRouter.FALLBACK) cir.setReturnValue(result == DirectPushRouter.ACCEPTED);
    }

    @Unique
    private int aco$tryDirectSend() {
        if (aco$directSides == null) return DirectPushRouter.FALLBACK;
        aco$directSending = true;
        try {
            return DirectPushRouter.send(this, aco$directSides);
        } finally {
            aco$directSending = false;
        }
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
        if (!ACO$PROVIDER_HOST.get(host.getClass())) return InfinityRefreshTrace.decline("directPush.unownedHost", host);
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
    @Override public int aco$directRoundRobinIndex() { return roundRobinIndex; }
    @Override public void aco$directRoundRobinIndex(int index) { roundRobinIndex = index; }
    @Override public void aco$directAdvanceRoundRobin(int attempted) {
        roundRobinIndex += (Object) this instanceof PatternProviderLogic ? attempted : 1;
    }
    @Override public boolean aco$directIsBlocking() {
        return ((PatternProviderTargetAccess) this).aco$isProviderBlocking();
    }
    @Override public boolean aco$directNativeAccepts(PatternProviderTarget target, KeyCounter[] inputs, boolean blocking) {
        return (!blocking || !target.containsPatternInput(patternInputs)) && adapterAcceptsAll(target, inputs);
    }
    @Override public PatternProviderTarget aco$directNativeTarget(Direction side, IPatternDetails pattern,
            KeyCounter[] inputs, boolean empty) {
        if (this instanceof ProviderBlockObservation.InitialTarget query) {
            query.aco$observeAdapterCandidate(empty);
            return query.aco$resolveLiveTarget(side, pattern, inputs);
        }
        return findAdapter(side);
    }
    @Override public void aco$directOnSuccess(IPatternDetails pattern) { onPushPatternSuccess(pattern); }
    @Override public void aco$directQueue(AEKey key, long amount) { addToSendList(key, amount); }
    @Override public void aco$directSetSendDirection(Direction direction) {
        sendDirection = direction;
        ((PatternProviderTargetAccess) this).aco$clearDirectionalSend();
    }
    @Override public Direction aco$directSendDirection() { return sendDirection; }
    @Override public List<GenericStack> aco$directSendList() { return sendList; }
    @Override public void aco$directSend() {
        if (aco$tryDirectSend() == DirectPushRouter.FALLBACK) sendStacksOut();
    }
    @Inject(method = "onStackReturnedToNetwork", at = @At("HEAD"), require = 1, remap = false)
    private void aco$wakeAfterOutput(GenericStack stack, CallbackInfo ci) {
        if (aco$directSides != null && aco$directSides.resetRejections()) aco$wakeDirect();
    }

    @Unique
    private void aco$wakeDirect() {
        if (sendList.isEmpty()) return;
        var block = aco$directHostBlock();
        if (block != null && !block.isRemoved() && block.getLevel() instanceof ServerLevel level
                && level.getServer().isSameThread()) {
            if (this instanceof ProviderBackoffTicker gate && gate.aco$deferWake()) return;
            mainNode.ifPresent((grid, node) -> grid.getTickManager().alertDevice(node));
        }
    }

    @Override public PatternProviderTarget aco$directReferenceTarget(Direction side) {
        return findAdapter(side);
    }
}
