package com.syaru.ae2craftingoptimizer.compat;

import com.lowdragmc.lowdraglib.networking.s2c.SPacketManagedPayload;
import com.lowdragmc.lowdraglib.syncdata.IManagedStorage;
import com.lowdragmc.lowdraglib.syncdata.blockentity.IAutoSyncBlockEntity;
import com.lowdragmc.lowdraglib.syncdata.managed.IRef;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.zip.ZipFile;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntityType;

/**
 * LDLib sync of a chunk no player tracks ({@link LdlibSync}):
 * <ul>
 *   <li>trackers 0 -&gt; 1 -&gt; 0: with none, {@code of(entity, false)} clears exactly the dirty sync flags and
 *       reads no field; with one, LDLib builds and sends the payload itself, every flag left to it;</li>
 *   <li>{@code force}, and a block entity writing custom sync data, always stay LDLib's;</li>
 *   <li>the fingerprints match the production LDLib jar (1.0.40.b; 1.0.50 has the same bytes) and fail closed
 *       on any other bytes, the official-named development classes included;</li>
 *   <li>both features are on by default and turn off by {@code ldlib=false} or by their own names.</li>
 * </ul>
 */
public final class LdlibSyncFixture {
    private static final String PAYLOAD = "LdlibPayloadMixin";
    private static final String TRACKING = "LdlibTrackingSendMixin";

    private LdlibSyncFixture() {
    }

    public static void main(String[] args) throws IOException {
        trackerTransitions();
        staysLdlibs();
        fingerprints();
        options();
        System.out.println("LDLib sync fixture passed (0 -> 1 -> 0 trackers: skipped, built by LDLib, skipped; only dirty"
                + " flags cleared, no field read; force and custom sync data untouched; fingerprints on the production"
                + " jar, fail-closed otherwise; ldlib toggles)");
    }

    private static void trackerTransitions() {
        int[] trackers = {0};
        Predicate<IAutoSyncBlockEntity> watched = entity -> trackers[0] > 0;
        Entity entity = new Entity(true, false, true);
        SPacketManagedPayload unsent = LdlibSync.unsent(entity, false, watched);
        check(unsent != null && entity.cleared[0] == 1 && entity.cleared[2] == 1 && entity.cleared[1] == 0,
                "no tracker: exactly the dirty flags are cleared");
        check(entity.reads == 0 && !entity.dirty[0] && !entity.dirty[2], "no tracker: no field read or serialized");
        entity.dirty[1] = true;
        trackers[0] = 1;
        check(LdlibSync.unsent(entity, false, watched) == null, "one tracker: LDLib builds the payload itself");
        check(entity.dirty[1] && entity.cleared[1] == 0, "one tracker: LDLib's own flags untouched");
        trackers[0] = 0;
        check(LdlibSync.unsent(entity, false, watched) != null && !entity.dirty[1] && entity.cleared[1] == 1,
                "the last tracker gone: skipped again");
        check(LdlibSync.unsent(entity, false, watched) != null && entity.cleared[1] == 1,
                "nothing dirty: nothing cleared twice");
    }

    private static void staysLdlibs() {
        Entity entity = new Entity(true, true, true);
        check(LdlibSync.unsent(entity, true, e -> false) == null && entity.dirty[0], "force (an update tag) is LDLib's");
        check(LdlibSync.plain(Entity.class) && !LdlibSync.plain(Custom.class), "custom sync data detected");
        Custom custom = new Custom();
        check(LdlibSync.unsent(custom, false, e -> false) == null && custom.dirty[0],
                "a block entity writing custom sync data is LDLib's");
    }

