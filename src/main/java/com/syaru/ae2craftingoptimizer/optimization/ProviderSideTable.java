package com.syaru.ae2craftingoptimizer.optimization;

import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.util.CowMap;
import com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness;
import com.syaru.ae2craftingoptimizer.integration.storage.InfinityRefreshTrace;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismDirectSink;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/** One owned route per provider face. An unavailable route is retried through the native provider. */
public final class ProviderSideTable {
    private static volatile CowMap<AEKeyType, ExternalStorageStrategy.Factory> factories;
    private static volatile FactoryProof lastFactories;
    private static final boolean COMPARE = Boolean.getBoolean("aco.measure.directPushCompareAdmission");
    private static long compareStart = Long.MIN_VALUE;
    private boolean freshEmpty;

    /** 隔離診断窓（初回からTICKS）の間だけtrue。フラグfalseでは即false。 */
    private static boolean comparing(ServerLevel level) {
        if (!COMPARE) return false;
        long now = level.getGameTime();
        if (compareStart == Long.MIN_VALUE) compareStart = now;
        return now - compareStart < InfinityRefreshTrace.TICKS;
    }

    private static void trace(String key) {
        InfinityRefreshTrace.count("directPushCompare." + key, 1);
    }

    public interface ChunkGeneration {
        long aco$beGeneration();
    }

    private record FactoryProof(Map<AEKeyType, ExternalStorageStrategy.Factory> entries, boolean owned) {}

    private record Entry(LevelChunk chunk, BlockPos position, BlockEntity entity,
            DirectPushRouter.Sink sink, long generation) {}

    enum EmptySink implements DirectPushRouter.Sink {
        INSTANCE;

        @Override public boolean isLive() { return true; }
        @Override public boolean matches(KeyCounter[] inputs) { return true; }
        @Override public boolean supports(AEKey key) { return false; }
        @Override public long insert(AEKey key, long amount, Actionable mode, IActionSource source) { return 0; }
        @Override public int preview(IPatternDetails pattern, KeyCounter[] inputs, IActionSource source) {
            return DirectPushRouter.REJECTED;
        }
    }

    private final Entry[] faces = new Entry[Direction.values().length];
    private Entry[] interfaceFaces;

    public static void publishFactories(CowMap<AEKeyType, ExternalStorageStrategy.Factory> registry) {
        factories = registry;
    }

    /** Owned target for one face: null only when proven empty; unknown goes to native once. */
    public PatternProviderTarget target(ServerLevel level, BlockPos provider, Direction direction, KeyCounter[] inputs,
            IActionSource source, List<GenericStack> pending, Supplier<PatternProviderTarget> nativeTarget) {
        boolean residual = pending != null;
        boolean diag = comparing(level);
        freshEmpty = false;
        var sink = residual ? residual(level, provider, direction) : route(level, provider, direction, inputs);
        if (sink == null) {
            DirectPushRouter.count(residual ? "directPush.residualNative" : "directPush.targetNative");
            if (!residual) return nativeTarget.get();
            if (diag) compareResidual(false, nativeTarget, "noBinding");
            return null;
        }
        if (sink == EmptySink.INSTANCE) {
            DirectPushRouter.count("directPush.targetEmpty");
            if (diag) {
                if (freshEmpty) trace(nativeTarget.get() == null ? "empty.nativeNull" : "empty.nativeNonNull");
                if (residual) compareResidual(false, nativeTarget, "empty");
            }
            return null;
        }
        if (residual) {
            for (var stack : pending) {
                if (!sink.supports(stack.what())) {
                    DirectPushRouter.count("directPush.residualKeyNative");
                    if (diag) compareResidual(false, nativeTarget, "keyNative");
                    return null;
                }
            }
        }
        DirectPushRouter.count(residual ? "directPush.residualSink" : "directPush.targetSink");
        if (diag && residual) compareResidual(true, nativeTarget, "sink");
        return new SinkTarget(sink, source, nativeTarget, residual, diag);
    }

    /** 残送: 実投入せず、同一束縛で対象キーを返せたか(newHas)と旧ターゲット有無を比較。 */
    private static void compareResidual(boolean newHas, Supplier<PatternProviderTarget> nativeTarget, String reason) {
        trace("residual." + reason);
        boolean oldHas = nativeTarget.get() != null;
        trace(newHas == oldHas ? "residual.targetMatch"
                : newHas ? "residual.targetMismatch.newOnly" : "residual.targetMismatch.oldOnly");
    }

    public static int preview(PatternProviderTarget target, IPatternDetails pattern, KeyCounter[] inputs) {
        return target instanceof SinkTarget s ? s.decide(pattern, inputs) : DirectPushRouter.FALLBACK;
    }

