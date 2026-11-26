package com.syaru.ae2craftingoptimizer.optimization;

import java.lang.reflect.Field;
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
        return !Layout.ALTERNATIVE || (Layout.KEYS != null && Layout.CHUNKS != null);
    }

    public static RadiumProviderChunks read(ServerChunkCache cache) {
        if (Layout.KEYS == null || Layout.CHUNKS == null) return UNAVAILABLE;
        try {
            var keys = (long[]) Layout.KEYS.get(cache);
            var chunks = (ChunkAccess[]) Layout.CHUNKS.get(cache);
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
        private static final Field KEYS = field("cacheKeys", long[].class);
        private static final Field CHUNKS = field("cacheChunks", ChunkAccess[].class);

        private static Field field(String name, Class<?> type) {
            if (!SUPPORTED) return null;
            try {
                var field = ServerChunkCache.class.getDeclaredField(name);
                return field.getType() == type && field.trySetAccessible() ? field : null;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                return null;
            }
        }
    }
}
