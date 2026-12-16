package com.syaru.ae2craftingoptimizer.compat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Selection and fingerprint lock of {@code AdvDirectionalBatchMixin}: on with AdvancedAE installed and every
 * slice equal to the production (SRG) jars of AdvancedAE 1.3.5 and AE2 15.4.10; off for the deobfuscated jar, a
 * class missing, one {@code NOP} added to {@code pushInputsDirectionally}, by its own name or the mod id.
 */
public final class AdvCompatProbe {
    private static final String MIXIN = "AdvDirectionalBatchMixin";
    private static final String LOGIC = "net/pedroksl/advanced_ae/common/logic/AdvPatternProviderLogic.class";

    private AdvCompatProbe() {
    }

    public static void verify() throws IOException {
        Function<String, InputStream> production = either(jar("aco.advancedAeJar"), jar("aco.ae2Jar"));
        check(AcoCompatMixinPlugin.compatible(MIXIN, production), "on with the production jars");
        String deobf = System.getProperty("aco.advancedAeDeobfJar", "");
        check(!deobf.isBlank(), "the deobfuscated AdvancedAE jar is on the fixture classpath");
        check(!AcoCompatMixinPlugin.compatible(MIXIN, either(open(deobf), jar("aco.ae2Jar"))), "off for the deobf jar");
        check(!AcoCompatMixinPlugin.compatible(MIXIN, name -> null), "off with the classes missing");
        Function<String, InputStream> missing = name -> name.endsWith("AdvProcessingPattern.class") ? null : production.apply(name);
        check(!AcoCompatMixinPlugin.compatible(MIXIN, missing), "off with one class missing");
        byte[] tampered = nop(production.apply(LOGIC).readAllBytes());
        Function<String, InputStream> changed = name -> LOGIC.equals(name) ? new ByteArrayInputStream(tampered) : production.apply(name);
        check(!AcoCompatMixinPlugin.compatible(MIXIN, changed), "off for one NOP in pushInputsDirectionally");
        options();
    }

    private static void options() throws IOException {
        Path config = Files.createTempFile("aco-adv", ".properties");
        try {
            Map<String, String> installed = Map.of("advanced_ae", "1.3.5-1.20.1");
            check(CompatOptions.read(config, installed).disabled(MIXIN).isEmpty(), "auto by default");
            check("not installed".equals(CompatOptions.read(config, Map.of()).disabled(MIXIN)), "absent mod");
            for (String line : new String[] {MIXIN + "=false", "advanced_ae=false"}) {
                Files.writeString(config, line + "\n", StandardCharsets.UTF_8);
                check("configuration".equals(CompatOptions.read(config, installed).disabled(MIXIN)), "one line: " + line);
            }
            Files.writeString(config, MIXIN + "=auto\n", StandardCharsets.UTF_8);
            check(CompatOptions.read(config, installed).disabled(MIXIN).isEmpty(), "auto by name");
        } finally {
            Files.deleteIfExists(config);
        }
    }

    /** The class with one NOP at the start of {@code pushInputsDirectionally}: still valid, other bytes. */
    private static byte[] nop(byte[] original) {
        ClassNode node = new ClassNode();
        new ClassReader(original).accept(node, 0);
        for (MethodNode method : node.methods) {
            if ("pushInputsDirectionally".equals(method.name)) {
                method.instructions.insert(new InsnNode(Opcodes.NOP));
            }
        }
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static Function<String, InputStream> either(Function<String, InputStream> first, Function<String, InputStream> second) {
        return name -> {
            InputStream found = first.apply(name);
            return found != null ? found : second.apply(name);
        };
    }

    private static Function<String, InputStream> jar(String property) {
        String path = System.getProperty(property, "");
        check(!path.isBlank(), "fixture property " + property);
        return open(path);
    }

    private static Function<String, InputStream> open(String path) {
        return name -> {
            try (ZipFile zip = new ZipFile(path)) {
                var entry = zip.getEntry(name);
                return entry == null ? null : new ByteArrayInputStream(zip.getInputStream(entry).readAllBytes());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        };
    }

    private static void check(boolean valid, String message) {
        if (!valid) {
            throw new AssertionError(message);
        }
    }
}