    private static void fingerprints() throws IOException {
        String jar = System.getProperty("aco.ldlibJar");
        check(jar != null && Files.isRegularFile(Path.of(jar)), "production LDLib jar given: " + jar);
        try (ZipFile zip = new ZipFile(jar)) {
            Function<String, InputStream> production = name -> open(zip, name);
            check(AcoCompatMixinPlugin.compatible(PAYLOAD, production), "payload fingerprints match LDLib 1.0.40.b");
            check(AcoCompatMixinPlugin.compatible(TRACKING, production), "tracking fingerprint matches LDLib 1.0.40.b");
            Function<String, InputStream> changed = name -> name.endsWith("SPacketManagedPayload.class")
                    ? flipped(open(zip, name)) : open(zip, name);
            check(!AcoCompatMixinPlugin.compatible(PAYLOAD, changed), "a changed payload class turns it off");
        }
        check(!AcoCompatMixinPlugin.compatible(PAYLOAD, name -> null), "LDLib absent: off");
        check(!AcoCompatMixinPlugin.compatible(TRACKING, name -> null), "LDLib absent: off");
        check(!AcoCompatMixinPlugin.compatible(PAYLOAD, ClassLoader::getSystemResourceAsStream),
                "other bytes (official names of the development jar) fail closed");
    }

    private static void options() throws IOException {
        Path config = Files.createTempFile("aco-ldlib", ".properties");
        try {
            Map<String, String> mods = Map.of("ldlib", "1.0.40.b");
            CompatOptions plain = CompatOptions.read(config, mods);
            check(plain.disabled(PAYLOAD).isEmpty() && plain.disabled(TRACKING).isEmpty(), "on by default");
            check(!CompatOptions.read(config, Map.of()).disabled(PAYLOAD).isEmpty(), "LDLib not installed: off");
            Files.writeString(config, "LdlibPayloadMixin=false\n");
            CompatOptions one = CompatOptions.read(config, mods);
            check(!one.disabled(PAYLOAD).isEmpty() && one.disabled(TRACKING).isEmpty(), "each by its own name");
            Files.writeString(config, "ldlib=false\n");
            CompatOptions none = CompatOptions.read(config, mods);
            check(!none.disabled(PAYLOAD).isEmpty() && !none.disabled(TRACKING).isEmpty(), "both by one line");
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static InputStream open(ZipFile zip, String name) {
        try {
            var entry = zip.getEntry(name);
            return entry == null ? null : zip.getInputStream(entry);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** The class with one byte near its end changed: any other bytes, as a newer LDLib would bring. */
    private static InputStream flipped(InputStream original) {
        try (original) {
            byte[] bytes = original.readAllBytes();
            int at = bytes.length - 40;
            bytes[at] = (byte) (bytes[at] == 0x00 ? 0x01 : 0x00);
            return new ByteArrayInputStream(bytes);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** A block entity of LDLib's sync with three sync fields; it keeps LDLib's empty custom sync data. */
    static class Entity implements IAutoSyncBlockEntity {
        final boolean[] dirty;
        final int[] cleared = new int[3];
        int reads;
        private final IManagedStorage storage;

        Entity(boolean first, boolean second, boolean third) {
            dirty = new boolean[] {first, second, third};
            IRef[] refs = new IRef[3];
            for (int i = 0; i < refs.length; i++) {
                refs[i] = ref(i);
            }
            storage = (IManagedStorage) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] {IManagedStorage.class}, (p, m, a) -> switch (m.getName()) {
                        case "getSyncFields" -> refs;
                        default -> throw new AssertionError(m.getName());
                    });
        }

        private IRef ref(int index) {
            return (IRef) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {IRef.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "isSyncDirty" -> dirty[index];
                        case "clearSyncDirty" -> {
                            dirty[index] = false;
                            cleared[index]++;
                            yield null;
                        }
                        default -> {
                            reads++;
                            throw new AssertionError("read " + m.getName());
                        }
                    });
        }

        @Override
        public IManagedStorage getRootStorage() {
            return storage;
        }

        @Override
        public BlockEntityType<?> getBlockEntityType() {
            return null;
        }

        @Override
        public BlockPos getCurrentPos() {
            return BlockPos.ZERO;
        }
    }

    /** A block entity that writes custom sync data: LDLib builds its payload, always. */
    static final class Custom extends Entity {
        Custom() {
            super(true, false, false);
        }

        @Override
        public void writeCustomSyncData(CompoundTag tag) {
            tag.putBoolean("custom", true);
        }
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
