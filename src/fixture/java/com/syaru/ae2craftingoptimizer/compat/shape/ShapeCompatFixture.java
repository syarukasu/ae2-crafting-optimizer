package com.syaru.ae2craftingoptimizer.compat.shape;

import com.syaru.ae2craftingoptimizer.compat.AcoCompatMixinPlugin;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Every compat mixin checked by class structure ({@link ClassShape}, 3.0.2): no SHA-256 fingerprint is left.
 * <ul>
 *   <li>every entry of the compat mixin config but {@code CraftingSortOnceMixin} (see {@code SortOnceShape}) has a
 *       structural check;</li>
 *   <li>on with every audited build at hand: the development (official-named) classpath; the production jars of the
 *       optional mods ({@code aco.compatJars}, AdvancedAE's {@code aco.advancedAeJar}) with each ExtendedAE build and
 *       each AE2 build (its production jar {@code aco.ae2Jar} and the release jars {@code aco.releaseAe2Jars}); a
 *       model of ApoEx's two classes. The pre-cache matrix mixins (and {@code MatrixInputsMixin}) only before
 *       ExtendedAE 1.4.17, the cached one only from 1.4.17, each off on the other's build;
 *       {@code NetworkExtractionMixin} only from AE2 15.4.10, as before;</li>
 *   <li>still on after edits the checks do not care about (an added method, one more instruction elsewhere);</li>
 *   <li>off for each single break of a requirement ({@link ShapeMutations}): the class gone, a field retyped, a
 *       method's descriptor changed, one required call, field access or constant removed (or doubled where it must
 *       occur once), a body property broken (a constant answer, an empty body, no field writes, no foreign calls,
 *       a caught exception, an opening instruction sequence), an inherited member declared, a superclass changed, a
 *       change made by a method not allowed to; and the order requirements (a cache cleared before it is consulted,
 *       a flag tested before a save is queued, a slot read before its match, ...) by hand.</li>
 * </ul>
 */