    /** 旧順序(inputs配列順→KeyCounter反復順)で各素材のSIMULATE>0を評価。 */
    private static boolean oldAcceptsAll(PatternProviderTarget old, KeyCounter[] inputs) {
        if (inputs == null) return true;
        for (var counter : inputs) {
            for (var e : counter) {
                if (old.insert(e.getKey(), e.getLongValue(), Actionable.SIMULATE) <= 0) return false;
            }
        }
        return true;
    }

    private static final class SinkTarget implements PatternProviderTarget {
        private final DirectPushRouter.Sink sink;
        private final IActionSource source;
        private final Supplier<PatternProviderTarget> nativeTarget;
        private final boolean diag;
        private boolean decided;
        private boolean useNative;
        private PatternProviderTarget resolved;

        SinkTarget(DirectPushRouter.Sink sink, IActionSource source, Supplier<PatternProviderTarget> nativeTarget,
                boolean bound, boolean diag) {
            this.sink = sink;
            this.source = source;
            this.nativeTarget = nativeTarget;
            this.decided = bound;
            this.diag = diag;
        }

        /** ACCEPTED/REJECTED返却直前に、同じ試行内で旧ターゲットを別変数に解決して比較。状態は変えない。 */
        private int compare(int p, IPatternDetails pattern, KeyCounter[] inputs) {
            if (!diag || (p != DirectPushRouter.ACCEPTED && p != DirectPushRouter.REJECTED)) return p;
            var old = nativeTarget.get();
            String r;
            if (old == null) {
                r = "oldMissing";
            } else {
                boolean oldOk = oldAcceptsAll(old, inputs);
                boolean newOk = p == DirectPushRouter.ACCEPTED;
                r = oldOk == newOk ? "match" : newOk ? "newOnly" : "oldOnly";
            }
            trace("admission." + sink.getClass().getName() + "." + r);
            return p;
        }

        private void toNative() {
            decided = true;
            if (useNative) return;
            useNative = true;
            DirectPushRouter.count("directPush.attemptNative");
            resolved = nativeTarget.get(); // null も記憶
        }

        int decide(IPatternDetails pattern, KeyCounter[] inputs) {
            if (!decided) {
                decided = true;
                if (sink.isLive()) {
                    int p = sink.preview(pattern, inputs, source);
                    if (p != DirectPushRouter.FALLBACK) return compare(p, pattern, inputs);
                }
                toNative();
            } else if (!useNative) {
                return compare(sink.preview(pattern, inputs, source), pattern, inputs);
            }
            // ネイティブ側は adapterAcceptsAll -> SIMULATE を通常どおり経由
            return resolved == null ? DirectPushRouter.REJECTED : DirectPushRouter.FALLBACK;
        }

        @Override public long insert(AEKey key, long amount, Actionable mode) {
            if (!decided && !sink.isLive()) toNative();
            decided = true;
            if (!useNative) return sink.insert(key, amount, mode, source);
            return resolved == null ? 0 : resolved.insert(key, amount, mode);
        }

        @Override public boolean containsPatternInput(Set<AEKey> keys) {
            toNative();
            return resolved != null && resolved.containsPatternInput(keys);
        }
    }

    public boolean hasInterfaceTarget(Direction direction) {
        return interfaceFaces != null && interfaceFaces[direction.ordinal()] != null;
    }

    public PatternProviderTarget interfaceTarget(ServerLevel level, BlockPos provider, Direction direction, IActionSource source) {
        int index = direction.ordinal();
        var known = interfaceFaces[index];
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (known.chunk != chunk || !known.position.equals(pos) || chunk.getBlockEntities().get(pos) != known.entity) {
            interfaceFaces[index] = null;
            return null;
        }
        var receiver = (AeInterfaceDirectSink) known.sink;
        if (!receiver.isStorageLive()) {
            receiver = rememberInterface(chunk, pos, known.entity, direction);
            if (receiver == null) return null;
        }
        DirectPushRouter.count("directPush.interfaceTargetReused");
        return receiver.nativeTarget(source);
    }

    private AeInterfaceDirectSink rememberInterface(LevelChunk chunk, BlockPos pos, BlockEntity block, Direction direction) {
        var receiver = AeInterfaceDirectSink.bindStorage(block, direction.getOpposite());
        if (receiver != null) {
            if (interfaceFaces == null) interfaceFaces = new Entry[faces.length];
            interfaceFaces[direction.ordinal()] = new Entry(chunk, pos, block, receiver, 0);
            DirectPushRouter.count("directPush.interfaceTargetBound");
        } else if (interfaceFaces != null) {
            interfaceFaces[direction.ordinal()] = null;
        }
        return receiver;
    }

