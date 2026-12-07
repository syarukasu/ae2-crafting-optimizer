package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.KeyCounter;
import appeng.api.storage.MEStorage;
import appeng.capabilities.Capabilities;
import appeng.crafting.pattern.AEProcessingPattern;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.parts.automation.ForgeExternalStorageStrategy;
import appeng.util.BlockApiCache;
import com.syaru.ae2craftingoptimizer.diagnostics.ProviderTransferTrace;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import com.syaru.ae2craftingoptimizer.integration.OrderedExecutionFeatures;
import com.syaru.ae2craftingoptimizer.integration.ProviderLookupWitness;
import com.syaru.ae2craftingoptimizer.integration.ProviderReceiverContinuation;
import com.syaru.ae2craftingoptimizer.integration.ScopedTransformOwners;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.fml.ModList;

/** Observations used by one native provider target lookup. Capabilities remain live. */
public final class ProviderBlockObservation implements AutoCloseable {
    public interface StrategyCache {
        BlockApiCache<?> aco$blockApiCache();
        Direction aco$fromSide();
    }

    public interface ChemicalStrategy {
        boolean aco$allChemicalFacesAbsent(Object level, BlockPos pos, Direction side);
    }
    public interface ChemicalReceiver {
        boolean aco$hasNoChemicalCapability(Capability<?> capability);
        default boolean aco$hasNoProviderCapability(Capability<?> capability) { return false; }
        default boolean aco$hasNoForgeStorageCapability(Capability<?> capability) { return false; }
    }
    public interface EnergyStrategy {
        boolean aco$matchesAbsentEnergyFace(Object level, BlockPos pos, Direction side);
    }

    public interface InitialTarget {
        void aco$observeAdapterCandidate(boolean empty);

        PatternProviderTarget aco$resolveLiveTarget(Direction side, IPatternDetails pattern, KeyCounter[] inputs);
    }

    public interface NativeLookup {
        boolean aco$matchesAbsentFace(Object level, BlockPos pos);
        boolean aco$matchesAbsentChemicalFace(Object level, BlockPos pos);
        default boolean aco$matchesAbsentEnergyFace(Object level, BlockPos pos) { return false; }
    }
    public interface WorldChunkLookup {}

    public interface FullChunkCache {
        LevelChunk aco$confirmedProviderChunk(ServerLevel level, BlockPos pos, LevelChunk observed);
        LevelChunk aco$liveFullProviderChunk(ServerLevel level, BlockPos pos);
    }

    private static final boolean USE_FIRST_FULL_CHUNK = Boolean.getBoolean("aco.measure.providerFirstFullChunk");
    private static final boolean USE_APPMEK_LOOKUP = Boolean.getBoolean("aco.measure.appMekProviderLookup");
    private static final String APPMEK_STRATEGY = "me.ramidzkh.mekae2.ae2.stack.MekanismExternalStorageStrategy";

    private static final String ENERGY_STRATEGY = "com.glodblock.github.appflux.common.me.strategy.FEExternalStorageStrategy";

    private final ProviderLookupFrames frames;
    private ProviderBlockObservation previous;
    private Object owner;
    private BlockApiCache<?> expected;
    private boolean external;
    private boolean expectedRead;
    private ExternalStorageStrategy chemicalStrategy;
    private boolean liveWrapperRead;
    private Object readingLevel;
    private BlockPos readingPos;
    private boolean noEntityType;
    private boolean readInterrupted;
    private Object absentLevel;
    private BlockPos absentPos;
    private Direction absentSide;
    private Direction readingSide;
    private LevelChunk readChunk;
    private LevelChunk observedChunk;
    private Object chunkLevel;
    private BlockPos chunkPos;
    private Direction chunkSide;
    private ClosedReceiver closedReceiver;
    private EmptyEndpoint initialEmpty;
    private LiveReceiver firstWrapperReceiver;
    private LiveReceiver wrapperReceiver;
    private LiveReceiver initialDirectReceiver;
    private LiveReceiver directReceiver;
    private boolean directReceiverExcluded;
    private boolean liveStorageHandoff;
    private boolean closedWrapperLoop;
    private boolean firstClosedWrapper;
    private LiveReceiver chemicalReceiver;
    private boolean chemicalReceiverExcluded;

    public record ClosedReceiver(Object provider, Level level, BlockPos pos, Direction face,
            ChemicalReceiver receiver) {
        LiveReceiver live() { return new LiveReceiver(level, pos, face, (BlockEntity) receiver); }
    }

    private record LiveReceiver(Level level, BlockPos pos, Direction face, BlockEntity entity) {}

    public static final class EmptyEndpoint {
        private final Object provider;
        private final Level level;
        private final BlockPos pos;
        private Direction face;

        private EmptyEndpoint(Object provider, Level level, BlockPos pos) {
            this.provider = provider;
            this.level = level;
            this.pos = pos;
        }
    }

    public static void clearInitialReceiver() {
        var frames = ProviderLookupFrames.current();
        frames.initialReceiver = null;
        frames.initialEmpty = null;
    }

    static void clearClosedReceiver() {
        ProviderLookupFrames.current().initialReceiver = null;
    }

    static void confirmEmptyMachine(Object provider, Level level, BlockPos pos, Direction face) {
        var frames = ProviderLookupFrames.current();
        var empty = frames.initialEmpty;
        if (empty != null && empty.provider == provider && empty.level == level && empty.pos == pos) empty.face = face;
        else frames.initialEmpty = null;
    }

    public static EmptyEndpoint takeEmptyEndpoint(Object provider, Direction side) {
        var frames = ProviderLookupFrames.current();
        var empty = frames.initialEmpty;
        frames.initialEmpty = null;
        return empty != null && empty.provider == provider && empty.face == side.getOpposite() ? empty : null;
    }

    public void setInitialEmpty(EmptyEndpoint endpoint) {
        initialEmpty = endpoint;
    }

