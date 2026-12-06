package com.syaru.ae2craftingoptimizer.optimization;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import com.syaru.ae2craftingoptimizer.integration.OptionalAddonMixinContracts;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.fml.ModList;

/** Reads the current native chunk cache, with no copied cache. */
public final class ProviderChunkCacheAccess {
    private static final ProviderChunkCacheAccess UNAVAILABLE = new ProviderChunkCacheAccess(null, null, null, null);
    private static final String SUPPORTED_VERSION = "0.12.4+git.26c9d8e";
    private static volatile boolean inaccessible;

    private final Thread ownerThread;
    private final long[] keys;
    private final ChunkAccess[] chunks;
    private final ChunkStatus[] statuses;

    private ProviderChunkCacheAccess(Thread ownerThread, long[] keys, ChunkAccess[] chunks, ChunkStatus[] statuses) {
        this.ownerThread = ownerThread;
        this.keys = keys;
        this.chunks = chunks;
        this.statuses = statuses;
    }

    public static boolean supportsCurrentLayout() {
        return !inaccessible && (!Layout.ALTERNATIVE || Layout.FIELDS_PRESENT);
    }

    public static ProviderChunkCacheAccess read(ServerChunkCache cache, MethodHandles.Lookup cacheLookup) {
        if (!supportsCurrentLayout()) return UNAVAILABLE;
        try {
            // The lookup comes from the method merged into ServerChunkCache itself.
            var thread = (Thread) field(cacheLookup, "f_8330_", "mainThread", Thread.class).get(cache);
            boolean radium = Layout.ALTERNATIVE;
            var keys = (long[]) (radium ? cacheLookup.findVarHandle(ServerChunkCache.class, "cacheKeys", long[].class)
                    : field(cacheLookup, "f_8337_", "lastChunkPos", long[].class)).get(cache);
            var chunks = (ChunkAccess[]) (radium
                    ? cacheLookup.findVarHandle(ServerChunkCache.class, "cacheChunks", ChunkAccess[].class)
                    : field(cacheLookup, "f_8339_", "lastChunk", ChunkAccess[].class)).get(cache);
            var statuses = radium ? null : (ChunkStatus[])
                    field(cacheLookup, "f_8338_", "lastChunkStatus", ChunkStatus[].class).get(cache);
            if (thread != null && keys != null && keys.length == 4 && chunks != null && chunks.length == keys.length
                    && (radium || (statuses != null && statuses.length == keys.length))) {
                return new ProviderChunkCacheAccess(thread, keys, chunks, statuses);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // A different layout must continue through the installed resolver.
        }
        inaccessible = true;
        return UNAVAILABLE;
    }

    private static VarHandle field(MethodHandles.Lookup lookup, String srg, String mapped, Class<?> type)
            throws NoSuchFieldException, IllegalAccessException {
        try {
            return lookup.findVarHandle(ServerChunkCache.class, srg, type);
        } catch (NoSuchFieldException absent) {
            return lookup.findVarHandle(ServerChunkCache.class, mapped, type);
        }
    }

    public boolean confirms(ServerLevel level, BlockPos pos, LevelChunk observed) {
        if (Thread.currentThread() != ownerThread || observed == null
                || chunks[0] != observed || observed.getLevel() != level) return false;
        return matchesFullPosition(level, pos);
    }

    public LevelChunk liveFullChunk(ServerLevel level, BlockPos pos) {
        if (Thread.currentThread() != ownerThread) return null;
        if (statuses == null && Layout.CERTIFIED_RADIUM) {
            long key = fullKey(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.FULL.getIndex());
            // Radium's hit loop returns the first non-null match without mutating its four entries.
            int slot = matchingSlot(keys, chunks, key);
            return slot >= 0 && chunks[slot] instanceof LevelChunk chunk && chunk.getLevel() == level ? chunk : null;
        }
        return chunks[0] instanceof LevelChunk chunk && chunk.getLevel() == level && matchesFullPosition(level, pos)
                ? chunk : null;
    }

    static int matchingSlot(long[] keys, Object[] chunks, long fullKey) {
        for (int slot = 0; slot < keys.length; slot++) {
            if (keys[slot] == fullKey && chunks[slot] != null) return slot;
        }
        return -1;
    }

    private boolean matchesFullPosition(ServerLevel level, BlockPos pos) {
        int x = pos.getX() >> 4;
        int z = pos.getZ() >> 4;
        if (statuses == null) return keys[0] == fullKey(x, z, ChunkStatus.FULL.getIndex());
        // The standard resolver increments its profiler before inspecting the same first FULL entry.
        return level.getProfiler() == InactiveProfiler.INSTANCE && statuses[0] == ChunkStatus.FULL
                && ChunkPos.asLong(x, z) == keys[0];
    }

    static long fullKey(int x, int z, int statusIndex) {
        return (x & 0x0FFF_FFFFL) | ((z & 0x0FFF_FFFFL) << 28) | ((long) statusIndex << 56);
    }

    private static final class Layout {
        private static final boolean ALTERNATIVE =
                ModList.get().isLoaded("radium") || ModList.get().isLoaded("lithium");
        private static final boolean SUPPORTED = ModList.get().getModContainerById("radium")
                .map(mod -> SUPPORTED_VERSION.equals(mod.getModInfo().getVersion().toString())).orElse(false)
                && !ModList.get().isLoaded("lithium");
        private static final boolean FIELDS_PRESENT = SUPPORTED
                && hasField("cacheKeys", long[].class) && hasField("cacheChunks", ChunkAccess[].class);
        private static final boolean CERTIFIED_RADIUM = FIELDS_PRESENT
                && OptionalAddonMixinContracts.matchesClass("radium",
                        "me/jellysquid/mods/lithium/mixin/world/chunk_access/ServerChunkManagerMixin.class",
                        "7c930dc612035cd2ef1d419eb5c8e7250bb29320390dfa8fd67d8508699eab4a")
                && OptionalAddonMixinContracts.matchesClass("radium",
                        "me/jellysquid/mods/lithium/mixin/world/chunk_access/WorldMixin.class",
                        "9a22cca95329a71617993058c74d11cb01a5f58a667ea1931686a52b6e988fb5");

        private static boolean hasField(String name, Class<?> type) {
            try {
                return ServerChunkCache.class.getDeclaredField(name).getType() == type;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                return false;
            }
        }
    }
}
