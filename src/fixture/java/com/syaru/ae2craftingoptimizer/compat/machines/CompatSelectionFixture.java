package com.syaru.ae2craftingoptimizer.compat.machines;

import com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin;
import com.syaru.ae2craftingoptimizer.compat.mekanism.MekOutputs;
import com.syaru.ae2craftingoptimizer.compat.mekanism.MekSides;
import com.syaru.ae2craftingoptimizer.compat.shape.ClassShape;
import com.syaru.ae2craftingoptimizer.compat.shape.CompatOptions;
import com.syaru.ae2craftingoptimizer.compat.shape.MatrixVersions;
import com.syaru.ae2craftingoptimizer.compat.shape.Need;
import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import mekanism.api.RelativeSide;
import mekanism.common.tile.component.config.ConfigInfo;
import mekanism.common.tile.component.config.DataType;
import mekanism.common.tile.component.config.slot.ISlotInfo;
import net.minecraft.core.Direction;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/** Distinguish the provider implementation from unrelated changes, without loading optional mod classes. */
public final class CompatSelectionFixture {
    private static final String EAE = "expatternprovider";
    private static final String MATRIX = "MatrixInputsMixin";
    private static final String CUTTER = "CutterInputsMixin";

    private CompatSelectionFixture() {
    }

    public static void main(String[] args) throws Exception {
        versions();
        features();
        extendedAePlus();
        members();
        directions();
        gtReplacement();
        gtInheritance();
        threadContext();
        System.out.println("Compat selection passed: version, fallback, per-feature toggles and all 36 orientations");
    }

    private static void versions() {
        for (String old : List.of("1.20-1.4.15-forge", "1.20.1-1.4.16-forge", "1.4.9", "1.4.1", "unknown")) {
            check(!MatrixVersions.cached(old), old);
        }
        for (String current : List.of("1.20-1.4.17-forge", "1.4.17", "1.20.1-1.4.20-forge", "1.4.100",
                "1.5.0", "2.0.0")) {
            check(MatrixVersions.cached(current), current);
        }
    }

    private static void features() throws Exception {
        Path config = Files.createTempFile("aco-compat", ".properties");
        try {
            Map<String, String> mods = Map.of(EAE, "1.20-1.4.15-forge", "gtceu", "7.5.3", "mekanism", "10.4.16");
            CompatOptions absent = CompatOptions.read(config, Map.of());
            check(!absent.disabled(CUTTER).isEmpty(), "absent");
            check(!absent.disabled("MekSlotsMixin").isEmpty(), "no Mekanism");
            check(!CompatOptions.read(config, Map.of("apoex", "0.1.0-beta")).disabled("ApoExTileContextMixin").isEmpty(),
                    "context also needs Mekanism");
            CompatOptions old = CompatOptions.read(config, mods);
            check(old.disabled(MATRIX).isEmpty() && old.disabled(CUTTER).isEmpty(), "pre-cache");
            check(!old.disabled("CutterLookupMixin").isEmpty(), "requires OC");
            CompatOptions modern = CompatOptions.read(config, Map.of(EAE, "1.20-1.4.17-forge"));
            check(modern.disabled(MATRIX).isEmpty() && modern.disabled(CUTTER).isEmpty(), "the structure decides, no version");
            Files.writeString(config, "extendedae=false\nmekanism=auto\ngtceu=false\nMekSlotsMixin=false\n");
            CompatOptions toggled = CompatOptions.read(config, mods);
            check(!toggled.disabled(CUTTER).isEmpty() && !toggled.disabled(MATRIX).isEmpty(), "alias");
            check(!toggled.disabled("MekSlotsMixin").isEmpty(), "individual");
            check(toggled.disabled("MekanismConfigGenMixin").isEmpty(), "independent");
            check("configuration".equals(toggled.disabled("GtSplitTanksMixin")), "off with GTCEu's own key");
            check(old.disabled("GtSplitTanksMixin").isEmpty(), "crafts over several tanks: on unless turned off");
            check("not installed".equals(absent.disabled("GtSplitTanksMixin")), "never without GTCEu");
            Files.writeString(config, "compat.gtceu.splitTanks=false\n");
            CompatOptions unsplit = CompatOptions.read(config, mods);
            check("configuration".equals(unsplit.disabled("GtSplitTanksMixin"))
                    && unsplit.disabled("GtMachineGenMixin").isEmpty(), "its own key turns it off alone");
            check(old.disabled("GtBufferMixin").isEmpty() && old.disabled("GtBufferSlotMixin").isEmpty(), "pattern buffers: on");
            for (String off : List.of("compat.gtceu.bufferBatch=false", "GtBufferSlotMixin=false", "gtceu=false")) {
                Files.writeString(config, off + "\n");
                CompatOptions unbatched = CompatOptions.read(config, mods);
                check("configuration".equals(unbatched.disabled("GtBufferMixin"))
                        && "configuration".equals(unbatched.disabled("GtBufferSlotMixin")), off + ": both off");
            }
            check(!toggled.disabled("GtMachineGenMixin").isEmpty() && !toggled.disabled("GtCoverGenMixin").isEmpty(),
                    "both hooks off");
        } finally {
            Files.deleteIfExists(config);
        }
    }

