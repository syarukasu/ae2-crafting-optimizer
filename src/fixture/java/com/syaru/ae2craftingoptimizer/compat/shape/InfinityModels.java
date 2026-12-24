package com.syaru.ae2craftingoptimizer.compat.shape;

import com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Models of the three ExtendedAE Plus classes the infinity cell hooks rely on ({@link InfinityShapes}), for the shape
 * checks of {@link ShapeCompatFixture}: ExtendedAE Plus has no Maven artifact, so CI has no production jar. Each model
 * holds, per method, the instructions of the 1.5.5 or 1.6.4 source ({@code GaLicn/ExtendedAE_Plus},
 * {@code InfinityBigIntegerCellInventory}, {@code InfinityDataStorage}, {@code InfinityStorageManager}) that a check
 * reads: the calls, field reads and writes in the order the source has them, nothing else. Three unknown builds (1.6.4
 * cells over the 1.5.5 table, renamed rows, all three maps at once) match neither pair. An ExtendedAE Plus jar placed
 * in {@code libs/} is checked as it is ({@link #packJars}): the audited versions switch on their own pair only, any
 * other on at most one pair.
 */
final class InfinityModels {
    static final String EARLY = "1.5.3";
    static final String LEGACY = "1.5.5";
    static final String SPLIT = "1.6.4";
    private static final String ROOT = "com/extendedae_plus/";
    private static final String CELL = ROOT + "api/storage/InfinityBigIntegerCellInventory";
    private static final String DATA = ROOT + "util/storage/InfinityDataStorage";
    private static final String MANAGER = ROOT + "util/storage/InfinityStorageManager";
    private static final String COUNTER = "appeng/api/stacks/KeyCounter";
    private static final String OBJECTS = "it/unimi/dsi/fastutil/objects/Object2ObjectMap";
    private static final String LONGS = "it/unimi/dsi/fastutil/objects/Object2LongMap";
    private static final String MAP = "java/util/Map";
    private static final String KEY = "Lappeng/api/stacks/AEKey;";
    private static final String MOVE = "(" + KEY + "JLappeng/api/config/Actionable;"
            + "Lappeng/api/networking/security/IActionSource;)J";
    private static final String STORAGE = "()L" + DATA + ";";
    private static final String BY_UUID = "(Ljava/util/UUID;)L" + DATA + ";";
    private static final String UPDATE = "(Ljava/util/UUID;L" + DATA + ";)V";
    private static final String UUID = "()Ljava/util/UUID;";
    private static final String UUID_TYPE = "Ljava/util/UUID;";
    private static final String STACK = "Lnet/minecraft/world/item/ItemStack;";
    private static final Pattern VERSION = Pattern.compile("(?m)^\\s*version\\s*=\\s*\"([^\"]+)\"");

    private InfinityModels() {
    }

    static boolean infinity(String mixin) {
        return InfinityShapes.LEGACY_MIXINS.contains(mixin) || InfinityShapes.SPLIT_MIXINS.contains(mixin)
                || InfinityShapes.EARLY_MIXINS.contains(mixin);
    }

    /** An infinity hook on a source of no known ExtendedAE Plus build: checked on the models and jars instead. */
    static boolean unversioned(String mixin, String eaePlus) {
        return infinity(mixin) && eaePlus == null;
    }

    /** The 1.5.5 pair on 1.5.5 only, the 1.6.4 pair on 1.6.4 only, neither on anything else. */
    static boolean expected(String mixin, String eaePlus) {
        if (InfinityShapes.EARLY_MIXINS.contains(mixin)) {
            return EARLY.equals(eaePlus);
        }
        return InfinityShapes.LEGACY_MIXINS.contains(mixin) ? LEGACY.equals(eaePlus) : SPLIT.equals(eaePlus);
    }

    /** Each model's classes by entry name, keyed by its version (or what makes it unknown). */
    static Map<String, Map<String, byte[]>> models() {
        Map<String, Map<String, byte[]>> models = new LinkedHashMap<>();
        models.put(EARLY, build(earlyCell(), earlyData(), legacyManager()));
        models.put(LEGACY, build(legacyCell(), data("amounts"), legacyManager()));
        models.put(SPLIT, build(splitCell(), data("longAmounts", "bigAmounts"), splitManager()));
        models.put("unknown (1.6.4 cells over the 1.5.5 table)",
                build(splitCell(), data("longAmounts", "bigAmounts"), legacyManager()));
        models.put("unknown (renamed rows)", build(splitCell(), data("longRows", "bigRows"), splitManager()));
        models.put("unknown (all three maps)", build(legacyCell(), data("amounts", "longAmounts", "bigAmounts"),
                legacyManager()));
        return models;
    }

    /** Every jar of {@code paths} that holds the cell class: its own pair by version, at most one pair in any case. */
    static void packJars(List<String> paths) {
        for (String path : paths) {
            Map<String, byte[]> classes = classes(path);
            if (!classes.containsKey(CELL + ".class")) {
                continue;
            }
            Function<String, java.io.InputStream> lookup = name -> classes.containsKey(name)
                    ? new ByteArrayInputStream(classes.get(name)) : null;
            String version = version(path);
            boolean legacy = pair(InfinityShapes.LEGACY_MIXINS, lookup);
            boolean split = pair(InfinityShapes.SPLIT_MIXINS, lookup);
            check(!(legacy && split), "at most one ExtendedAE Plus pair on " + path);
            if (LEGACY.equals(version) || SPLIT.equals(version)) {
                check(legacy == LEGACY.equals(version) && split == SPLIT.equals(version),
                        "ExtendedAE Plus " + version + " selects its own pair: " + path + " "
                                + ClassShape.problem(InfinityShapes.of(InfinityShapes.SPLIT_MIXINS.get(0)), lookup));
            }
            System.out.println("  ExtendedAE Plus " + version + " jar: " + (legacy ? "1.5.5 pair on"
                    : split ? "1.6.4 pair on" : "both pairs off"));
        }
    }

    /** Both mixins of a pair agree (they share one shape list). */
    private static boolean pair(List<String> mixins, Function<String, java.io.InputStream> lookup) {
        boolean first = AcoCompatMixinPlugin.compatible(mixins.get(0), lookup);
        check(AcoCompatMixinPlugin.compatible(mixins.get(1), lookup) == first, "a pair switches as one: " + mixins);
        return first;
    }

    private static String version(String path) {
        try (ZipFile zip = new ZipFile(path)) {
            var entry = zip.getEntry("META-INF/mods.toml");
            String toml = entry == null ? "" : new String(zip.getInputStream(entry).readAllBytes(), StandardCharsets.UTF_8);
            Matcher found = VERSION.matcher(toml);
            return found.find() ? found.group(1) : "unknown";
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    private static Map<String, byte[]> classes(String path) {
        Map<String, byte[]> classes = new HashMap<>();
        try (ZipFile zip = new ZipFile(path)) {
            for (var entries = zip.entries(); entries.hasMoreElements();) {
                var entry = entries.nextElement();
                if (entry.getName().endsWith(".class")) {
                    classes.put(entry.getName(), zip.getInputStream(entry).readAllBytes());
                }
            }
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
        return classes;
    }

    private static Map<String, byte[]> build(ClassNode... nodes) {
        Map<String, byte[]> classes = new HashMap<>();
        for (ClassNode node : nodes) {
            ClassWriter writer = new ClassWriter(0);
            node.accept(writer);
            classes.put(node.name + ".class", writer.toByteArray());
        }
        return classes;
    }

    /** 1.5.3: the rows held by the cell, read from the table's tags once. */
    private static ClassNode earlyCell() {
        String rows = "AEKey2AmountsMap";
        ClassNode cell = type(CELL);
        field(cell, "self", STACK);
        field(cell, rows, "L" + OBJECTS + ";");
        method(cell, "<init>", "()V", put(CELL, rows, "L" + OBJECTS + ";"));
        method(cell, "getCellStoredMap", "()L" + OBJECTS + ";", get(CELL, rows, "L" + OBJECTS + ";"),
                put(CELL, rows, "L" + OBJECTS + ";"), call(CELL, "loadCellStoredMap", "()V"));
        method(cell, "loadCellStoredMap", "()V", get(DATA, "keys", "Lnet/minecraft/nbt/ListTag;"),
                get(CELL, rows, "L" + OBJECTS + ";"),
                call(OBJECTS, "put", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"));
        method(cell, "getAvailableStacks", "(L" + COUNTER + ";)V", call(CELL, "getCellStoredMap", "()L" + OBJECTS + ";"),
                call(COUNTER, "set", "(" + KEY + "J)V"), call(COUNTER, "get", "(" + KEY + ")J"),
                call(COUNTER, "add", "(" + KEY + "J)V"));
        method(cell, "insert", MOVE, call(CELL, "getCellStoredMap", "()L" + OBJECTS + ";"));
        method(cell, "extract", MOVE, call(CELL, "getCellStoredMap", "()L" + OBJECTS + ";"));
        return cell;
    }

    private static ClassNode earlyData() {
        ClassNode data = type(DATA);
        field(data, "keys", "Lnet/minecraft/nbt/ListTag;");
        field(data, "amounts", "Lnet/minecraft/nbt/ListTag;");
        return data;
    }

    /** 1.5.5: the UUID read from the stack, the storage through {@code hasUUID} and {@code getOrCreateCell}. */
    private static ClassNode legacyCell() {
        ClassNode cell = type(CELL);
        field(cell, "self", STACK);
        method(cell, "<init>", "()V");
        method(cell, "getUUID", UUID, get(CELL, "self", STACK));
        method(cell, "getExistingCellStorage", STORAGE, call(CELL, "getUUID", UUID),
                call(MANAGER, "hasUUID", "(Ljava/util/UUID;)Z"), call(MANAGER, "getOrCreateCell", BY_UUID));
        method(cell, "getWritableCellStorage", STORAGE, call(MANAGER, "getOrCreateCell", BY_UUID));
        method(cell, "getCellStoredMap", "()L" + OBJECTS + ";", call(CELL, "getExistingCellStorage", STORAGE),
                get(DATA, "amounts", "L" + OBJECTS + ";"));
        method(cell, "getAvailableStacks", "(L" + COUNTER + ";)V", call(CELL, "getCellStoredMap", "()L" + OBJECTS + ";"),
                call(COUNTER, "set", "(" + KEY + "J)V"), call(COUNTER, "get", "(" + KEY + ")J"),
                call(COUNTER, "set", "(" + KEY + "J)V"), call(COUNTER, "add", "(" + KEY + "J)V"));
        method(cell, "insert", MOVE, call(CELL, "getWritableCellStorage", STORAGE),
                get(DATA, "amounts", "L" + OBJECTS + ";"), call(CELL, "saveChanges", "()V"));
        method(cell, "extract", MOVE, call(CELL, "getExistingCellStorage", STORAGE),
                get(DATA, "amounts", "L" + OBJECTS + ";"), call(CELL, "clearCellData", "()V"));
        method(cell, "clearCellData", "()V", call(CELL, "getUUID", UUID), call(MANAGER, "removeCell", "(Ljava/util/UUID;)V"));
        method(cell, "assignNewUUID", UUID, call("java/util/UUID", "randomUUID", UUID));
        method(cell, "saveChanges", "()V", call(MANAGER, "setDirty", "()V"));
        return cell;
    }

    /** 1.6.4: the UUID kept in {@code cellUuid}, the storage through the revision and {@code getCell}. */
    private static ClassNode splitCell() {
        ClassNode cell = type(CELL);
        field(cell, "self", STACK);
        field(cell, "cellUuid", UUID_TYPE);
        method(cell, "<init>", "()V", put(CELL, "cellUuid", UUID_TYPE));
        method(cell, "getExistingCellStorage", STORAGE, get(CELL, "cellUuid", UUID_TYPE),
                call(MANAGER, "getStorageRevision", "()J"), call(MANAGER, "getCell", BY_UUID));
        method(cell, "getWritableCellStorage", STORAGE, call(CELL, "getExistingCellStorage", STORAGE),
                call(MANAGER, "getOrCreateCell", BY_UUID));
        method(cell, "getAvailableStacks", "(L" + COUNTER + ";)V", call(CELL, "getExistingCellStorage", STORAGE),
                call(COUNTER, "isEmpty", "()Z"), get(DATA, "longAmounts", "L" + LONGS + ";"),
                call(COUNTER, "add", "(" + KEY + "J)V"), call(COUNTER, "get", "(" + KEY + ")J"),
                call(COUNTER, "set", "(" + KEY + "J)V"), get(DATA, "bigAmounts", "L" + OBJECTS + ";"));
        method(cell, "insert", MOVE, call(CELL, "getWritableCellStorage", STORAGE),
                call(DATA, "insert", "(" + KEY + "J)V"), call(CELL, "saveChanges", "()V"));
        method(cell, "extract", MOVE, call(CELL, "getExistingCellStorage", STORAGE),
                call(DATA, "getExtractableAmount", "(" + KEY + "J)J"), call(DATA, "extract", "(" + KEY + "JZ)J"),
                call(CELL, "clearCellData", "()V"));
        method(cell, "clearCellData", "()V", call(MANAGER, "removeCell", "(Ljava/util/UUID;)V"),
                put(CELL, "cellUuid", UUID_TYPE));
        method(cell, "assignNewUUID", UUID, call("java/util/UUID", "randomUUID", UUID), put(CELL, "cellUuid", UUID_TYPE));
        method(cell, "saveChanges", "()V", call(MANAGER, "setDirty", "()V"));
        return cell;
    }

    /**
     * The storage with the given row maps ({@code amounts} the 1.5.5 BigInteger map, {@code longAmounts} and
     * {@code bigAmounts} the 1.6.4 split; other names model a renamed field), changed by its own insert and extract.
     */
    private static ClassNode data(String... maps) {
        ClassNode data = type(DATA);
        for (String map : maps) {
            field(data, map, map.startsWith("long") ? "L" + LONGS + ";" : "L" + OBJECTS + ";");
        }
        method(data, "<init>", "()V");
        if (List.of(maps).contains("longAmounts")) {
            method(data, "getExtractableAmount", "(" + KEY + "J)J", get(DATA, "longAmounts", "L" + LONGS + ";"),
                    call(LONGS, "getLong", "(Ljava/lang/Object;)J"), get(DATA, "bigAmounts", "L" + OBJECTS + ";"),
                    call(OBJECTS, "get", "(Ljava/lang/Object;)Ljava/lang/Object;"));
            method(data, "insert", "(" + KEY + "J)V", get(DATA, "longAmounts", "L" + LONGS + ";"),
                    call(LONGS, "put", "(Ljava/lang/Object;J)J"), get(DATA, "bigAmounts", "L" + OBJECTS + ";"),
                    call(OBJECTS, "put", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"));
            method(data, "extract", "(" + KEY + "JZ)J", get(DATA, "longAmounts", "L" + LONGS + ";"),
                    call(LONGS, "put", "(Ljava/lang/Object;J)J"), get(DATA, "bigAmounts", "L" + OBJECTS + ";"),
                    call(OBJECTS, "remove", "(Ljava/lang/Object;)Ljava/lang/Object;"));
        }
        method(data, "hasItems", "()Z", call("java/util/Map", "isEmpty", "()Z"));
        return data;
    }

    /** 1.5.5: a {@code Map} table; {@code getOrCreateCell} creates through {@code updateCell}. */
    private static ClassNode legacyManager() {
        ClassNode manager = type(MANAGER);
        field(manager, "cells", "L" + MAP + ";");
        method(manager, "<init>", "()V", put(MANAGER, "cells", "L" + MAP + ";"));
        method(manager, "<init>", "(L" + MAP + ";)V", put(MANAGER, "cells", "L" + MAP + ";"));
        method(manager, "updateCell", UPDATE, get(MANAGER, "cells", "L" + MAP + ";"),
                call(MAP, "put", "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"));
        method(manager, "removeCell", "(Ljava/util/UUID;)V", get(MANAGER, "cells", "L" + MAP + ";"),
                call(MAP, "remove", "(Ljava/lang/Object;)Ljava/lang/Object;"));
        method(manager, "hasUUID", "(Ljava/util/UUID;)Z", get(MANAGER, "cells", "L" + MAP + ";"),
                call(MAP, "containsKey", "(Ljava/lang/Object;)Z"));
        method(manager, "getOrCreateCell", BY_UUID, get(MANAGER, "cells", "L" + MAP + ";"),
                call(MAP, "containsKey", "(Ljava/lang/Object;)Z"), call(MANAGER, "updateCell", UPDATE),
                get(MANAGER, "cells", "L" + MAP + ";"), call(MAP, "get", "(Ljava/lang/Object;)Ljava/lang/Object;"));
        return manager;
    }

    /** 1.6.4: an {@code Object2ObjectMap} table and its revision, both moved by the three table writes. */
    private static ClassNode splitManager() {
        ClassNode manager = type(MANAGER);
        field(manager, "cells", "L" + OBJECTS + ";");
        field(manager, "storageRevision", "J");
        method(manager, "<init>", "()V", put(MANAGER, "cells", "L" + OBJECTS + ";"));
        method(manager, "<init>", "(L" + OBJECTS + ";)V", put(MANAGER, "cells", "L" + OBJECTS + ";"));
        for (String write : List.of("updateCell", "removeCell", "getOrCreateCell")) {
            String desc = "updateCell".equals(write) ? UPDATE : "removeCell".equals(write) ? "(Ljava/util/UUID;)V" : BY_UUID;
            String change = "removeCell".equals(write) ? "remove" : "put";
            String changeDesc = "removeCell".equals(write) ? "(Ljava/lang/Object;)Ljava/lang/Object;"
                    : "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
            method(manager, write, desc, get(MANAGER, "cells", "L" + OBJECTS + ";"), call(OBJECTS, change, changeDesc),
                    get(MANAGER, "storageRevision", "J"), put(MANAGER, "storageRevision", "J"));
        }
        method(manager, "getCell", BY_UUID, get(MANAGER, "cells", "L" + OBJECTS + ";"),
                call(OBJECTS, "get", "(Ljava/lang/Object;)Ljava/lang/Object;"));
        method(manager, "getStorageRevision", "()J", get(MANAGER, "storageRevision", "J"));
        method(manager, "hasUUID", "(Ljava/util/UUID;)Z", get(MANAGER, "cells", "L" + OBJECTS + ";"),
                call(OBJECTS, "containsKey", "(Ljava/lang/Object;)Z"));
        return manager;
    }

    private static ClassNode type(String name) {
        ClassNode node = new ClassNode();
        node.version = Opcodes.V17;
        node.access = Opcodes.ACC_PUBLIC;
        node.name = name;
        node.superName = "java/lang/Object";
        return node;
    }

    private static void field(ClassNode node, String name, String desc) {
        node.fields.add(new FieldNode(Opcodes.ACC_PRIVATE, name, desc, null, null));
    }

    /** A method whose body is {@code code}, then a return (stack effects are not modelled: the checks never run it). */
    private static void method(ClassNode node, String name, String desc, AbstractInsnNode... code) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, name, desc, null, null);
        for (AbstractInsnNode insn : code) {
            method.instructions.add(insn);
        }
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        method.maxStack = 8;
        method.maxLocals = 8;
        node.methods.add(method);
    }

    private static AbstractInsnNode call(String owner, String name, String desc) {
        boolean shared = owner.startsWith("it/") || owner.startsWith("java/util/Map");
        return new MethodInsnNode(shared ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL, owner, name, desc, shared);
    }

    private static AbstractInsnNode get(String owner, String name, String desc) {
        return new FieldInsnNode(Opcodes.GETFIELD, owner, name, desc);
    }

    private static AbstractInsnNode put(String owner, String name, String desc) {
        return new FieldInsnNode(Opcodes.PUTFIELD, owner, name, desc);
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