    public static void offerClosedReceiver(Object provider, Level level, BlockPos pos, Direction face,
            ChemicalReceiver receiver) {
        if (ProviderReceiverContinuation.connected() && level instanceof ServerLevel server
                && server.getServer().isSameThread() && pos.getClass() == BlockPos.class) {
            ProviderLookupFrames.current().initialReceiver = new ClosedReceiver(provider, level, pos, face, receiver);
        }
    }

    public static ClosedReceiver takeClosedReceiver(Object provider, Direction side) {
        var frames = ProviderLookupFrames.current();
        var receiver = frames.initialReceiver;
        frames.initialReceiver = null;
        return receiver != null && receiver.provider() == provider && receiver.face() == side.getOpposite()
                ? receiver : null;
    }

    public static boolean admitsClosedReceiver(IPatternDetails pattern) {
        return pattern != null && pattern.getClass() == AEProcessingPattern.class && PatternOwner.VERIFIED;
    }

    private static final class PatternOwner {
        private static final boolean VERIFIED = verify();

        private static boolean verify() {
            try {
                return AEProcessingPattern.class.getMethod("supportsPushInputsToExternalInventory")
                        .getDeclaringClass() == IPatternDetails.class
                        && OptionalAddonMixinContracts.matchesClass("ae2", "appeng/api/crafting/IPatternDetails.class",
                                "fe6b949d8fdb618e6939cf2d4f1b5f4b4080c9e5e7848f546130ba50f6b91fbb")
                        && ScopedTransformOwners.matchesPhysical(IPatternDetails.class.getName(), Set.of(), Set.of());
            } catch (NoSuchMethodException | RuntimeException | LinkageError unavailable) {
                return false;
            }
        }
    }

    public void setClosedReceiver(ClosedReceiver receiver) {
        closedReceiver = receiver;
    }

    public static void forgetColdTarget() {
        var frame = ProviderLookupFrames.current().block;
        if (frame != null) {
            frame.closedReceiver = null;
            frame.initialEmpty = null;
        }
    }

    private ProviderBlockObservation(ProviderLookupFrames frames) {
        this.frames = frames;
    }

    public static ProviderBlockObservation open() {
        var frames = ProviderLookupFrames.current();
        var frame = frames.idleBlock;
        frames.idleBlock = null;
        if (frame == null) frame = new ProviderBlockObservation(frames);
        frame.previous = frames.block;
        if (frame.previous != null) {
            frame.previous.initialEmpty = null;
            frame.previous.invalidate();
        }
        frames.block = frame;
        return frame;
    }

    public static boolean isAvailable() {
        return Support.APPLIED;
    }

    public static boolean hasConnectedLookup() {
        return Support.CHUNK_LOOKUP && ProviderChunkCacheAccess.supportsCurrentLayout();
    }

    public static boolean matchesCurrentFullChunk(
            Object expected, Object current, boolean full, long requestedPos, long cachedPos) {
        return expected != null && current == expected && full && requestedPos == cachedPos;
    }

    private static final class Support {
        private static final boolean APPLIED = detect();
        private static final boolean CHUNK_LOOKUP = APPLIED
                && FullChunkCache.class.isAssignableFrom(ServerChunkCache.class)
                && WorldChunkLookup.class.isAssignableFrom(Level.class);

        private static boolean detect() {
            try {
                return NativeLookup.class.isAssignableFrom(BlockApiCache.class);
            } catch (LinkageError ignored) {
                // Other AE2 distributions can omit or change the native lookup class.
                return false;
            }
        }
    }

    private static final class InitialWorldOwner {
        private static final String ACO = "ae2_crafting_optimizer.mixins.json:";
        private static final boolean VERIFIED = holderIsLevel() && owns(Level.class, "ProviderLevelChunkLookupMixin")
                && owns(LevelChunk.class, "ProviderBlockEntityAbsenceMixin");

        private static boolean owns(Class<?> type, String mixin) {
            return ScopedTransformOwners.matchesSingleWovenMixin(type.getName(), ACO + mixin);
        }

        private static boolean holderIsLevel() {
            for (var name : new String[]{"getBlockEntity", "m_7702_"}) {
                try {
                    return ServerLevel.class.getMethod(name, BlockPos.class).getDeclaringClass() == Level.class;
                } catch (NoSuchMethodException absent) {
                    // The Forge runtime and the development environment use different names.
                } catch (RuntimeException | LinkageError unavailable) {
                    return false;
                }
            }
            return false;
        }
    }

    private static final class AbsentWrapper {
        private static final String CACHE = "appeng.util.BlockApiCache";
        private static final String CACHE_OWNER = "ae2_crafting_optimizer.mixins.json:ProviderBlockApiLookupMixin";
        private static final Set<String> CACHE_OWNERS = Set.of(CACHE_OWNER);
        private static final String NATIVE_PARALLEL = "ae2machines.mixins.json:NativeParallelStorageMixin";
        private static final boolean PINNED_CACHE = OptionalAddonMixinContracts.matchesClass("ae2",
                CACHE.replace('.', '/') + ".class",
                "1214b1edc4e57816c0dcd16bc7bc31fdc55f712ee4806fd28d70356d127f7e8b");
        private static final boolean NATIVE_CACHE = verifiedCache();
        private static final class ClosedRoute {
            private static final boolean NATIVE_STORAGE =
                    ScopedTransformOwners.matchesPhysical(CACHE, CACHE_OWNERS, CACHE_OWNERS)
                            || ScopedTransformOwners.matchesSingleWovenMixin(CACHE, CACHE_OWNER);
            private static final Fields FIELDS = resolve();

            private record Fields(VarHandle level, VarHandle pos, VarHandle capability) {}

            private static Fields resolve() {
                if (!PINNED_CACHE || !(NATIVE_STORAGE || NATIVE_CACHE)) return null;
                try {
                    var type = BlockApiCache.class;
                    var lookup = MethodHandles.privateLookupIn(type, MethodHandles.lookup());
                    return new Fields(lookup.findVarHandle(type, "level", ServerLevel.class),
                            lookup.findVarHandle(type, "fromPos", BlockPos.class),
                            lookup.findVarHandle(type, "capability", Capability.class));
                } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
                    return null;
                }
            }