    /**
     * ExtendedAE Plus: each pair (1.5.5, 1.6.4) switches as one by configuration, the mod key turns off all four, and
     * without the mod none applies. Which pair a build gets is its shape's choice ({@code ShapeCompatFixture}).
     */
    static void extendedAePlus() throws Exception {
        Path config = Files.createTempFile("aco-compat", ".properties");
        try {
            Map<String, String> mods = Map.of("extendedae_plus", "1.6.4");
            List<String> all = List.of("InfinityCellTrackingMixin", "InfinityStorageManagerGenMixin",
                    "InfinitySplitCellTrackingMixin", "InfinitySplitStorageManagerGenMixin");
            for (String mixin : all) {
                check(CompatOptions.read(config, mods).disabled(mixin).isEmpty(), mixin + " on by configuration");
                check("not installed".equals(CompatOptions.read(config, Map.of()).disabled(mixin)), mixin + " absent");
                check(CompatOptions.read(config, mods).label(mixin).equals("extendedae_plus@1.6.4"), mixin + " label");
            }
            Files.writeString(config, "InfinitySplitCellTrackingMixin=false\n");
            CompatOptions split = CompatOptions.read(config, mods);
            check("configuration".equals(split.disabled("InfinitySplitCellTrackingMixin"))
                    && "configuration".equals(split.disabled("InfinitySplitStorageManagerGenMixin")), "1.6.4 pair off as one");
            check(split.disabled("InfinityCellTrackingMixin").isEmpty()
                    && split.disabled("InfinityStorageManagerGenMixin").isEmpty(), "1.5.5 pair independent");
            Files.writeString(config, "InfinityStorageManagerGenMixin=false\n");
            CompatOptions legacy = CompatOptions.read(config, mods);
            check("configuration".equals(legacy.disabled("InfinityCellTrackingMixin"))
                    && legacy.disabled("InfinitySplitCellTrackingMixin").isEmpty(), "1.5.5 pair off as one");
            Files.writeString(config, "extendedae_plus=false\n");
            for (String mixin : all) {
                check("configuration".equals(CompatOptions.read(config, mods).disabled(mixin)), mixin + " off by mod key");
            }
        } finally {
            Files.deleteIfExists(config);
        }
    }

    private static void members() throws Exception {
        ClassShape contract = new ClassShape("demo/Host").method("read", "()I", Need.number(1));
        check(contract.problem(k -> new ByteArrayInputStream(bytes("read", 1, "renamed", 4))).isEmpty(),
                "unrelated change");
        check(!contract.problem(k -> new ByteArrayInputStream(bytes("read", 2, "tooltip", 0))).isEmpty(),
                "changed result");
        check(!contract.problem(k -> new ByteArrayInputStream(bytes("other", 1, "tooltip", 0))).isEmpty(),
                "removed method");
        check(contract.problem(k -> null).startsWith("unavailable"), "no resource");
        check(contract.problem(k -> new ByteArrayInputStream(new byte[]{1, 2, 3})).startsWith("unavailable"),
                "unreadable");
        check(!AcoCompatMixinPlugin.compatible("Unknown", k -> null), "unrecognized feature");
    }

