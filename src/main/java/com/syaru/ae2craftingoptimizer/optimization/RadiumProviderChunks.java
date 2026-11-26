package com.syaru.ae2craftingoptimizer.optimization;

import java.lang.invoke.MethodHandles;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraftforge.fml.ModList;

/** Reads the installed Radium version's current first cache slot, with no copied cache. */
public final class RadiumProviderChunks {
    private static final RadiumProviderChunks UNAVAILABLE = new RadiumProviderChunks(null, null);
    private static final String SUPPORTED_VERSION = "0.12.4+git.26c9d8e";

    private final long[] keys;
    private final ChunkAccess[] chunks;

    private RadiumProviderChunks(long[] keys, ChunkAccess[] chunks) {
        this.keys = keys;
        this.chunks = chunks;
    }

    public static boolean usesAlternativeCache() {
        return Layout.ALTERNATIVE;
    }

    public static boolean supportsCurrentLayout() {
        return !Layout.ALTERNATIVE || Layout.FIELDS_PRESENT;
    }

    public static RadiumProviderChunks read(ServerChunkCache cache, MethodHandles.Lookup cacheLookup) {
        if (!Layout.FIELDS_PRESENT) return UNAVAILABLE;
        try {
            // The lookup comes from the method merged into ServerChunkCache itself.
            var keys = (long[]) cacheLookup.findVarHandle(ServerChunkCache.class, "cacheKeys", long[].class).get(cache);
            var chunks = (ChunkAccess[]) cacheLookup
                    .findVarHandle(ServerChunkCache.class, "cacheChunks", ChunkAccess[].class).get(cache);
            if (keys != null && keys.length == 4 && chunks != null && chunks.length == keys.length) {
                return new RadiumProviderChunks(keys, chunks);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            // A different layout must continue through the installed resolver.
        }
        return UNAVAILABLE;
    }

    public boolean confirms(BlockPos pos, LevelChunk observed) {
        return chunks != null && chunks[0] == observed
                && keys[0] == fullKey(pos.getX() >> 4, pos.getZ() >> 4, ChunkStatus.FULL.getIndex());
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

        private static boolean hasField(String name, Class<?> type) {
            try {
                return ServerChunkCache.class.getDeclaredField(name).getType() == type;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                return false;
            }
        }
    }
}
