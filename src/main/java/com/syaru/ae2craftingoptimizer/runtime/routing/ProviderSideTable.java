package com.syaru.ae2craftingoptimizer.runtime.routing;

import appeng.api.behaviors.ExternalStorageStrategy;
import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.AEKeyType;
import appeng.api.stacks.KeyCounter;
import appeng.util.CowMap;
import com.syaru.ae2craftingoptimizer.bridge.gtceu.GtMachineDirectSink;
import com.syaru.ae2craftingoptimizer.integration.DirectPushMachineLookupWitness;
import com.syaru.ae2craftingoptimizer.mekanism.MekanismDirectSink;
import com.syaru.ae2craftingoptimizer.optimization.CraftingMachineAdmission;
import com.syaru.ae2craftingoptimizer.optimization.ProviderBlockObservation;
import java.util.Map;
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

    public interface ChunkGeneration {
        long aco$beGeneration();
    }

    private record FactoryProof(Map<AEKeyType, ExternalStorageStrategy.Factory> entries, boolean owned) {}

    private static final class Entry {
        final LevelChunk chunk;
        final BlockPos position;
        final BlockEntity entity;
        final long generation;
        DirectPushRouter.Sink sink;
        MekanismDirectSink[] mekanismShapes;

        Entry(LevelChunk chunk, BlockPos position, BlockEntity entity, DirectPushRouter.Sink sink, long generation) {
            this.chunk = chunk;
            this.position = position;
            this.entity = entity;
            this.sink = sink;
            this.generation = generation;
        }
    }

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
    final DirectPushRouter.Offer offer = new DirectPushRouter.Offer(faces.length);
    private Direction directResidual;
    private final Runnable wakeProvider;
    private final boolean mekanismFaceBackoff;

    public ProviderSideTable(Runnable wakeProvider, boolean mekanismFaceBackoff) {
        this.wakeProvider = wakeProvider;
        this.mekanismFaceBackoff = mekanismFaceBackoff;
    }

    public boolean resetRejections() {
        boolean wasWaiting = false;
        for (var entry : faces) {
            wasWaiting |= resetRejections(entry);
        }
        return wasWaiting;
    }

    private static boolean resetRejections(Entry entry) {
        if (entry == null || !(entry.sink instanceof MekanismDirectSink sink)) return false;
        if (entry.mekanismShapes == null) return sink.resetRejections();
        boolean wasWaiting = false;
        for (var shape : entry.mekanismShapes) {
            if (shape != null) wasWaiting |= shape.resetRejections();
        }
        return wasWaiting;
    }

    private void forgetFace(int side) {
        resetRejections(faces[side]);
        faces[side] = null;
    }

    public static void publishFactories(CowMap<AEKeyType, ExternalStorageStrategy.Factory> registry) {
        factories = registry;
    }

    boolean mayOwnFace(ServerLevel level, BlockPos provider, Direction direction) {
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        int side = direction.ordinal();
        if (chunk == null) {
            forgetFace(side);
            return false;
        }
        var entity = chunk.getBlockEntities().get(pos);
        return mayOwnFace(chunk, pos, faces[side], entity);
    }

    private static boolean mayOwnFace(LevelChunk chunk, BlockPos pos, Entry known, BlockEntity entity) {
        if (known != null && known.sink instanceof MekanismDirectSink) return true;
        return entity == null ? known != null
                || (chunk.getBlockState(pos).isAir() && ownsAirLookups())
                : entity instanceof MekanismDirectSink.Owner
                    || AeInterfaceDirectSink.couldOwn(entity)
                    || entity.getClass().getName().equals(GtMachineDirectSink.BLOCK_ENTITY);
    }

    void directResidual(Direction direction) {
        directResidual = direction;
    }

    boolean ownsResidual(Direction direction) {
        return direction != null && directResidual == direction;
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
        int side = direction.ordinal();
        if (chunk == null) {
            forgetFace(side);
            return null;
        }
        // The identity check handles a same-tick replacement without rebinding on
        // unrelated block updates or an active-state toggle in this chunk.
        var entity = chunk.getBlockEntities().get(pos);
        return routeObserved(level, direction, inputs, chunk, pos, side, entity);
    }

    DirectPushRouter.Sink routeBoundFace(ServerLevel level, BlockPos provider, Direction direction,
            KeyCounter[] inputs) {
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        int side = direction.ordinal();
        if (chunk == null) {
            forgetFace(side);
            return null;
        }
        var entity = chunk.getBlockEntities().get(pos);
        if (!mayOwnFace(chunk, pos, faces[side], entity)) return null;
        return routeObserved(level, direction, inputs, chunk, pos, side, entity);
    }

    private DirectPushRouter.Sink routeObserved(ServerLevel level, Direction direction, KeyCounter[] inputs,
            LevelChunk chunk, BlockPos pos, int side, BlockEntity entity) {
        var known = faces[side];
        boolean sameReceiver = known != null && known.chunk == chunk && known.position.equals(pos)
                && entity == known.entity;
        if (known != null && known.sink instanceof MekanismDirectSink active) {
            if (!sameReceiver) {
                forgetFace(side);
                return null;
            }
            int shape = MekanismDirectSink.inputShape(inputs);
            if (shape < 0) return null;
            var cached = active.shape() == shape ? active
                    : known.mekanismShapes == null ? null : known.mekanismShapes[shape];
            if (cached != null && cached.isLive()) {
                known.sink = cached;
                DirectPushRouter.count(cached == active ? "directPush.boundFaceReuse" : "directPush.boundShapeReuse");
                return cached;
            }
            if (cached != null || !active.isLive()) {
                forgetFace(side);
                return null;
            }
            var rebound = MekanismDirectSink.bind(entity, direction.getOpposite(), shape, wakeProvider, mekanismFaceBackoff);
            if (!sameReceiver(level, pos, chunk, entity)) {
                forgetFace(side);
                return null;
            }
            if (rebound == null) return null;
            if (known.mekanismShapes == null && shape != active.shape()) {
                known.mekanismShapes = new MekanismDirectSink[MekanismDirectSink.INPUT_SHAPE_COUNT];
                known.mekanismShapes[active.shape()] = active;
            }
            if (known.mekanismShapes != null) known.mekanismShapes[shape] = rebound;
            known.sink = rebound;
            DirectPushRouter.count("directPush.boundFaceCreated");
            return rebound;
        }
        if (entity == null) return empty(level, chunk, pos, side, known);
        if (sameReceiver && known.sink.isLive()) {
            if (!known.sink.matches(inputs)) return null;
            DirectPushRouter.count("directPush.boundFaceReuse");
            return known.sink;
        }
        // This map read cannot create a block entity or load a chunk before delegation.
        var receiverSide = direction.getOpposite();
        DirectPushRouter.Sink sink;
        if (AeInterfaceDirectSink.couldOwn(entity)) {
            var receiver = AeInterfaceDirectSink.bindStorage(entity, receiverSide);
            sink = receiver != null && receiver.isLive() ? receiver : null;
        } else {
            sink = entity.getClass().getName().equals(GtMachineDirectSink.BLOCK_ENTITY)
                    ? GtMachineDirectSink.bind(entity, receiverSide, inputs)
                    : MekanismDirectSink.bind(entity, receiverSide, MekanismDirectSink.inputShape(inputs),
                        wakeProvider, mekanismFaceBackoff);
        }
        faces[side] = sink == null || !sameReceiver(level, pos, chunk, entity)
                ? null : new Entry(chunk, pos, entity, sink, 0);
        if (faces[side] != null) DirectPushRouter.count("directPush.boundFaceCreated");
        return faces[side] == null ? null : sink;
    }

    private static boolean sameReceiver(ServerLevel level, BlockPos pos, LevelChunk chunk, BlockEntity entity) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == chunk
                && chunk.getBlockEntities().get(pos) == entity;
    }

    boolean stillBound(ServerLevel level, BlockPos provider, Direction direction, DirectPushRouter.Sink sink) {
        return residual(level, provider, direction) == sink;
    }

    DirectPushRouter.Sink residual(ServerLevel level, BlockPos provider, Direction direction) {
        int side = direction.ordinal();
        var known = faces[side];
        if (known == null) return null;
        var pos = provider.relative(direction);
        var chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
        if (known.chunk != chunk || !known.position.equals(pos)) {
            forgetFace(side);
            return null;
        }
        if (known.sink == EmptySink.INSTANCE) return empty(level, chunk, pos, side, known);
        if (chunk.getBlockEntities().get(pos) != known.entity || !known.sink.isLive()) {
            forgetFace(side);
            return null;
        }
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
        return EmptySink.INSTANCE;
    }
}
