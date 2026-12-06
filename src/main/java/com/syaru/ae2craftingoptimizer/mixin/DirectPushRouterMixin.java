package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.access.PatternProviderTargetAccess;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.optimization.DirectPushRouter;
import com.syaru.ae2craftingoptimizer.optimization.ProviderSideTable;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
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
    @Shadow(remap = false) private PatternProviderTarget findAdapter(Direction side) { throw new AssertionError(); }
    @Shadow(remap = false) private boolean adapterAcceptsAll(PatternProviderTarget target, KeyCounter[] inputs) { throw new AssertionError(); }

    @Unique private ProviderSideTable aco$directSides;
    @Unique private boolean aco$directReferenceLookup;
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

    @Redirect(method = "pushPattern", require = 0, remap = false, at = @At(value = "INVOKE",
            target = "Lnet/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogic;findAdapter(Lnet/minecraft/core/Direction;)Lappeng/helpers/patternprovider/PatternProviderTarget;"))
    private PatternProviderTarget aco$advPushTarget(@Coerce Object self, Direction side, IPatternDetails pattern, KeyCounter[] inputs) {
        return aco$pushTarget(side, pattern, inputs);
    }

    @Redirect(method = "pushPattern", require = 0, remap = false, at = @At(value = "INVOKE",
            target = "Lappeng/helpers/patternprovider/PatternProviderLogic;adapterAcceptsAll(Lappeng/helpers/patternprovider/PatternProviderTarget;[Lappeng/api/stacks/KeyCounter;)Z"))
    private boolean aco$ae2Accepts(@Coerce Object self, PatternProviderTarget target, KeyCounter[] in, IPatternDetails pattern, KeyCounter[] inputs) {
        return aco$accepts(target, in, pattern);
    }

    @Redirect(method = "pushPattern", require = 0, remap = false, at = @At(value = "INVOKE",
            target = "Lnet/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogic;adapterAcceptsAll(Lappeng/helpers/patternprovider/PatternProviderTarget;[Lappeng/api/stacks/KeyCounter;)Z"))
    private boolean aco$advAccepts(@Coerce Object self, PatternProviderTarget target, KeyCounter[] in, IPatternDetails pattern, KeyCounter[] inputs) {
        return aco$accepts(target, in, pattern);
    }

    @Unique
    private boolean aco$accepts(PatternProviderTarget target, KeyCounter[] inputs, IPatternDetails pattern) {
        int preview = ProviderSideTable.preview(target, pattern, inputs);
        if (preview == DirectPushRouter.FALLBACK) return adapterAcceptsAll(target, inputs);
        DirectPushRouter.count(preview == DirectPushRouter.ACCEPTED ? "directPush.previewAccepted" : "directPush.previewRejected");
        return preview == DirectPushRouter.ACCEPTED;
    }

    @Unique
    private PatternProviderTarget aco$pushTarget(Direction side, IPatternDetails pattern, KeyCounter[] inputs) {
        if (pattern == null || pattern.getClass() != AEProcessingPattern.class) return findAdapter(side);
        var level = aco$ownedLevel(side);
        if (level == null) return findAdapter(side);
        if (aco$directSides == null) aco$directSides = new ProviderSideTable();
        return aco$directSides.target(level, aco$directHostBlock().getBlockPos(), side, inputs, actionSource,
                null, () -> aco$directReferenceTarget(side));
    }

    @Unique
    private ServerLevel aco$ownedLevel(Direction side) {
        if (ProviderTransferTrace.REQUESTED || side == null || !aco$directSupportsMode()) return null;
        var block = aco$directHostBlock();
        return block != null && block.getLevel() instanceof ServerLevel level && level.getServer().isSameThread() ? level : null;
    }

    @Inject(method = "findAdapter(Lnet/minecraft/core/Direction;)Lappeng/helpers/patternprovider/PatternProviderTarget;",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void aco$findInterfaceTarget(Direction side, CallbackInfoReturnable<PatternProviderTarget> ci) {
        if (!aco$directReferenceLookup && aco$directSides != null && side == sendDirection) {
            var level = aco$ownedLevel(side);
            if (level != null) {
                var t = aco$directSides.target(level, aco$directHostBlock().getBlockPos(), side, null, actionSource,
                        sendList, () -> aco$directReferenceTarget(side));
                if (t != null) { ci.setReturnValue(t); return; }
            }
        }
        aco$findNativeInterfaceStorage(side, ci);
    }

    @Inject(method = "findAdapter(Lnet/minecraft/core/Direction;Lnet/minecraft/core/Direction;)Lappeng/helpers/patternprovider/PatternProviderTarget;",
            at = @At("HEAD"), cancellable = true, require = 0, remap = false)
    private void aco$findAdvancedInterfaceTarget(Direction side, Direction face, CallbackInfoReturnable<PatternProviderTarget> ci) {
        if (face == null) aco$findNativeInterfaceStorage(side, ci);
    }

    @Unique
    private void aco$findNativeInterfaceStorage(Direction side, CallbackInfoReturnable<PatternProviderTarget> ci) {
        if (ProviderTransferTrace.REQUESTED || aco$directReferenceLookup || aco$directSides == null || side == null
                || !aco$directSides.hasInterfaceTarget(side) || !aco$directSupportsMode()) return;
        var block = aco$directHostBlock();
        if (block == null || !(block.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        var target = aco$directSides.interfaceTarget(level, block.getBlockPos(), side, actionSource);
        if (target != null) ci.setReturnValue(target);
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
    @Override public PatternProviderTarget aco$directReferenceTarget(Direction side) {
        return aco$directReference(() -> findAdapter(side));
    }
    @Override public PatternProviderTarget aco$directPushTarget(Direction side, IPatternDetails pattern,
            KeyCounter[] inputs, Supplier<PatternProviderTarget> legacy) {
        if (!DirectPushRouter.ENABLED || pattern == null || pattern.getClass() != AEProcessingPattern.class)
            return legacy.get();
        var level = aco$ownedLevel(side);
        if (level == null) return legacy.get();
        if (aco$directSides == null) aco$directSides = new ProviderSideTable();
        return aco$directSides.target(level, aco$directHostBlock().getBlockPos(), side, inputs, actionSource,
                null, () -> aco$directReference(legacy));
    }
    @Unique
    private PatternProviderTarget aco$directReference(Supplier<PatternProviderTarget> lookup) {
        boolean previous = aco$directReferenceLookup;
        aco$directReferenceLookup = true;
        try {
            return lookup.get();
        } finally {
            aco$directReferenceLookup = previous;
        }
    }
}