    private static boolean ownsAirLookups() {
        var registry = factories;
        if (registry == null) {
            DirectPushRouter.count("directPush.emptyRegistryUnavailable");
            return false;
        }
        if (!DirectPushMachineLookupWitness.verified() && !CraftingMachineAdmission.usesNativeMachineLookup()) {
            DirectPushRouter.count("directPush.emptyMachineLookupUnproven");
            return false;
        }
        var entries = registry.getMap();
        var proof = lastFactories;
        if (proof == null || proof.entries() != entries) {
            boolean owned = !entries.isEmpty();
            for (var factory : entries.values()) {
                var owner = factory.getClass().getNestHost().getName();
                if (!ProviderBlockObservation.provesAirLookupFactory(owner)) {
                    DirectPushRouter.count("directPush.emptyFactoryUnproven:" + owner);
                    owned = false;
                    break;
                }
            }
            lastFactories = proof = new FactoryProof(entries, owned);
        }
        return proof.owned();
    }

    DirectPushRouter.Sink route(ServerLevel level, BlockPos provider, Direction direction, KeyCounter[] inputs) {
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (chunk == null) return null;
        int side = direction.ordinal();
        // The identity check handles a same-tick replacement without rebinding on
        // unrelated block updates or an active-state toggle in this chunk.
        var entity = chunk.getBlockEntities().get(pos);
        var known = faces[side];
        if (entity == null) {
            return empty(level, chunk, pos, side, known);
        }
        if (known != null && known.chunk == chunk && known.position.equals(pos) && entity == known.entity
                && known.sink.isLive()) {
            if (!known.sink.matches(inputs)) return null;
            DirectPushRouter.count("directPush.boundFaceReuse");
            return known.sink;
        }
        // This map read cannot create a block entity or load a chunk before delegation.
        var receiverSide = direction.getOpposite();
        DirectPushRouter.Sink sink;
        if (AeInterfaceDirectSink.couldOwn(entity)) {
            var previous = interfaceFaces == null ? null : interfaceFaces[side];
            AeInterfaceDirectSink receiver = previous != null && previous.chunk == chunk && previous.entity == entity
                    && previous.position.equals(pos) ? (AeInterfaceDirectSink) previous.sink : null;
            if (receiver == null || !receiver.isStorageLive()) receiver = rememberInterface(chunk, pos, entity, direction);
            sink = receiver != null && receiver.isLive() ? receiver : null;
        } else {
            sink = entity.getClass().getName().equals(GtMachineDirectSink.BLOCK_ENTITY)
                    ? GtMachineDirectSink.bind(entity, receiverSide, inputs) : MekanismDirectSink.bind(entity, receiverSide, inputs);
        }
        faces[side] = sink == null || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != chunk
                || chunk.getBlockEntities().get(pos) != entity ? null : new Entry(chunk, pos, entity, sink, 0);
        if (faces[side] != null) DirectPushRouter.count("directPush.boundFaceCreated");
        return faces[side] == null ? null : sink;
    }

    DirectPushRouter.Sink residual(ServerLevel level, BlockPos provider, Direction direction) {
        var known = faces[direction.ordinal()];
        if (known == null) return null;
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (known.chunk != chunk || !known.position.equals(pos)) return null;
        if (known.sink == EmptySink.INSTANCE) return empty(level, chunk, pos, direction.ordinal(), known);
        if (chunk.getBlockEntities().get(pos) != known.entity
                || !known.sink.isLive()) return null;
        return known.sink;
    }

    private DirectPushRouter.Sink empty(ServerLevel level, LevelChunk chunk, BlockPos pos, int side, Entry known) {
        if (level.getClass() != ServerLevel.class || chunk.getClass() != LevelChunk.class
                || !(chunk instanceof ChunkGeneration versions) || !ownsAirLookups()
                || chunk.getBlockEntities().containsKey(pos) || chunk.getBlockEntityNbt(pos) != null) {
            faces[side] = null;
            return null;
        }
        long generation = versions.aco$beGeneration();
        if (known != null && known.sink == EmptySink.INSTANCE && known.chunk == chunk
                && known.position.equals(pos) && known.generation == generation) {
            DirectPushRouter.count("directPush.emptyFaceReuse");
            return EmptySink.INSTANCE;
        }
        var block = chunk.getBlockState(pos).getBlock();
        if (block != Blocks.AIR && block != Blocks.CAVE_AIR && block != Blocks.VOID_AIR) {
            faces[side] = null;
            return null;
        }
        faces[side] = new Entry(chunk, pos, null, EmptySink.INSTANCE, generation);
        DirectPushRouter.count("directPush.emptyFaceBound");
        freshEmpty = true;
        return EmptySink.INSTANCE;
    }
}
