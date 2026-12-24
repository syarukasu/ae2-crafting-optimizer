package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.compat.shape.SortOnceProbe;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * AE2 PR #9000 on 1.20.1 ({@code CraftingSortOnceMixin}): a key's crafting patterns sorted once per change of its
 * pattern set instead of on every {@code getCraftingFor}.
 * <ul>
 *   <li>AE2's own {@code NetworkCraftingProviders} twice, in two class loaders: as shipped, and with what the mixin
 *       adds ({@code needsSorting = false} as {@code sortPatterns} begins, read from the mixin's own bytecode). Hundreds
 *       of providers over many priorities (ties included) and shared patterns are added, removed and updated (removed
 *       and added again, as AE2 refreshes a provider); after every change, every key's {@code getCraftingFor} is
 *       the same list in the same order, unmodifiable, and {@code Collections.emptyList()} for a key with no pattern.
 *       Lookups with no change in between sort nothing more.</li>
 *   <li>The shape check: AE2 as compiled against, the production jar and the release jars of the CI (upstream and
 *       AE2-UELM) qualify; a build that already sorts once, one whose change does not set the flag, a renamed field
 *       and a missing class do not; the plugin decides the same; one line turns it off.</li>
 * </ul>
 */
public final class CraftingSortOnceFixture {
    private static final String ROOT = "appeng/me/service/helpers/NetworkCraftingProviders";
    private static final String KEY = ROOT + "$PatternsForKey";
    private static final int KEYS = 24;
    private static final int PATTERNS = 300;
    private static final int[] PRIORITIES = {-10, -1, 0, 0, 0, 1, 5, 100};

    private CraftingSortOnceFixture() {
    }

    public static void main(String[] args) throws Exception {
        mixinAddsWhatTheModelAdds();
        long[] counts = equivalence();
        shapes();
        SortOnceProbe.options();
        System.out.println("Crafting sort-once fixture passed (" + counts[0] + " lookups after " + counts[1]
                + " provider changes equal to AE2's; sorts " + counts[2] + " -> " + counts[3]
                + "; shape on AE2 builds, fail-closed on changed ones; one-line toggle)");
    }

    /** The mixin injects at the head of {@code sortPatterns} and stores {@code false} into {@code needsSorting}. */
    private static void mixinAddsWhatTheModelAdds() throws IOException {
        ClassNode mixin = node(CraftingSortOnceFixture.class.getClassLoader()
                .getResourceAsStream("com/syaru/ae2craftingoptimizer/mixin/CraftingSortOnceMixin.class").readAllBytes());
        MethodNode handler = mixin.methods.stream().filter(m -> m.name.equals("aco$sortOnce")).findFirst().orElseThrow();
        List<AnnotationNode> annotations = new ArrayList<>();
        for (List<AnnotationNode> list : java.util.Arrays.asList(handler.visibleAnnotations, handler.invisibleAnnotations)) {
            annotations.addAll(list == null ? List.of() : list);
        }
        AnnotationNode inject = annotations.stream().filter(a -> a.desc.endsWith("/Inject;")).findFirst().orElseThrow();
        check(inject.desc.endsWith("/Inject;") && inject.values.contains(List.of("sortPatterns")),
                "the mixin injects into sortPatterns");
        AnnotationNode at = (AnnotationNode) ((List<?>) inject.values.get(inject.values.indexOf("at") + 1)).get(0);
        check(at.values.equals(List.of("value", "HEAD")), "at its head: " + at.values);
        boolean clears = false;
        for (AbstractInsnNode insn : handler.instructions) {
            clears |= insn instanceof FieldInsnNode put && put.getOpcode() == Opcodes.PUTFIELD
                    && put.name.equals("needsSorting") && put.getPrevious().getOpcode() == Opcodes.ICONST_0;
        }
        check(clears, "the mixin stores false into needsSorting, as the patched model does");
    }

    /** Random adds, removes and updates; every key compared after each; sorts counted in both. */
    private static long[] equivalence() throws Exception {
        Index vanilla = new Index(false);
        Index patched = new Index(true);
        List<AEKey> keys = new ArrayList<>();
        for (int i = 0; i < KEYS + 2; i++) {
            keys.add(new BigWorld.Key("sort_once_" + i, BigWorld.ITEMS, null, 0, 0));
        }
        List<IPatternDetails> patterns = new ArrayList<>();
        for (int i = 0; i < PATTERNS; i++) {
            AEKey out = keys.get(i % KEYS);
            patterns.add(new BigWorld.Pattern("p" + i, new GenericStack[] {new GenericStack(out, 1)},
                    new BigWorld.Input[0]));
        }
        Random random = new Random(9000);
        List<IGridNode> nodes = new ArrayList<>();
        long[] counts = new long[4];
        for (int step = 0; step < 1200; step++) {
            change(random, patterns, nodes, vanilla, patched);
            counts[1]++;
            compareAll(keys, vanilla, patched, counts);
            if (step % 50 == 0) {
                repeated(keys.get(random.nextInt(KEYS)), vanilla, patched);
            }
        }
        counts[2] = vanilla.sorts();
        counts[3] = patched.sorts();
        check(counts[3] < counts[2], "the patched index sorts less");
        return counts;
    }

    /** One provider added, removed or updated (removed, its priority or patterns changed, added again). */
    private static void change(Random random, List<IPatternDetails> patterns, List<IGridNode> nodes, Index vanilla,
            Index patched) throws Exception {
        int what = nodes.isEmpty() || nodes.size() < 400 && random.nextInt(3) == 0 ? 0 : random.nextInt(3);
        if (what == 0) {
            IGridNode node = provider(random, patterns);
            nodes.add(node);
            vanilla.add(node);
            patched.add(node);
            return;
        }
        IGridNode node = nodes.remove(random.nextInt(nodes.size()));
        vanilla.remove(node);
        patched.remove(node);
        if (what == 2) {
            IGridNode updated = provider(random, patterns);
            nodes.add(updated);
            vanilla.add(updated);
            patched.add(updated);
        }
    }

    private static IGridNode provider(Random random, List<IPatternDetails> patterns) {
        List<IPatternDetails> own = new ArrayList<>();
        for (int i = 0, count = 1 + random.nextInt(12); i < count; i++) {
            own.add(patterns.get(random.nextInt(patterns.size())));
        }
        int priority = PRIORITIES[random.nextInt(PRIORITIES.length)];
        ICraftingProvider provider = BigWorld.proxy(ICraftingProvider.class, (m, a) -> switch (m.getName()) {
            case "getAvailablePatterns" -> own;
            case "getPatternPriority" -> priority;
            case "getEmitableItems" -> Set.of();
            default -> throw new AssertionError(m.getName());
        });
        return BigWorld.proxy(IGridNode.class, (m, a) -> {
            if (m.getName().equals("getService") && a[0] == ICraftingProvider.class) {
                return provider;
            }
            throw new AssertionError(m.getName());
        });
    }

    /**
     * Every key: the patched index's list equals AE2's own sort of the same index's pattern set at that moment (the
     * flag set again, as a change would set it, so AE2's {@code sortPatterns} runs): same patterns, same order, ties
     * included (ties keep the set's iteration order, which only the same set reproduces). Across the two indexes:
     * the same patterns, and AE2's empty list for a key with none; never a modifiable list.
     */
    private static void compareAll(List<AEKey> keys, Index vanilla, Index patched, long[] counts) throws Exception {
        for (AEKey key : keys) {
            Collection<?> kept = patched.craftingFor(key);
            Collection<?> fresh = patched.resorted(key);
            check(kept.equals(fresh), "the kept order is AE2's sort of the same set for " + key);
            Collection<?> expected = vanilla.craftingFor(key);
            check(kept.size() == expected.size() && new java.util.HashSet<>(kept).equals(new java.util.HashSet<>(expected)),
                    "the same patterns as AE2's index for " + key);
            check(expected.isEmpty() == (kept == Collections.emptyList()) && immutable(kept) && immutable(expected),
                    "the empty list of AE2 for a key with no pattern, never a modifiable list");
            counts[0]++;
        }
    }

    /** Lookups with no change in between: the patched index sorts at most for the first. */
    private static void repeated(AEKey key, Index vanilla, Index patched) throws Exception {
        Collection<?> kept = patched.craftingFor(key);
        Collection<?> shipped = vanilla.craftingFor(key);
        boolean listed = !kept.isEmpty();
        long before = patched.sorts();
        long vanillaBefore = vanilla.sorts();
        for (int i = 0; i < 100; i++) {
            check(patched.craftingFor(key).equals(kept) && vanilla.craftingFor(key).equals(shipped),
                    "repeated lookups with no change agree with the first");
        }
        check(patched.sorts() == before, "no change, no sort");
        check(vanilla.sorts() - vanillaBefore == (listed ? 100 : 0),
                "AE2 as shipped sorts on every lookup of a key with patterns");
    }

    private static boolean immutable(Collection<?> list) {
        try {
            list.add(null);
            return false;
        } catch (UnsupportedOperationException expected) {
            return true;
        }
    }

    /** AE2's shape check on the builds the mod runs on, and its fail-closed answers on changed builds. */
    private static void shapes() throws IOException {
        Function<String, InputStream> compiled = name -> ClassLoader.getSystemResourceAsStream(name);
        check(SortOnceProbe.problem(compiled).isEmpty(), "AE2 as compiled against: " + SortOnceProbe.problem(compiled));
        check(SortOnceProbe.problem(jar(System.getProperty("aco.ae2Jar", ""))).isEmpty(), "AE2 production jar");
        String releases = System.getProperty("aco.releaseAe2Jars", "");
        for (String path : releases.isBlank() ? new String[0] : releases.split(java.io.File.pathSeparator)) {
            String problem = SortOnceProbe.problem(jar(path));
            check(problem.isEmpty(), "release jar " + path + ": " + problem);
            System.out.println("  sort-once shape on " + path.substring(path.lastIndexOf('/') + 1) + ": applies");
        }
        check(SortOnceProbe.problem(with(compiled, KEY, CraftingSortOnceFixture::clearInGetter))
                .startsWith("already sorts once"), "a build that already sorts once is left as it is");
        check(SortOnceProbe.problem(with(compiled, ROOT + "$ProviderState", CraftingSortOnceFixture::forgetFlag))
                .startsWith("a change of the pattern set"), "a change that does not set the flag fails closed");
        check(SortOnceProbe.problem(with(compiled, KEY, CraftingSortOnceFixture::renameFlag)).startsWith("changed"),
                "a renamed field fails closed");
        check(SortOnceProbe.problem(name -> name.startsWith(ROOT + "$ProviderState") ? null : compiled.apply(name))
                .startsWith("a change of the pattern set"), "a missing class fails closed");
        check(SortOnceProbe.problem(name -> null).startsWith("unavailable"), "no AE2: off");
    }

    /** {@code getSortedPatterns} clearing the flag itself, as AE2 1.21 after #9000. */
    private static void clearInGetter(ClassNode node) {
        MethodNode getter = method(node, "getSortedPatterns");
        InsnList clear = new InsnList();
        clear.add(new VarInsnNode(Opcodes.ALOAD, 0));
        clear.add(new InsnNode(Opcodes.ICONST_0));
        clear.add(new FieldInsnNode(Opcodes.PUTFIELD, KEY, "needsSorting", "Z"));
        getter.instructions.insert(clear);
    }

    /** {@code mount} no longer setting the flag after it adds a pattern. */
    private static void forgetFlag(ClassNode node) {
        for (AbstractInsnNode insn : method(node, "mount").instructions) {
            if (insn instanceof FieldInsnNode put && put.name.equals("needsSorting")) {
                method(node, "mount").instructions.set(put.getPrevious(), new InsnNode(Opcodes.ICONST_0));
                return;
            }
        }
    }

    private static void renameFlag(ClassNode node) {
        node.fields.stream().filter(f -> f.name.equals("needsSorting")).forEach(f -> f.name = "dirty");
    }

    private static MethodNode method(ClassNode node, String name) {
        return node.methods.stream().filter(m -> m.name.equals(name)).findFirst().orElseThrow();
    }

    private static Function<String, InputStream> with(Function<String, InputStream> base, String owner,
            java.util.function.Consumer<ClassNode> change) {
        return name -> {
            InputStream raw = base.apply(name);
            if (raw == null || !name.equals(owner + ".class")) {
                return raw;
            }
            try (raw) {
                ClassNode node = node(raw.readAllBytes());
                change.accept(node);
                ClassWriter writer = new ClassWriter(0);
                node.accept(writer);
                return new ByteArrayInputStream(writer.toByteArray());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    private static Function<String, InputStream> jar(String path) {
        check(!path.isBlank(), "a jar path");
        return name -> {
            try (ZipFile zip = new ZipFile(path)) {
                var entry = zip.getEntry(name);
                return entry == null ? null : new ByteArrayInputStream(zip.getInputStream(entry).readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    private static ClassNode node(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    /** AE2's provider index loaded on its own, its sorts counted; patched: what the mixin adds. */
    private static final class Index {
        private final Object index;
        private final Method add;
        private final Method remove;
        private final Method craftingFor;
        private final String tag;
        private long forced;

        Index(boolean patched) throws Exception {
            tag = patched ? "patched" : "vanilla";
            Class<?> type = new Loader(patched, tag).loadClass(ROOT.replace('/', '.'));
            index = type.getConstructor().newInstance();
            add = type.getMethod("addProvider", IGridNode.class);
            remove = type.getMethod("removeProvider", IGridNode.class);
            craftingFor = type.getMethod("getCraftingFor", AEKey.class);
        }

        void add(IGridNode node) throws Exception {
            add.invoke(index, node);
        }

        void remove(IGridNode node) throws Exception {
            remove.invoke(index, node);
        }

        Collection<?> craftingFor(AEKey key) throws Exception {
            return (Collection<?>) craftingFor.invoke(index, key);
        }

        /** Sorts but the ones {@link #resorted} forced. */
        long sorts() {
            return SortCount.of(tag) - forced;
        }

        /** AE2's own sort of the key's pattern set now: its flag set, as a change sets it, then a lookup. */
        Collection<?> resorted(AEKey key) throws Exception {
            Object patterns = ((java.util.Map<?, ?>) field(index, "craftableItems")).get(key);
            if (patterns == null) {
                return craftingFor(key);
            }
            java.lang.reflect.Field flag = patterns.getClass().getDeclaredField("needsSorting");
            flag.setAccessible(true);
            flag.setBoolean(patterns, true);
            forced++;
            return craftingFor(key);
        }

        private static Object field(Object owner, String name) throws ReflectiveOperationException {
            java.lang.reflect.Field field = owner.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(owner);
        }
    }

    /** Loads AE2's provider index classes itself (child first), the rest from the fixture's class path. */
    private static final class Loader extends ClassLoader {
        private final boolean patched;
        private final String tag;

        Loader(boolean patched, String tag) {
            super(CraftingSortOnceFixture.class.getClassLoader());
            this.patched = patched;
            this.tag = tag;
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith(ROOT.replace('/', '.'))) {
                return super.loadClass(name, resolve);
            }
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    byte[] bytes = bytes(name.replace('.', '/'));
                    loaded = defineClass(name, bytes, 0, bytes.length);
                }
                return loaded;
            }
        }

        private byte[] bytes(String internal) throws ClassNotFoundException {
            try (InputStream raw = getParent().getResourceAsStream(internal + ".class")) {
                if (raw == null) {
                    throw new ClassNotFoundException(internal);
                }
                byte[] bytes = raw.readAllBytes();
                return internal.equals(KEY) ? instrument(bytes) : bytes;
            } catch (IOException e) {
                throw new ClassNotFoundException(internal, e);
            }
        }

        /** Counts every sort; patched, also stores false into the flag as the sort begins (the mixin's handler). */
        private byte[] instrument(byte[] bytes) {
            ClassNode node = node(bytes);
            InsnList head = new InsnList();
            head.add(new LdcInsnNode(tag));
            head.add(new MethodInsnNode(Opcodes.INVOKESTATIC, Type.getInternalName(SortCount.class), "sorted",
                    "(Ljava/lang/String;)V", false));
            if (patched) {
                head.add(new VarInsnNode(Opcodes.ALOAD, 0));
                head.add(new InsnNode(Opcodes.ICONST_0));
                head.add(new FieldInsnNode(Opcodes.PUTFIELD, KEY, "needsSorting", "Z"));
            }
            method(node, "sortPatterns").instructions.insert(head);
            ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        }
    }
}