    private static byte[] bytes(String important, int a, String other, int b) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "demo/Host", null, "java/lang/Object", null);
        method(writer, other, b);
        method(writer, important, a);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void method(ClassWriter writer, String name, int value) {
        var method = writer.visitMethod(Opcodes.ACC_PUBLIC, name, "()I", null, null);
        method.visitCode();
        method.visitInsn(Opcodes.ICONST_0 + value);
        method.visitInsn(Opcodes.IRETURN);
        method.visitMaxs(1, 1);
        method.visitEnd();
    }

    private static void directions() {
        Map<RelativeSide, List<Integer>> slots = new EnumMap<>(RelativeSide.class);
        for (Direction facing : Direction.values()) {
            for (Direction face : Direction.values()) {
                RelativeSide side = RelativeSide.fromDirections(facing, face);
                check(MekSides.slots(slots, facing, face).isEmpty(), "absent side");
                List<Integer> row = List.of(side.ordinal());
                slots.put(side, row);
                check(MekSides.slots(slots, facing, face) == row, "same slots");
                slots.clear();
            }
        }
    }

    /** All six facings and all subsets of their sides, compared to this version of Mekanism. */
    public static void outputs() {
        var live = new EnumMap<RelativeSide, DataType>(RelativeSide.class);
        var types = new EnumMap<DataType, ISlotInfo>(DataType.class);
        var token = new ISlotInfo() {
            @Override public boolean canInput() { return true; }
            @Override public boolean canOutput() { return true; }
        };
        for (Direction direction : Direction.values()) {
            ConfigInfo reference = new ConfigInfo(() -> direction);
            types.clear();
            MekOutputs cached = new MekOutputs(types);
            check(cached.copy().equals(reference.getSupportedDataTypes()), "unconfigured");
            for (DataType type : List.of(DataType.INPUT, DataType.OUTPUT, DataType.INPUT_OUTPUT)) {
                reference.addSlotInfo(type, token);
                types.put(type, token);
                check(!cached.current(types), "new data type invalidates");
                cached = new MekOutputs(types);
                check(cached.copy().equals(reference.getSupportedDataTypes()), "same types");
                cached.copy().clear();
                check(cached.copy().equals(reference.getSupportedDataTypes()), "separate mutable result");
            }
            for (int mask = 0; mask < 64; mask++) {
                for (RelativeSide side : RelativeSide.values()) {
                    DataType type = (mask & 1 << side.ordinal()) == 0 ? DataType.INPUT : DataType.OUTPUT;
                    reference.setDataType(type, side);
                    live.put(side, type);
                }
                var actual = MekOutputs.sides(live, direction, DataType.OUTPUT);
                var expected = reference.getSidesForData(DataType.OUTPUT);
                check(actual.equals(expected), "live output mask " + direction + " " + mask);
                if (!actual.isEmpty()) {
                    check(actual instanceof EnumSet<?>, "nonempty result is an EnumSet");
                    actual.clear();
                    check(MekOutputs.sides(live, direction, DataType.OUTPUT).equals(expected), "caller mutation isolated");
                }
            }
        }
        System.out.println("  384 output masks and live type changes equal Mekanism");
    }

    /** Even equal keys have different identities in GT's Reference2ObjectOpenHashMap. */
    private static void gtReplacement() {
        var map = new it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap<String, Object>();
        String first = new String("energy");
        String second = new String("energy");
        map.put(first, new Object());
        check(!GtCapabilities.matches(map, null), "initial key");
        String[] original = {first};
        check(GtCapabilities.matches(map, original), "unchanged key");
        map.clear();
        map.put(second, new Object());
        check(!GtCapabilities.matches(map, original), "replacement at the same size");
        map.put(first, new Object());
        String[] two = {first, second};
        check(!GtCapabilities.matches(map, original) && GtCapabilities.matches(map, two), "extra capability");
        map.remove(first);
        check(!GtCapabilities.matches(map, two), "removal");
    }

    /** Method inheritance, rather than a list of patch releases or one concrete implementation. */
    private static void gtInheritance() throws Exception {
        for (String changed : List.of("getCapabilities", "getHandlerMap", "doesCapabilityBypassDistinct")) {
            check(!GtCapabilities.inheritsReads(new ClassReader(bytes(changed, 1, "tooltip", 2))),
                    "custom GT lookup " + changed);
        }
        check(GtCapabilities.inheritsReads(new ClassReader(bytes("setBuffer", 1, "isDistinct", 0))),
                "unrelated changes keep GT's standard capability lookup");
        for (String name : List.of("InternalSlotRecipeHandler$SlotRHL", "ProxySlotRecipeHandler$ProxyRHL")) {
            String path = "com/gregtechceu/gtceu/integration/ae2/machine/trait/" + name + ".class";
            try (var file = ClassLoader.getSystemResourceAsStream(path)) {
                check(file != null && GtCapabilities.inheritsReads(new ClassReader(file)), "actual GT buffer: " + name);
            }
        }
    }

    private static void threadContext() throws Exception {
        ThreadLocal<Object> storage = TileContext.create();
        Object first = new Object();
        TileContext.attach();
        storage.set(first);
        var child = new java.util.concurrent.FutureTask<>(() -> {
            check(storage.get() == null, "worker isolated");
            storage.set(new Object());
            storage.remove();
            return storage.get();
        });
        new Thread(child).start();
        check(child.get() == null && storage.get() == first, "server thread independent");
        for (int i = 0; i < 10000; i++) {
            storage.set(first);
            try {
                check(storage.get() == first, "current tile");
            } finally {
                storage.remove();
            }
            check(storage.get() == null, "no tile retained");
        }
        storage.set(first);
        TileContext.detach();
        check(storage.get() == null, "stopped world releases its current tile");
        storage.set(first);
        TileContext.attach();
        check(storage.get() == null, "a later world starts empty");
        TileContext.detach();
        TileContext.attach();
        ThreadLocal<Object> delayed = TileContext.create();
        delayed.set(first);
        check(delayed.get() == first, "class initialized after the start event");
        TileContext.detach();
        check(delayed.get() == null, "lazily initialized slot cleared");
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