            private static boolean matches(BlockApiCache<?> cache, Level level, BlockPos position) {
                return NATIVE_STORAGE && capabilityAt(cache, level, position) == Capabilities.STORAGE;
            }

            private static Capability<?> capabilityAt(BlockApiCache<?> cache, Level level, BlockPos position) {
                var fields = FIELDS;
                if (fields == null || cache == null || cache.getClass() != BlockApiCache.class
                        || fields.level().get(cache) != level) return null;
                var pos = (BlockPos) fields.pos().get(cache);
                return pos != null && pos.getClass() == BlockPos.class && pos.equals(position)
                        ? (Capability<?>) fields.capability().get(cache) : null;
            }
        }

        private static boolean verifiedCache() {
            if (!PINNED_CACHE) return false;
            if (ScopedTransformOwners.matchesSingleWovenMixin(CACHE, CACHE_OWNER)) return true;
            // The pinned HEAD hook returns before consulting the level unless the capability is STORAGE.
            // Neither absence endpoint accepts STORAGE, and the original direct probe is kept.
            return OptionalAddonMixinContracts.matchesClass("ae2machines",
                    "com/syaru/ae2machines/mixin/NativeParallelStorageMixin.class",
                    "95957df871f567fb8a55fed985f68d127053272b65e97732a63a2b0971b4e213")
                    && (ScopedTransformOwners.matchesPhysical(CACHE, CACHE_OWNERS, Set.of(CACHE_OWNER, NATIVE_PARALLEL))
                        || ProviderLookupWitness.verified(CACHE));
        }

        private static final class Forge {
            private static final boolean VERIFIED = NATIVE_CACHE && owns("ae2",
                    "appeng.parts.automation.ForgeExternalStorageStrategy", "ForgeExternalStrategyCacheAccessor",
                    "fd9f6e8dbe6b2502033337db55060f86c432462a82910ccced5c4b929e1eb717");
        }

        private static final class Chemical {
            private static final boolean VERIFIED = NATIVE_CACHE && owns("appmek", APPMEK_STRATEGY,
                    "AppMekProviderLookupMixin", "507c16e924f7062fce1cf5085acb4c71451944d450d0dadd1434187c5948a7d8");
        }

        private static final class Energy {
            private static final String ROOT = "com.glodblock.github.appflux.";
            private static final String FACTORY = ROOT + "xmod.mek.MekEnergy";
            private static final String PORT = ROOT + "xmod.mek.MekInductionPortHandler";
            private static final String NULL_PORT = ROOT + "xmod.mek.NullEnergy";
            private static final String TILE = ROOT + "util.TileCache";
            private static final boolean VERIFIED = NATIVE_CACHE && owns("appflux", ENERGY_STRATEGY,
                    "AppliedFluxProviderLookupMixin", "22cb78ab294409d4cab0c09c2fa1b59af6059b631d7dd78b5eda0800f3aad8d2")
                    && unchangedDependencies();

            private static boolean unchangedDependencies() {
                return unchanged(FACTORY, "b78f51ca78b6c7723a203d63d42033c00bab68163ae38298f2e68f0b700a4a77")
                        && (ModList.get().isLoaded("mekanism")
                        ? unchanged(PORT, "655bc62e6142a1163837c6a2bcbaff3ff574ea8fedca3ff398cb11276479182a")
                            && unchanged(TILE, "87a650445dea394a3e4829c7a23ff49b5e240f90869e65d09211a998b8585621")
                        : unchanged(NULL_PORT, "d656d0c12d7942b678506952514419266c46fc372ef4513a977549907b7e374e"));
            }

            private static boolean unchanged(String type, String hash) {
                return OptionalAddonMixinContracts.matchesClass("appflux", type.replace('.', '/') + ".class", hash)
                        && ScopedTransformOwners.matchesPhysical(type, Set.of(), Set.of());
            }
        }

