package com.syaru.ae2craftingoptimizer.compat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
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
 * The compat mixins checked by class structure ({@link ClassShape}, 3.0.2 PR 1) instead of SHA-256 fingerprints:
 * <ul>
 *   <li>each of them has a structural check and no fingerprint left; the bypass mixins of PR 2 keep theirs;</li>
 *   <li>on with every audited jar at hand: the production jars of Mekanism, GTCEu, LDLib, AE2 Overclocked,
 *       Multiblocked2 and Crazy AE2 Addons ({@code aco.compatJars}), the development (official-named) jars on the
 *       classpath, AE2's production jar and release jars ({@code NetworkExtractionMixin} only from AE2 15.4.10, as
 *       the fingerprint was: 15.4.5 and older extract through a dive list), and a model of ApoEx's two classes;</li>
 *   <li>still on after edits the checks do not care about (an added method, one more instruction elsewhere);</li>
 *   <li>off for each single break of a requirement ({@link ShapeMutations}): the class gone, a field retyped, a
 *       method's descriptor changed, one required call, field access or constant removed (or doubled where it must
 *       occur once), a body property broken (a constant answer, an empty body, no field writes, no foreign calls,
 *       a caught exception), an inherited member declared, a change made by a method not allowed to; and the
 *       one order requirement ({@code ConfigHolder.getSlotInfo} clears its cache before it consults it) by hand.</li>
 * </ul>
 */
public final class ShapeCompatFixture {
    static final List<String> STRUCTURAL = List.of("MekanismConfigGenMixin", "MekSlotsMixin", "MekConfigSlotsMixin",
            "MekOutputsMixin", "GtMachineGenMixin", "GtCoverGenMixin", "GtCapabilitiesMixin", "LdlibPayloadMixin",
            "LdlibTrackingSendMixin", "ApoExTileContextMixin", "OverclockFilterMixin", "EnergyCardLookupMixin",
            "HandlerSlotsMixin", "CrazyTrackingStorageViewMixin", "NetworkExtractionMixin", "GridOrderMixin",
            "PublicGridListMixin", "CompositeStorageViewMixin", "CompositeCacheMixin");
    private static final List<String> FINGERPRINTED = List.of("AdvDirectionalBatchMixin", "MatrixBatchMixin",
            "MatrixClusterMixin", "MatrixCrafterMixin", "MatrixThreadMixin", "MatrixNativeBatchMixin",
            "MatrixInputsMixin", "DrawerPeekMixin", "DrawerExtractionMixin", "CutterInputsMixin", "CutterLookupMixin",
            "ExtendedInscriberWorkMixin");
    private static final Set<String> HAND_TESTED = Set.of("calls java/util/Map.clear before it calls java/util/Map.containsKey");
    private static final Pattern AE2_VERSION = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)");

    private record Source(String name, Function<String, InputStream> lookup) {
    }

    private ShapeCompatFixture() {
    }

    public static void main(String[] args) {
        coverage();
        List<Source> sources = sources();
        int checks = 0;
        int broken = 0;
        Set<String> seen = new TreeSet<>();
        for (String mixin : STRUCTURAL) {
            for (Source source : sources) {
                if (!present(mixin, source)) {
                    continue;
                }
                boolean expected = expected(mixin, source);
                check(AcoCompatMixinPlugin.compatible(mixin, source.lookup()) == expected,
                        mixin + (expected ? " on with " : " off with ") + source.name() + ": "
                                + ClassShape.problem(ShapeChecks.of(mixin), source.lookup()));
                checks++;
                seen.add(mixin);
                if (expected) {
                    broken += mutations(mixin, source);
                }
            }
        }
        check(seen.containsAll(STRUCTURAL), "every structural mixin checked on a real or model build: " + seen);
        handTested(sources);
        System.out.println("Shape compat fixture passed (" + STRUCTURAL.size() + " mixins by structure, "
                + checks + " build checks on " + sources.size() + " sources, " + broken
                + " single breaks all off, unrelated edits on; fingerprints left for " + FINGERPRINTED.size() + ")");
    }

    private static void coverage() {
        for (String mixin : STRUCTURAL) {
            check(!ShapeChecks.of(mixin).isEmpty(), mixin + " has a structural check");
            check(CompatChecks.of(mixin).isEmpty(), mixin + " has no fingerprint left");
            check(!AcoCompatMixinPlugin.compatible(mixin, name -> null), mixin + " off with its classes missing");
            check(!AcoCompatMixinPlugin.compatible(mixin, name -> new ByteArrayInputStream(new byte[] {1})),
                    mixin + " off for unreadable classes");
        }
        for (String mixin : FINGERPRINTED) {
            check(ShapeChecks.of(mixin).isEmpty() && !CompatChecks.of(mixin).isEmpty(), mixin + " keeps its fingerprint");
        }
        check(ShapeChecks.of("Unknown").isEmpty() && !AcoCompatMixinPlugin.compatible("Unknown", name -> null),
                "an unknown mixin stays off");
    }

    /** Every single break of the shapes of {@code mixin} turns it off; unrelated edits keep it on. */
    private static int mutations(String mixin, Source source) {
        int count = 0;
        for (ClassShape shape : ShapeChecks.of(mixin)) {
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

    /** The body properties no generic breaker reaches are exactly the hand-tested ones. */
    private static void unbreakable(ClassShape shape, ClassNode original) {
        for (ClassShape.Member member : shape.members()) {
            if (member.kind() != ClassShape.Kind.METHOD) {
                continue;
            }
            for (Need need : member.needs()) {
                if (need.insn() == null && ShapeMutations.breaker(member, need, original) == null) {
                    check(HAND_TESTED.contains(need.what()), "no generic break for " + shape.owner() + "."
                            + member.name() + ": " + need.what());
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

    /** On everywhere, except {@code NetworkExtractionMixin} on an AE2 release before 15.4.10. */
    private static boolean expected(String mixin, Source source) {
        if (!"NetworkExtractionMixin".equals(mixin) || !source.name().startsWith("appliedenergistics2-")) {
            return true;
        }
        Matcher version = AE2_VERSION.matcher(source.name());
        check(version.find(), "AE2 version in " + source.name());
        int major = Integer.parseInt(version.group(1));
        int minor = Integer.parseInt(version.group(2));
        int patch = Integer.parseInt(version.group(3));
        return major > 15 || major == 15 && (minor > 4 || minor == 4 && patch >= 10);
    }

    private static List<Source> sources() {
        List<Source> sources = new ArrayList<>();
        sources.add(new Source("development classpath", ClassLoader::getSystemResourceAsStream));
        sources.add(new Source("ApoEx model", apoEx()));
        sources.add(jar(System.getProperty("aco.ae2Jar", "")));
        for (String property : List.of("aco.compatJars", "aco.releaseAe2Jars")) {
            for (String path : System.getProperty(property, "").split(java.io.File.pathSeparator)) {
                if (!path.isBlank()) {
                    sources.add(jar(path));
                }
            }
        }
        check(sources.size() >= 9, "production jars given: " + sources.size());
        return sources;
    }

    private static Source jar(String path) {
        check(!path.isBlank(), "a production jar path");
        Map<String, byte[]> classes = new java.util.HashMap<>();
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
        String name = path.substring(path.lastIndexOf(java.io.File.separatorChar) + 1);
        return new Source(name, entry -> classes.containsKey(entry) ? new ByteArrayInputStream(classes.get(entry)) : null);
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