public final class ShapeCompatFixture {
    private static final Pattern VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)");

    /** A set of classes to check: its ExtendedAE, AE2 and ExtendedAE Plus versions where known (null otherwise). */
    private record Source(String name, Function<String, InputStream> lookup, String eae, String ae2, String eaePlus) {
        Source(String name, Function<String, InputStream> lookup, String eae, String ae2) {
            this(name, lookup, eae, ae2, null);
        }
    }

    /** The name of a source of an earlier build of a mod than the one the others hold. */
    private static final String EARLY = "early ";

    private ShapeCompatFixture() {
    }

    public static void main(String[] args) {
        List<String> mixins = coverage();
        List<Source> sources = sources();
        int checks = 0;
        int broken = 0;
        Set<String> seen = new TreeSet<>();
        Set<String> mutated = new HashSet<>();
        for (String mixin : mixins) {
            for (Source source : sources) {
                if (!present(mixin, source) || InfinityModels.unversioned(mixin, source.eaePlus())) {
                    continue;
                }
                if (!supported(source) && !"NetworkExtractionMixin".equals(mixin)) {
                    continue;
                }
                boolean expected = expected(mixin, source);
                check(AcoCompatMixinPlugin.compatible(mixin, source.lookup()) == expected,
                        mixin + (expected ? " on with " : " off with ") + source.name() + ": "
                                + ClassShape.problem(ShapeChecks.of(mixin), source.lookup()));
                checks++;
                seen.add(mixin);
                String kind = mixin + (source.ae2() == null ? " dev" : " production") + source.eae() + source.eaePlus()
                        + source.name().startsWith(EARLY);
                if (expected && mutated.add(kind)) {
                    broken += mutations(mixin, source);
                }
            }
        }
        check(seen.containsAll(mixins), "every mixin checked on a real or model build: " + seen);
        handTested(sources);
        quantumGroup();
        InfinityModels.packJars(paths("aco.packJars"));
        System.out.println("Shape compat fixture passed (" + mixins.size() + " mixins by structure, no fingerprints; "
                + checks + " build checks on " + sources.size() + " sources, " + broken
                + " single breaks all off, unrelated edits on)");
    }

    /**
     * The quantum computer's eleven mixins (three of them accessors) apply together or not at all: {@code advanced_ae=false}
     * turns every one off, and so does turning off any single one of them by name; with no setting all eleven stay on.
     */
    private static void quantumGroup() {
        Path config;
        try {
            config = Files.createTempFile("aco-quantum", ".properties");
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
        try {
            Map<String, String> installed = Map.of("advanced_ae", "1.3.6-1.20.1", "ae2", "15.4.10");
            check(AdvShapes.Cpu.MIXINS.size() == 11, "eleven quantum computer mixins: " + AdvShapes.Cpu.MIXINS);
            quantumLine(config, "", installed, "");
            quantumLine(config, "advanced_ae=false", installed, "configuration");
            for (String member : AdvShapes.Cpu.MIXINS) {
                quantumLine(config, member + "=false", installed, "configuration");
            }
        } finally {
            try {
                Files.deleteIfExists(config);
            } catch (IOException ignored) {
                config.toFile().deleteOnExit();
            }
        }
    }

    /** With the settings {@code line}, every one of the eleven answers {@code expected} ("" for on). */
    private static void quantumLine(Path config, String line, Map<String, String> installed, String expected) {
        try {
            Files.writeString(config, line + "\n", StandardCharsets.UTF_8);
        } catch (IOException failed) {
            throw new UncheckedIOException(failed);
        }
        CompatOptions options = CompatOptions.read(config, installed);
        for (String mixin : AdvShapes.Cpu.MIXINS) {
            check(expected.equals(options.disabled(mixin)), mixin + " with '" + line + "': " + options.disabled(mixin));
        }
    }

    /** The compat config's mixins: each has a structural check; none is left to a fingerprint. */
    private static List<String> coverage() {
        List<String> mixins = new ArrayList<>();
        Matcher entry = Pattern.compile("\"(?:compat\\.)?([A-Za-z]+(?:Mixin|Accessor))\"").matcher(config());
        while (entry.find()) {
            if (!SortOnceShape.MIXIN.equals(entry.group(1))) {
                mixins.add(entry.group(1));
            }
        }
        check(mixins.size() == 53, "the compat mixins and accessors: " + mixins);
        check(mixins.containsAll(AdvShapes.Cpu.MIXINS), "the quantum computer's eleven, its accessors included: " + mixins);
        for (String mixin : mixins) {
            check(!ShapeChecks.of(mixin).isEmpty(), mixin + " has a structural check");
            check(!AcoCompatMixinPlugin.compatible(mixin, name -> null), mixin + " off with its classes missing");
            check(!AcoCompatMixinPlugin.compatible(mixin, name -> new ByteArrayInputStream(new byte[] {1})),
                    mixin + " off for unreadable classes");
        }
        check(ShapeChecks.of("Unknown").isEmpty() && !AcoCompatMixinPlugin.compatible("Unknown", name -> null),
                "an unknown mixin stays off");
        check(ClassLoader.getSystemResource("com/syaru/ae2craftingoptimizer/compat/CompatSlice.class") == null
                && ClassLoader.getSystemResource("com/syaru/ae2craftingoptimizer/compat/LambdaNames.class") == null,
                "the fingerprint classes are gone");
        return mixins;
    }

    private static String config() {
        try (InputStream raw = ClassLoader.getSystemResourceAsStream("ae2_crafting_optimizer.compat.mixins.json")) {
            check(raw != null, "the compat mixin config on the classpath");
            return new String(raw.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** The shapes {@code mixin} applies by on {@code source}: its own, or those of an earlier build it serves too. */
    private static List<ClassShape> shapes(String mixin, Source source) {
        List<ClassShape> own = ShapeChecks.of(mixin);
        return ClassShape.problem(own, source.lookup()).isEmpty() ? own : ShapeChecks.earlier(mixin);
    }

    /** Every single break of the shapes of {@code mixin} turns it off; unrelated edits keep it on. */
    private static int mutations(String mixin, Source source) {
        int count = 0;
        for (ClassShape shape : shapes(mixin, source)) {
            ClassNode original = Bytecode.read(source.lookup(), shape.owner());
            check(original != null, shape.owner() + " readable in " + source.name());
            for (ShapeMutations.Mutation mutation : ShapeMutations.broken(shape, original)) {
                check(!AcoCompatMixinPlugin.compatible(mixin, replaced(source, shape.owner(), mutation.bytes())),
                        mixin + " off with " + shape.owner() + ": " + mutation.what() + " (" + source.name() + ")");
                count++;
            }
            for (ShapeMutations.Mutation mutation : ShapeMutations.unrelated(shape, original)) {
                check(AcoCompatMixinPlugin.compatible(mixin, replaced(source, shape.owner(), mutation.bytes())),
                        mixin + " still on with " + shape.owner() + ": " + mutation.what() + " (" + source.name() + ")");
            }
            unbreakable(shape, original);
        }
        return count;
    }

    /** Every body property of a shape has a generic break (none is left untested). */
    private static void unbreakable(ClassShape shape, ClassNode original) {
        for (ClassShape.Member member : shape.members()) {
            if (member.kind() != ClassShape.Kind.METHOD) {
                continue;
            }
            for (Need need : member.needs()) {
                if (need.insn() == null && ShapeMutations.breaker(member, need, original) == null) {
                    throw new AssertionError("no generic break for " + shape.owner() + "." + member.name() + ": "
                            + need.what());
                }
            }
        }
    }

    /** {@code ConfigHolder.getSlotInfo} consulting its cache before the facing check clears it: off. */
    private static void handTested(List<Source> sources) {
        String owner = "mekanism/common/capabilities/holder/ConfigHolder";
        int done = 0;
        for (Source source : sources) {
            ClassNode original = Bytecode.read(source.lookup(), owner);
            if (original == null) {
                continue;
            }
            ShapeMutations.Mutation late = ShapeMutations.edit("clear after containsKey", original, node -> {
                MethodNode method = Bytecode.method(node, "getSlotInfo", null);
                AbstractInsnNode clear = call(method, "clear");
                method.instructions.remove(clear);
                method.instructions.insert(call(method, "containsKey"), clear);
            });
            check(!AcoCompatMixinPlugin.compatible("MekConfigSlotsMixin", replaced(source, owner, late.bytes())),
                    "MekConfigSlotsMixin off when the cache is consulted before it is cleared (" + source.name() + ")");
            done++;
        }
        check(done > 0, "the cache order is checked on a real Mekanism build");
    }

    private static AbstractInsnNode call(MethodNode method, String name) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && "java/util/Map".equals(call.owner) && name.equals(call.name)) {
                return insn;
            }
        }
        throw new AssertionError("no Map." + name + " in getSlotInfo");
    }

    private static boolean present(String mixin, Source source) {
        return Bytecode.read(source.lookup(), ShapeChecks.of(mixin).get(0).owner()) != null;
    }

    /** A build ACO supports: AE2 15.4.10 or later (older release jars only show the extraction stays off). */
    private static boolean supported(Source source) {
        return source.ae2() == null || from15410(source.ae2());
    }

    private static boolean from15410(String ae2) {
        Matcher version = VERSION.matcher(ae2);
        check(version.find(), "AE2 version in " + ae2);
        int major = Integer.parseInt(version.group(1));
        int minor = Integer.parseInt(version.group(2));
        int patch = Integer.parseInt(version.group(3));
        return major > 15 || major == 15 && (minor > 4 || minor == 4 && patch >= 10);
    }

    /**
     * The pre-cache matrix before ExtendedAE 1.4.17, the cached one from it; extraction from AE2 15.4.10; each ExtendedAE
     * Plus pair on its own build only (none on an unknown one).
     */
    private static boolean expected(String mixin, Source source) {
        if (InfinityModels.infinity(mixin)) {
            return InfinityModels.expected(mixin, source.eaePlus());
        }
        if (MatrixShapes.PRE_CACHE_MIXINS.contains(mixin) || "MatrixInputsMixin".equals(mixin)) {
            return !MatrixVersions.cached(source.eae());
        }
        if ("MatrixNativeBatchMixin".equals(mixin)) {
            return MatrixVersions.cached(source.eae());
        }
        if ("CraftingCpuLogicPauseMixin".equals(mixin)) {
            return source.ae2() != null && source.ae2().contains("uelm");
        }
        if ("DrawerPeekMixin".equals(mixin) || "DrawerPeekEarlyMixin".equals(mixin)) {
            return source.name().startsWith(EARLY) == "DrawerPeekEarlyMixin".equals(mixin);
        }
        return supported(source);
    }

    /**
     * The development classpath, the ApoEx model, and each AE2 production or release jar with each ExtendedAE jar
     * and every other optional mod's production jar.
     */
    private static List<Source> sources() {
        List<Source> sources = new ArrayList<>();
        sources.add(new Source("development classpath", ClassLoader::getSystemResourceAsStream, null, null));
        sources.add(new Source("ApoEx model", apoEx(), null, null));
        for (Map.Entry<String, Map<String, byte[]>> model : InfinityModels.models().entrySet()) {
            sources.add(new Source("ExtendedAE Plus " + model.getKey() + " model", chained(List.of(model.getValue())),
                    null, null, model.getKey()));
        }
        List<Map<String, byte[]>> mods = new ArrayList<>();
        List<String> extended = new ArrayList<>();
        for (String path : paths("aco.compatJars")) {
            if (name(path).toLowerCase(java.util.Locale.ROOT).startsWith("extended")) {
                extended.add(path);
            } else {
                mods.add(classes(path));
            }
        }
        mods.add(classes(System.getProperty("aco.advancedAeJar", "")));
        check(!extended.isEmpty(), "ExtendedAE production jars given");
        List<String> ae2 = new ArrayList<>(List.of(System.getProperty("aco.ae2Jar", "")));
        ae2.addAll(paths("aco.releaseAe2Jars"));
        for (String base : ae2) {
            Map<String, byte[]> core = classes(base);
            for (String eae : extended) {
                List<Map<String, byte[]>> chain = new ArrayList<>(List.of(classes(eae)));
                chain.addAll(mods);
                chain.add(core);
                sources.add(new Source(name(base) + " + " + name(eae), chained(chain), version(eae), name(base)));
            }
        }
        for (String path : paths("aco.earlyJars")) {
            sources.add(new Source(EARLY + name(path), chained(List.of(classes(path), classes(ae2.get(0)))), null,
                    name(ae2.get(0))));
        }
        return sources;
    }

    static List<String> paths(String property) {
        List<String> paths = new ArrayList<>();
        for (String path : System.getProperty(property, "").split(java.io.File.pathSeparator)) {
            if (!path.isBlank()) {
                paths.add(path);
            }
        }
        return paths;
    }

    private static String name(String path) {
        return path.substring(path.lastIndexOf(java.io.File.separatorChar) + 1);
    }

    /** The version in an ExtendedAE jar's mods.toml. */
    private static String version(String path) {
        try (ZipFile zip = new ZipFile(path)) {
            String toml = new String(zip.getInputStream(zip.getEntry("META-INF/mods.toml")).readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8);
            int at = toml.indexOf("version=\"");
            return toml.substring(at + 9, toml.indexOf('"', at + 9));
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    private static Map<String, byte[]> classes(String path) {
        check(!path.isBlank(), "a production jar path");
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

    /** A class from the first of {@code jars} that has it. */
    private static Function<String, InputStream> chained(List<Map<String, byte[]>> jars) {
        return entry -> {
            for (Map<String, byte[]> jar : jars) {
                byte[] bytes = jar.get(entry);
                if (bytes != null) {
                    return new ByteArrayInputStream(bytes);
                }
            }
            return null;
        };
    }

    private static Function<String, InputStream> replaced(Source source, String owner, byte[] bytes) {
        return name -> name.equals(owner + ".class")
                ? bytes == null ? null : new ByteArrayInputStream(bytes)
                : source.lookup().apply(name);
    }

    /** ApoEx's context (a plain thread-local made by the static initializer) and its Mekanism tick hooks. */
    private static Function<String, InputStream> apoEx() {
        String context = "com/youtyan/apoex/util/ApoExContext";
        String hooks = "com/youtyan/apoex/mixin/mekanism/tile/MixinTileEntityMekanism";
        byte[] contextBytes = apoExContext(context);
        byte[] hookBytes = apoExHooks(hooks, context);
        return name -> name.equals(context + ".class") ? new ByteArrayInputStream(contextBytes)
                : name.equals(hooks + ".class") ? new ByteArrayInputStream(hookBytes) : null;
    }

    private static byte[] apoExContext(String context) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, context, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "MEKANISM_TILE",
                "Ljava/lang/ThreadLocal;", null, null).visitEnd();
        var init = writer.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        init.visitCode();
        init.visitTypeInsn(Opcodes.NEW, "java/lang/ThreadLocal");
        init.visitInsn(Opcodes.DUP);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/ThreadLocal", "<init>", "()V", false);
        init.visitFieldInsn(Opcodes.PUTSTATIC, context, "MEKANISM_TILE", "Ljava/lang/ThreadLocal;");
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        var other = writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "current", "()Ljava/lang/Object;",
                null, null);
        other.visitCode();
        other.visitFieldInsn(Opcodes.GETSTATIC, context, "MEKANISM_TILE", "Ljava/lang/ThreadLocal;");
        other.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ThreadLocal", "get", "()Ljava/lang/Object;", false);
        other.visitInsn(Opcodes.ARETURN);
        other.visitMaxs(0, 0);
        other.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] apoExHooks(String hooks, String context) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, hooks, null, "java/lang/Object", null);
        String info = "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V";
        for (String name : List.of("apoex_tickServer", "apoex_tickServerTail")) {
            var hook = writer.visitMethod(Opcodes.ACC_PRIVATE, name, info, null, null);
            hook.visitCode();
            hook.visitFieldInsn(Opcodes.GETSTATIC, context, "MEKANISM_TILE", "Ljava/lang/ThreadLocal;");
            if (name.endsWith("Tail")) {
                hook.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ThreadLocal", "remove", "()V", false);
            } else {
                hook.visitVarInsn(Opcodes.ALOAD, 0);
                hook.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/ThreadLocal", "set", "(Ljava/lang/Object;)V", false);
            }
            hook.visitInsn(Opcodes.RETURN);
            hook.visitMaxs(0, 0);
            hook.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
