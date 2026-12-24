package com.syaru.ae2craftingoptimizer.compat.machines;

import com.lowdragmc.lowdraglib.networking.s2c.SPacketManagedPayload;
import com.lowdragmc.lowdraglib.syncdata.IManagedStorage;
import com.lowdragmc.lowdraglib.syncdata.blockentity.IAutoSyncBlockEntity;
import com.lowdragmc.lowdraglib.syncdata.managed.IRef;
import com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin;
import com.syaru.ae2craftingoptimizer.compat.shape.Bytecode;
import com.syaru.ae2craftingoptimizer.compat.shape.CompatOptions;
import com.syaru.ae2craftingoptimizer.compat.shape.ShapeMutations;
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
 *   <li>the structural checks pass on the production LDLib jar (1.0.40.b; 1.0.50 alike) and on the official-named
 *       development classes, and fail closed for a payload builder that keeps the dirty flags;</li>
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
        structure();
        options();
        System.out.println("LDLib sync fixture passed (0 -> 1 -> 0 trackers: skipped, built by LDLib, skipped; only dirty"
                + " flags cleared, no field read; force and custom sync data untouched; structure on the production"
                + " and development jars, fail-closed when broken; ldlib toggles)");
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

    private static void structure() throws IOException {
        String jar = System.getProperty("aco.ldlibJar");
        check(jar != null && Files.isRegularFile(Path.of(jar)), "production LDLib jar given: " + jar);
        try (ZipFile zip = new ZipFile(jar)) {
            Function<String, InputStream> production = name -> open(zip, name);
            check(AcoCompatMixinPlugin.compatible(PAYLOAD, production), "payload structure matches LDLib 1.0.40.b");
            check(AcoCompatMixinPlugin.compatible(TRACKING, production), "tracking structure matches LDLib 1.0.40.b");
            String payload = "com/lowdragmc/lowdraglib/networking/s2c/SPacketManagedPayload";
            byte[] uncleared = ShapeMutations.edit("of keeps the dirty flags", Bytecode.read(production, payload),
                    node -> {
                        var of = Bytecode.method(node, "of", null);
                        for (var insn : of.instructions.toArray()) {
                            if (Bytecode.invokes(insn, null, "clearSyncDirty", null)) {
                                of.instructions.set(insn, new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.POP));
                            }
                        }
                    }).bytes();
            Function<String, InputStream> changed = name -> name.equals(payload + ".class")
                    ? new ByteArrayInputStream(uncleared) : open(zip, name);
            check(!AcoCompatMixinPlugin.compatible(PAYLOAD, changed), "a payload that keeps the dirty flags: off");
        }
        check(!AcoCompatMixinPlugin.compatible(PAYLOAD, name -> null), "LDLib absent: off");
        check(!AcoCompatMixinPlugin.compatible(TRACKING, name -> null), "LDLib absent: off");
        check(AcoCompatMixinPlugin.compatible(PAYLOAD, ClassLoader::getSystemResourceAsStream),
                "the official-named development classes have the same structure: on");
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
