package com.syaru.ae2craftingoptimizer.compat.machines;

import com.lowdragmc.lowdraglib.networking.s2c.SPacketManagedPayload;
import com.lowdragmc.lowdraglib.syncdata.blockentity.IAsyncAutoSyncBlockEntity;
import com.lowdragmc.lowdraglib.syncdata.blockentity.IAutoSyncBlockEntity;
import com.lowdragmc.lowdraglib.syncdata.managed.IRef;
import com.lowdragmc.lowdraglib.syncdata.payload.ITypedPayload;
import com.syaru.ae2craftingoptimizer.runtime.audit.ForeignMixins;
import java.util.BitSet;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * LDLib's block entity sync (GTCEu machines) when no player tracks the chunk, on the server thread only.
 * LDLib sends a changed block entity's dirty sync fields to the players tracking its chunk; with none, the
 * packet was built, encoded and handed to Forge for nobody. Then:
 * <ul>
 *   <li>{@code SPacketManagedPayload.of(entity, false)} clears the dirty sync flags exactly as it would (each
 *       dirty field's {@code clearSyncDirty}, with its listener) and returns an empty payload, without reading
 *       or serializing a field ({@link #unsent});</li>
 *   <li>{@code Networking.sendToTrackingChunk} sends nothing, as Forge's tracking-chunk target would have
 *       reached nobody ({@link #unwatched}), so no packet is encoded.</li>
 * </ul>
 * A player who starts tracking the chunk later receives the whole state anyway: the chunk packet carries each
 * block entity's update tag, to which LDLib adds every sync field ({@code of(entity, true)}). Persistence is
 * untouched: LDLib's background scan, which also marks changed machines for saving, still runs every tick.
 * With any player tracking the chunk, off the server thread, in a level not a server level, with
 * {@code force}, for a block entity that writes custom sync data, or with a foreign mixin on these classes,
 * LDLib runs as it is.
 */
public final class LdlibSync {
    private static final BitSet NO_CHANGES = new BitSet(0);
    private static final ITypedPayload<?>[] NO_PAYLOADS = new ITypedPayload<?>[0];
    private static final Predicate<IAutoSyncBlockEntity> WATCHED = LdlibSync::watched;
    private static final boolean PAYLOADS = ForeignMixins.untouched(SPacketManagedPayload.class)
            && ForeignMixins.untouched(IAutoSyncBlockEntity.class)
            && ForeignMixins.untouched(IAsyncAutoSyncBlockEntity.class);
    private static final ClassValue<Boolean> PLAIN = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return plain(type);
        }
    };

    private LdlibSync() {
    }

    /**
     * {@code of(entity, force)}'s answer when no player tracks the entity's chunk, or null to build it as LDLib does.
     */
    public static SPacketManagedPayload unsent(IAutoSyncBlockEntity entity, boolean force) {
        return PAYLOADS ? unsent(entity, force, WATCHED) : null;
    }

    /** {@link #unsent} with {@code watched} telling whether a player may track the entity's chunk (fixtures). */
    static SPacketManagedPayload unsent(IAutoSyncBlockEntity entity, boolean force,
            Predicate<IAutoSyncBlockEntity> watched) {
        if (force || !PLAIN.get(entity.getClass()) || watched.test(entity)) {
            return null;
        }
        for (IRef ref : entity.getRootStorage().getSyncFields()) {
            if (ref.isSyncDirty()) {
                ref.clearSyncDirty();
            }
        }
        return new SPacketManagedPayload(entity.getBlockEntityType(), entity.getCurrentPos(), NO_CHANGES,
                NO_PAYLOADS, new CompoundTag());
    }

    /** Whether a packet for the players tracking {@code chunk} would reach nobody (known on the server thread). */
    public static boolean unwatched(LevelChunk chunk) {
        ServerLevel server = owned(chunk.getLevel());
        return server != null && (server.players().isEmpty() || untracked(server, chunk.getPos()));
    }

    /** Whether a player may track {@code entity}'s chunk; anything not known counts as yes. */
    static boolean watched(IAutoSyncBlockEntity entity) {
        ServerLevel server = owned(entity.getSelf().getLevel());
        return server == null || !server.players().isEmpty() && !untracked(server, chunkOf(entity.getCurrentPos()));
    }

    /** A block entity of {@code type} keeps LDLib's empty custom sync data and carries no foreign mixin. */
    static boolean plain(Class<?> type) {
        try {
            return type.getMethod("writeCustomSyncData", CompoundTag.class).getDeclaringClass()
                    == IAutoSyncBlockEntity.class && ForeignMixins.untouched(type);
        } catch (NoSuchMethodException | RuntimeException | LinkageError unknown) {
            return false;
        }
    }

    private static ChunkPos chunkOf(BlockPos pos) {
        return new ChunkPos(pos);
    }

    /** {@code level} as a server level read on its own server thread, or null. */
    private static ServerLevel owned(Level level) {
        return level instanceof ServerLevel server && server.getServer().isSameThread() ? server : null;
    }

    /** Forge's tracking-chunk target: the players the chunk map lists for {@code pos}. */
    private static boolean untracked(ServerLevel server, ChunkPos pos) {
        return server.getChunkSource().chunkMap.getPlayers(pos, false).isEmpty();
    }
}