        private static boolean owns(String mod, String type, String mixin, String hash) {
            return OptionalAddonMixinContracts.matchesClass(mod, type.replace('.', '/') + ".class", hash)
                    && ScopedTransformOwners.matchesSingleWovenMixin(type, "ae2_crafting_optimizer.mixins.json:" + mixin);
        }
    }

    private static final class WovenAbsence {
        private static final boolean CACHE = ProviderLookupWitness.verified(ProviderLookupWitness.CACHE);
        private static final boolean FORGE = CACHE && ProviderLookupWitness.verified(ProviderLookupWitness.FORGE);
        private static final boolean CHEMICAL = CACHE && ProviderLookupWitness.verified(ProviderLookupWitness.CHEMICAL);
        private static final boolean ENERGY = CACHE && ProviderLookupWitness.verified(ProviderLookupWitness.ENERGY)
                && AbsentWrapper.Energy.unchangedDependencies();
    }

    public static boolean provesAirLookupFactory(String nestOwner) {
        return switch (nestOwner) {
            case "appeng.parts.automation.StackWorldBehaviors" ->
                WovenAbsence.FORGE || AbsentWrapper.Forge.VERIFIED;
            case "me.ramidzkh.mekae2.AppliedMekanistics" ->
                WovenAbsence.CHEMICAL || AbsentWrapper.Chemical.VERIFIED;
            case "com.glodblock.github.appflux.common.AFRegistryHandler" ->
                WovenAbsence.ENERGY || AbsentWrapper.Energy.VERIFIED;
            default -> false;
        };
    }

    public static boolean isChemicalCapability(Capability<?> capability) {
        return ModList.get().isLoaded("mekanism") && ChemicalCapabilities.matches(capability);
    }

    // Keep the optional Mekanism classes out of the always-loaded AE2 lookup Mixin.
    private static final class ChemicalCapabilities {
        private static boolean matches(Capability<?> capability) {
            return capability == mekanism.common.capabilities.Capabilities.GAS_HANDLER
                    || capability == mekanism.common.capabilities.Capabilities.INFUSION_HANDLER
                    || capability == mekanism.common.capabilities.Capabilities.PIGMENT_HANDLER
                    || capability == mekanism.common.capabilities.Capabilities.SLURRY_HANDLER;
        }

        private static boolean allAbsent(ChemicalReceiver receiver) {
            return receiver.aco$hasNoChemicalCapability(mekanism.common.capabilities.Capabilities.GAS_HANDLER)
                    && receiver.aco$hasNoChemicalCapability(mekanism.common.capabilities.Capabilities.INFUSION_HANDLER)
                    && receiver.aco$hasNoChemicalCapability(mekanism.common.capabilities.Capabilities.PIGMENT_HANDLER)
                    && receiver.aco$hasNoChemicalCapability(mekanism.common.capabilities.Capabilities.SLURRY_HANDLER);
        }
    }

    public static <C> C findDirect(Object owner, BlockApiCache<C> cache, Direction side) {
        var attempt = ProviderLookupFrames.current().block;
        if (attempt == null) return cache.find(side);
        return findDirect(attempt, owner, cache, side, ProviderReceiverContinuation.reachesFirstWrapper(),
                ProviderReceiverContinuation.hasClosedWrapperLoop()
                        || PatternTargetQueryScope.EMPTY_LANE_EXIT && ProviderLookupWitness.verified(ProviderLookupWitness.TARGET));
    }

    public static <C> C findDirectional(Object owner, BlockApiCache<C> cache, Direction side, boolean nativeStrategies) {
        var attempt = ProviderLookupFrames.current().block;
        if (attempt == null) return cache.find(side);
        return findDirect(attempt, owner, cache, side,
                nativeStrategies && ProviderReceiverContinuation.directionalReachesFirstWrapper(),
                nativeStrategies && ProviderReceiverContinuation.hasClosedDirectionalLoop());
    }

    private static <C> C findDirect(ProviderBlockObservation attempt, Object owner, BlockApiCache<C> cache,
            Direction side, boolean handoff, boolean closedWrapperLoop) {
        attempt.invalidate();
        if (attempt.expected != null) return cache.find(side);
        attempt.owner = owner;
        attempt.closedWrapperLoop = closedWrapperLoop;
        attempt.firstClosedWrapper = handoff;
        attempt.expected = cache;
        attempt.external = false;
        attempt.liveStorageHandoff = handoff;
        try {
            var empty = attempt.initialEmpty;
            attempt.initialEmpty = null;
            if (empty != null && empty.face == side && AbsentWrapper.ClosedRoute.matches(cache, empty.level, empty.pos)) {
                attempt.absentLevel = empty.level;
                attempt.absentPos = empty.pos;
                attempt.absentSide = side;
                if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.emptyLaneResult("empty_storage_from_machine");
                return null;
            }
            var closed = attempt.closedReceiver;
            attempt.closedReceiver = null;
            if (closed != null && closed.face() == side
                    && AbsentWrapper.ClosedRoute.matches(cache, closed.level(), closed.pos())) {
                // The preceding machine probe proved that it did not enter a capability callback.
                // Reuse only its world read. BlockApiCache still resolves STORAGE in the original place.
                if (InitialWorldOwner.VERIFIED) attempt.initialDirectReceiver = closed.live();
                if (closed.receiver().aco$hasNoProviderCapability(Capabilities.STORAGE)) {
                    if (handoff) {
                        var initial = attempt.initialDirectReceiver;
                        attempt.firstWrapperReceiver = initial != null ? initial : closed.live();
                    }
                    return null;
                }
            }
            C result = cache.find(side);
            if (result == null && attempt.directReceiverExcluded) attempt.firstWrapperReceiver = attempt.directReceiver;
            return result;
        } catch (RuntimeException | Error failure) {
            attempt.invalidate();
            throw failure;
        } finally {
            attempt.expected = null;
            attempt.initialDirectReceiver = null;
            attempt.directReceiver = null;
            attempt.directReceiverExcluded = false;
            attempt.liveStorageHandoff = false;
        }
    }

    public static void noteProviderStorageAbsence(BlockEntity receiver, Capability<?> capability) {
        if (capability != Capabilities.STORAGE) return;
        var attempt = ProviderLookupFrames.current().block;
        if (attempt != null && attempt.directReceiver != null && attempt.directReceiver.entity() == receiver
                && !attempt.readInterrupted) attempt.directReceiverExcluded = true;
    }

    public static void noteChemicalAbsence(BlockEntity receiver) {
        var attempt = ProviderLookupFrames.current().block;
        if (attempt != null && attempt.chemicalReceiver != null && attempt.chemicalReceiver.entity() == receiver
                && !attempt.readInterrupted) attempt.chemicalReceiverExcluded = true;
    }

    public static MEStorage createObservedWrapper(Object owner, ExternalStorageStrategy strategy,
            boolean extractableOnly, Runnable invalidationListener) {
        var attempt = ProviderLookupFrames.current().block;
        return createWrapper(attempt, owner, strategy, extractableOnly, invalidationListener);
    }

    boolean provesAbsentLanes(Object cacheOwner, ExternalStorageStrategy first, ExternalStorageStrategy second) {
        return holdsAbsence(cacheOwner) && provesAbsentLane(first)
                && (second == null || second == first || provesAbsentLane(second));
    }

    boolean provesEveryLaneAbsent(Object cacheOwner, Iterable<ExternalStorageStrategy> lanes) {
        if (!holdsAbsence(cacheOwner)) return false;
        for (var lane : lanes) {
            if (lane == null || !provesAbsentLane(lane)) return false;
        }
        return true;
    }

    private boolean holdsAbsence(Object cacheOwner) {
        if (owner != cacheOwner || expected != null || readingLevel != null || readInterrupted) {
            return PatternTargetQueryScope.emptyLaneDecline("empty_lane_observation_owner");
        }
        return absentLevel != null || PatternTargetQueryScope.emptyLaneDecline("empty_lane_no_absence");
    }

    private boolean provesAbsentLane(ExternalStorageStrategy strategy) {
        if (strategy.getClass() == ForgeExternalStorageStrategy.class) {
            if (!AbsentWrapper.Forge.VERIFIED && !WovenAbsence.FORGE) {
                return PatternTargetQueryScope.emptyLaneDecline("empty_lane_forge_owner");
            }
            return provesAbsentForge(strategy) || PatternTargetQueryScope.emptyLaneDecline("empty_lane_forge_endpoint");
        }
        if (APPMEK_STRATEGY.equals(strategy.getClass().getName())) {
            if (!AbsentWrapper.Chemical.VERIFIED && !WovenAbsence.CHEMICAL) {
                return PatternTargetQueryScope.emptyLaneDecline("empty_lane_chemical_owner");
            }
            return provesAbsentChemical(strategy) || PatternTargetQueryScope.emptyLaneDecline("empty_lane_chemical_endpoint");
        }
        if (strategy instanceof EnergyStrategy energy && ENERGY_STRATEGY.equals(strategy.getClass().getName())) {
            if (!AbsentWrapper.Energy.VERIFIED && !WovenAbsence.ENERGY) {
                return PatternTargetQueryScope.emptyLaneDecline("empty_lane_energy_owner");
            }
            return energy.aco$matchesAbsentEnergyFace(absentLevel, absentPos, absentSide)
                    || PatternTargetQueryScope.emptyLaneDecline("empty_lane_energy_endpoint");
        }
        return PatternTargetQueryScope.emptyLaneDecline("empty_lane_foreign_strategy");
    }

    private boolean provesAbsentForge(ExternalStorageStrategy strategy) {
        if (!(strategy instanceof StrategyCache access) || strategy.getClass() != ForgeExternalStorageStrategy.class
                || absentSide != access.aco$fromSide()) return false;
        var cache = access.aco$blockApiCache();
        return cache != null && cache.getClass() == BlockApiCache.class && cache instanceof NativeLookup endpoint
                && endpoint.aco$matchesAbsentFace(absentLevel, absentPos);
    }

    private boolean provesAbsentChemical(ExternalStorageStrategy strategy) {
        return strategy instanceof ChemicalStrategy chemical && APPMEK_STRATEGY.equals(strategy.getClass().getName())
                && chemical.aco$allChemicalFacesAbsent(absentLevel, absentPos, absentSide);
    }

    static MEStorage createWrapper(ProviderBlockObservation attempt, Object owner,
            ExternalStorageStrategy strategy, boolean extractableOnly, Runnable invalidationListener) {
        if (attempt == null) return strategy.createWrapper(extractableOnly, invalidationListener);
        if (!attempt.closedWrapperLoop && !attempt.firstClosedWrapper) attempt.clearAbsence();
        attempt.firstClosedWrapper = false;
        // The direct storage lookup has already checked the live block. A certified empty
        // strategy cannot call a receiver, install a listener, or change that observation.
        // Keep it for the next lane even when the energy or chemical strategy comes first.
        if (strategy != null && attempt.absentLevel != null && OrderedExecutionFeatures.crafting()
                && attempt.holdsAbsence(owner) && attempt.provesAbsentLane(strategy)) {
            if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.emptyLaneResult("empty_wrapper_from_live_probe");
            return null;
        }
        var observed = attempt.firstWrapperReceiver;
        boolean observedReceiver = observed != null && attempt.owner == owner && attempt.expected == null
                && !attempt.readInterrupted;
        if (observedReceiver
                && OrderedExecutionFeatures.crafting()
                && strategy instanceof ChemicalStrategy chemical && strategy.getClass().getName().equals(APPMEK_STRATEGY)
                && AbsentWrapper.Chemical.VERIFIED && !observed.entity().isRemoved()
                && chemical.aco$allChemicalFacesAbsent(observed.level(), observed.pos(), observed.face())
                && observed.entity() instanceof ChemicalReceiver receiver && ChemicalCapabilities.allAbsent(receiver)) {
            // A live item receiver can have no chemical ports. The reviewed AppMek loop
            // would return null after four empty lookups without constructing a facade.
            if (!attempt.closedWrapperLoop) attempt.firstWrapperReceiver = null;
            if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.emptyLaneResult("empty_chemical_at_live_receiver");
            return null;
        }
        if (observedReceiver
                && strategy != null && strategy.getClass() == ForgeExternalStorageStrategy.class
                && AbsentWrapper.Forge.VERIFIED && strategy instanceof StrategyCache access
                && observed.face() == access.aco$fromSide() && !observed.entity().isRemoved()
                && observed.entity() instanceof ChemicalReceiver receiver) {
            var capability = AbsentWrapper.ClosedRoute.capabilityAt(
                    access.aco$blockApiCache(), observed.level(), observed.pos());
            if ((capability == ForgeCapabilities.ITEM_HANDLER || capability == ForgeCapabilities.FLUID_HANDLER)
                    && receiver.aco$hasNoForgeStorageCapability(capability)) {
                if (!attempt.closedWrapperLoop) attempt.firstWrapperReceiver = null;
                if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.emptyLaneResult("empty_lane_at_live_receiver");
                return null;
            }
        }
        attempt.firstWrapperReceiver = null;
        if (observed == null || attempt.owner != owner || attempt.expected != null) {
            return createLiveWrapper(attempt, owner, strategy, extractableOnly, invalidationListener);
        }
        // Only the first certified native wrapper can consume the entity. Each capability and
        // wrapper callback still executes. Later lookups can therefore see a replacement.
        if (strategy.getClass() == ForgeExternalStorageStrategy.class && AbsentWrapper.Forge.VERIFIED
                || APPMEK_STRATEGY.equals(strategy.getClass().getName()) && AbsentWrapper.Chemical.VERIFIED) {
            attempt.wrapperReceiver = observed;
        }
        try {
            return createLiveWrapper(attempt, owner, strategy, extractableOnly, invalidationListener);
        } finally {
            attempt.wrapperReceiver = null;
        }
    }

    static void forgetWrapperObservation(ProviderBlockObservation attempt) {
        if (attempt != null) {
            attempt.firstClosedWrapper = false;
            attempt.closedWrapperLoop = false;
            attempt.invalidate();
        }
    }

    static void passFilteredWrapper(ProviderBlockObservation attempt) {
        if (attempt == null) return;
        attempt.firstClosedWrapper = false;
        if (!attempt.closedWrapperLoop) {
            attempt.firstWrapperReceiver = null;
            attempt.clearAbsence();
        }
    }

    private static MEStorage createLiveWrapper(ProviderBlockObservation attempt, Object owner,
            ExternalStorageStrategy strategy, boolean extractableOnly, Runnable invalidationListener) {
        if (attempt != null && (strategy instanceof ChemicalStrategy || strategy instanceof EnergyStrategy)
                && attempt.owner == owner && attempt.expected == null && attempt.chemicalStrategy == null
                && attempt.readingLevel == null && OrderedExecutionFeatures.crafting()
                && (strategy instanceof ChemicalStrategy ? APPMEK_STRATEGY : ENERGY_STRATEGY)
                        .equals(strategy.getClass().getName())
                && (strategy instanceof ChemicalStrategy && attempt.absentLevel != null || hasConnectedLookup())) {
            attempt.liveWrapperRead = true;
            try {
                return attempt.chemicalWrapper(strategy, extractableOnly, invalidationListener);
            } finally {
                attempt.liveWrapperRead = false;
            }
        }
        if (USE_APPMEK_LOOKUP && strategy instanceof ChemicalStrategy
                && strategy.getClass().getName().equals(APPMEK_STRATEGY) && hasConnectedLookup()) {
            if (attempt != null && attempt.owner == owner && attempt.expected == null
                    && attempt.chemicalStrategy == null) {
                return attempt.chemicalWrapper(strategy, extractableOnly, invalidationListener);
            }
            // Also cover sendStacksOut, whose native resolution has no outer observation.
            try (var lookup = open()) {
                lookup.owner = owner;
                return lookup.chemicalWrapper(strategy, extractableOnly, invalidationListener);
            }
        }
        if (attempt == null) return strategy.createWrapper(extractableOnly, invalidationListener);
        if (attempt.owner != owner || attempt.expected != null
                || strategy.getClass() != ForgeExternalStorageStrategy.class
                || !(strategy instanceof StrategyCache access)) {
            attempt.invalidate();
            try {
                return strategy.createWrapper(extractableOnly, invalidationListener);
            } finally {
                attempt.invalidate();
            }
        }
        var cache = access.aco$blockApiCache();
        attempt.expected = cache;
        attempt.external = true;
        attempt.expectedRead = false;
        boolean completed = false;
        try {
            var wrapper = strategy.createWrapper(extractableOnly, invalidationListener);
            if (!attempt.expectedRead) attempt.invalidate();
            else if (wrapper != null) attempt.clearAbsence();
            completed = true;
            return wrapper;
        } finally {
            if (!completed) attempt.invalidate();
            attempt.expected = null;
            attempt.external = false;
        }
    }

    private MEStorage chemicalWrapper(ExternalStorageStrategy strategy, boolean extractableOnly,
            Runnable invalidationListener) {
        chemicalStrategy = strategy;
        // Carry an empty result only inside this wrapper's native loop. The earlier
        // complete absence proof can decline the wrapper before entering this method.
        clearAbsence();
        try {
            return strategy.createWrapper(extractableOnly, invalidationListener);
        } finally {
            chemicalStrategy = null;
            invalidate();
        }
    }

    public static <C> C findChemical(ExternalStorageStrategy strategy, BlockApiCache<C> cache, Direction side) {
        var attempt = ProviderLookupFrames.current().block;
        if (attempt == null || attempt.chemicalStrategy != strategy || attempt.expected != null) {
            if (attempt != null) attempt.invalidate();
            return cache.find(side);
        }
        // A previous native form located a block type with no entity and returned null
        // before touching a Capability. The pinned strategy has no callbacks between forms.
        if (attempt.liveWrapperRead
                && strategy.getClass().getName().equals(APPMEK_STRATEGY)
                && cache.getClass() == BlockApiCache.class && cache instanceof NativeLookup lookup
                && AbsentWrapper.Chemical.VERIFIED
                && attempt.reusesChemicalAbsence(lookup, side)) return null;
        var observed = attempt.wrapperReceiver;
        if (observed != null && attempt.liveWrapperRead && !attempt.readInterrupted
                && observed.face() == side && !observed.entity().isRemoved()
                && AbsentWrapper.Chemical.VERIFIED && observed.entity() instanceof ChemicalReceiver receiver
                && cache instanceof NativeLookup lookup
                && lookup.aco$matchesAbsentChemicalFace(observed.level(), observed.pos())) {
            var capability = AbsentWrapper.ClosedRoute.capabilityAt(cache, observed.level(), observed.pos());
            if (capability != null && receiver.aco$hasNoChemicalCapability(capability)) {
                if (ProviderTransferTrace.REQUESTED) ProviderTransferTrace.emptyLaneResult("empty_form_at_live_receiver");
                return null;
            }
        }
        attempt.expected = cache;
        attempt.external = true;
        attempt.expectedRead = false;
        try {
            // A proven absent form between two native reads has no receiver callback.
            // A live/foreign capability consumes the observation before the next form.
            C handler = cache.find(side);
            if (!attempt.expectedRead) attempt.invalidate();
            else if (handler == null && attempt.chemicalReceiverExcluded) attempt.wrapperReceiver = attempt.chemicalReceiver;
            return handler;
        } catch (RuntimeException | Error failure) {
            attempt.invalidate();
            throw failure;
        } finally {
            attempt.expected = null;
            attempt.external = false;
            attempt.chemicalReceiver = null;
            attempt.chemicalReceiverExcluded = false;
        }
    }

    public static boolean isChemicalWrapperProbe(BlockApiCache<?> cache) {
        var attempt = ProviderLookupFrames.current().block;
        return attempt != null && attempt.liveWrapperRead && attempt.chemicalStrategy instanceof ChemicalStrategy
                && attempt.external && attempt.expected == cache && attempt.expectedRead && !attempt.readInterrupted
                && cache.getClass() == BlockApiCache.class && AbsentWrapper.Chemical.VERIFIED;
    }

    public static boolean isProviderStorageProbe(BlockApiCache<?> cache) {
        var attempt = ProviderLookupFrames.current().block;
        return attempt != null && attempt.expected == cache && !attempt.external && !attempt.readInterrupted
                && OrderedExecutionFeatures.crafting()
                && cache.getClass() == BlockApiCache.class && AbsentWrapper.NATIVE_CACHE;
    }

    public static BlockEntity locate(BlockApiCache<?> cache, ServerLevel level, BlockPos pos, Direction side,
            boolean nativeExternalCapability) {
        var attempt = ProviderLookupFrames.current().block;
        if (attempt == null) return level.getBlockEntity(pos);
        // The additional owner hooks must not invoke user-defined BlockPos accessors or equality.
        if (attempt.expected != cache || attempt.readingLevel != null
                || (attempt.liveWrapperRead && (pos == null || pos.getClass() != BlockPos.class))
                || (attempt.external && !nativeExternalCapability && attempt.chemicalStrategy == null)) {
            attempt.invalidate();
            return level.getBlockEntity(pos);
        }
        if (attempt.external) attempt.expectedRead = true;
        var direct = attempt.initialDirectReceiver;
        attempt.initialDirectReceiver = null;
        if (direct != null && !attempt.external && !attempt.readInterrupted && direct.level() == level
                && direct.face() == side && pos.getClass() == BlockPos.class && pos.equals(direct.pos())
                && !direct.entity().isRemoved()) {
            if (attempt.liveStorageHandoff && isProviderStorageProbe(cache)) attempt.directReceiver = direct;
            return direct.entity();
        }
        var receiver = attempt.wrapperReceiver;
        attempt.wrapperReceiver = null;
        if (receiver != null && attempt.external && !attempt.readInterrupted && cache.getClass() == BlockApiCache.class
                && cache instanceof NativeLookup lookup && receiver.level() == level && receiver.face() == side
                && pos.getClass() == BlockPos.class && pos.equals(receiver.pos())
                && (attempt.chemicalStrategy == null ? lookup.aco$matchesAbsentFace(level, pos)
                        : lookup.aco$matchesAbsentChemicalFace(level, pos)) && !receiver.entity().isRemoved()) {
            if (isChemicalWrapperProbe(cache)) attempt.chemicalReceiver = receiver;
            return receiver.entity();
        }
        if (attempt.external && attempt.chemicalStrategy == null && attempt.absentLevel != null
                && !attempt.readInterrupted && cache.getClass() == BlockApiCache.class
                && cache instanceof NativeLookup lookup && lookup.aco$matchesAbsentFace(level, pos)
                && attempt.reusesAbsence(level, pos, side) && AbsentWrapper.NATIVE_CACHE) {
            return null;
        }
        attempt.beginRead(level, pos);
        attempt.readingSide = side;
        try {
            var target = level.getBlockEntity(pos);
            if (attempt.liveStorageHandoff && !attempt.external && !attempt.readInterrupted
                    && target instanceof ChemicalReceiver && pos.getClass() == BlockPos.class
                    && level.getServer().isSameThread() && isProviderStorageProbe(cache)) {
                attempt.directReceiver = new LiveReceiver(level, pos, side, target);
            }
            if (target instanceof ChemicalReceiver && pos.getClass() == BlockPos.class
                    && level.getServer().isSameThread() && isChemicalWrapperProbe(cache)) {
                attempt.chemicalReceiver = new LiveReceiver(level, pos, side, target);
            }
            if (target == null && attempt.noEntityType && !attempt.readInterrupted) {
                attempt.publishAbsence(side, level.getServer().isSameThread());
            }
            if (target != null && attempt.readChunk != null && !attempt.readInterrupted) {
                attempt.publishChunk(attempt.readChunk);
            } else {
                attempt.clearChunk();
            }
            return target;
        } catch (RuntimeException | Error failure) {
            attempt.invalidate();
            throw failure;
        } finally {
            attempt.endRead();
        }
    }


    public static BlockEntity initialProviderBlock(Object provider, Level level, BlockPos pos) {
        boolean recordEmpty = ProviderReceiverContinuation.connectsInitialEmptyBlock() && InitialWorldOwner.VERIFIED;
        boolean fastChunk = USE_FIRST_FULL_CHUNK && hasConnectedLookup();
        if ((!fastChunk && !recordEmpty) || !OrderedExecutionFeatures.crafting()
                || level.getClass() != ServerLevel.class || pos == null || pos.getClass() != BlockPos.class) {
            return level.getBlockEntity(pos);
        }
        var frames = ProviderLookupFrames.current();
        frames.initialEmpty = null;
        if (frames.block != null || frames.firstBlockLevel != null) {
            if (frames.firstBlockLevel != null) frames.firstBlockInterrupted = true;
            return level.getBlockEntity(pos);
        }
        var previousLevel = frames.initialLevel;
        var previousPosition = frames.initialPosition;
        if (fastChunk) {
            frames.initialLevel = level;
            frames.initialPosition = pos;
        }
        if (recordEmpty && ((ServerLevel) level).getServer().isSameThread()) {
            frames.firstBlockLevel = level;
            frames.firstBlockPos = pos;
        }
        try {
            // The same Level method owns all height/thread checks, entity promotion and removal.
            var entity = level.getBlockEntity(pos);
            if (entity == null && frames.firstBlockNonEntity && !frames.firstBlockInterrupted) {
                frames.initialEmpty = new EmptyEndpoint(provider, level, pos);
            }
            return entity;
        } finally {
            frames.initialLevel = previousLevel;
            frames.initialPosition = previousPosition;
            frames.firstBlockLevel = null;
            frames.firstBlockPos = null;
            frames.firstBlockNonEntity = false;
            frames.firstBlockInterrupted = false;
        }
    }

    public static LevelChunk lookupChunk(Level level, BlockPos pos) {
        var frames = ProviderLookupFrames.current();
        // Consume this scope before accessing the resolver. A reentrant lookup owns its own read.
        if (frames.initialLevel == level && frames.initialPosition == pos) {
            frames.initialLevel = null;
            var current = liveFullChunk((ServerLevel) level, pos);
            return current != null ? current : level.getChunkAt(pos);
        }
        var attempt = frames.block;
        if (attempt == null || level.getClass() != ServerLevel.class
                || attempt.readingLevel != level
                || (attempt.liveWrapperRead ? pos != attempt.readingPos : !pos.equals(attempt.readingPos))
                || attempt.readInterrupted || !Support.CHUNK_LOOKUP) {
            return level.getChunkAt(pos);
        }
        var serverLevel = (ServerLevel) level;
        if (USE_FIRST_FULL_CHUNK) {
            var current = liveFullChunk(serverLevel, pos);
            if (current != null) {
                attempt.readChunk = current;
                return current;
            }
        } else if (attempt.reusesChunk(level, pos, attempt.readingSide)
                && serverLevel.getChunkSource() instanceof FullChunkCache cache) {
            var confirmed = cache.aco$confirmedProviderChunk(serverLevel, pos, attempt.observedChunk);
            if (confirmed != null) {
                attempt.readChunk = confirmed;
                return confirmed;
            }
        }
        LevelChunk chunk = level.getChunkAt(pos);
        attempt.readChunk = chunk;
        return chunk;
    }

    private static LevelChunk liveFullChunk(ServerLevel level, BlockPos pos) {
        var chunkSource = level.getChunkSource();
        return chunkSource.getClass() == ServerChunkCache.class && chunkSource instanceof FullChunkCache cache
                ? cache.aco$liveFullProviderChunk(level, pos) : null;
    }

    private boolean reusesChunk(Level level, BlockPos pos, Direction side) {
        return observedChunk != null && chunkLevel == level && chunkSide == side
                && (liveWrapperRead ? pos == chunkPos : pos.equals(chunkPos));
    }

    private void publishChunk(LevelChunk chunk) {
        observedChunk = chunk;
        chunkLevel = readingLevel;
        chunkPos = readingPos;
        chunkSide = readingSide;
    }

    public static void observedNonEntityBlock(LevelChunk chunk, BlockPos pos) {
        var frame = ProviderLookupFrames.current();
        if (frame.firstBlockPos == pos && frame.firstBlockLevel == chunk.getLevel()) frame.firstBlockNonEntity = true;
        var attempt = frame.block;
        if (attempt != null) attempt.observeBlockType(chunk.getLevel(), pos);
    }

    boolean reusesAbsence(Object level, BlockPos pos, Direction side) {
        return absentLevel == level && absentSide == side && pos.equals(absentPos);
    }

    boolean reusesChemicalAbsence(NativeLookup lookup, Direction side) {
        return readingLevel == null && !readInterrupted && absentLevel != null && absentSide == side
                && lookup.aco$matchesAbsentChemicalFace(absentLevel, absentPos);
    }

    void beginRead(Object level, BlockPos pos) {
        clearAbsence();
        readingLevel = level;
        readingPos = pos.immutable();
        readInterrupted = false;
    }

    void observeBlockType(Object level, BlockPos pos) {
        if (readingLevel == level && !readInterrupted
                && (liveWrapperRead ? pos == readingPos : pos.equals(readingPos))) noEntityType = true;
    }

    void publishAbsence(Direction side, boolean ownerThread) {
        if (!ownerThread || !noEntityType || readInterrupted) return;
        absentLevel = readingLevel;
        absentPos = readingPos;
        absentSide = side;
    }

    void endRead() {
        readingLevel = null;
        readingPos = null;
        readingSide = null;
        readChunk = null;
        noEntityType = false;
    }

    private void clearAbsence() {
        absentLevel = null;
        absentPos = null;
        absentSide = null;
        noEntityType = false;
    }

    void invalidate() {
        firstWrapperReceiver = null;
        wrapperReceiver = null;
        initialDirectReceiver = null;
        directReceiver = null;
        directReceiverExcluded = false;
        chemicalReceiver = null;
        chemicalReceiverExcluded = false;
        clearAbsence();
        clearChunk();
        if (readingLevel != null) readInterrupted = true;
    }

    private void clearChunk() {
        observedChunk = null;
        chunkLevel = null;
        chunkPos = null;
        chunkSide = null;
    }

    @Override
    public void close() {
        if (frames.owner != Thread.currentThread() || frames.block != this)
            throw new IllegalStateException("Unbalanced provider block observation");
        frames.block = previous;
        previous = null;
        owner = null;
        expected = null;
        external = false;
        expectedRead = false;
        chemicalStrategy = null;
        closedReceiver = null;
        initialEmpty = null;
        firstWrapperReceiver = null;
        wrapperReceiver = null;
        initialDirectReceiver = null;
        directReceiver = null;
        directReceiverExcluded = false;
        liveStorageHandoff = false;
        closedWrapperLoop = false;
        firstClosedWrapper = false;
        chemicalReceiver = null;
        chemicalReceiverExcluded = false;
        liveWrapperRead = false;
        readInterrupted = false;
        clearAbsence();
        clearChunk();
        endRead();
        frames.idleBlock = this;
    }
}
