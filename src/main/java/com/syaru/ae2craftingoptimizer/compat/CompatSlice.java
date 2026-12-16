package com.syaru.ae2craftingoptimizer.compat;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * A dependency of one optimization. Only the named methods and fields matter. A fresh constant pool
 * excludes changes to unrelated code, line numbers, source paths, stack frames and debug locals.
 * Include the parent for lookups through a superclass and the method bodies for behavioral assumptions.
 * A synthetic lambda body is named by its owner method with a wildcard ({@code lambda$owner$*}), never by
 * javac's number, see {@link LambdaNames}. A slice may accept several audited builds of the same members
 * (one fingerprint each), for example a pack's own jar beside the public release it was audited against.
 */
record CompatSlice(String owner, String members, Set<String> fingerprints) {
    CompatSlice(String owner, String members, String... fingerprints) {
        this(owner, members, Set.of(fingerprints));
    }

    boolean matches(Function<String, InputStream> lookup) {
        try (InputStream raw = lookup.apply(owner + ".class")) {
            return raw != null && fingerprints.contains(signature(raw, members));
        } catch (IOException | RuntimeException unreadable) {
            return false;
        }
    }

    static String signature(InputStream raw, String names) throws IOException {
        ClassNode node = new ClassNode();
        new ClassReader(raw).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        Set<String> selected = Set.of(names.split(" "));
        List<MethodNode> lambdas = LambdaNames.normalize(node, selected);
        ClassWriter out = new ClassWriter(0);
        out.visit(Opcodes.V17, node.access, node.name, null, node.superName, null);
        for (var field : node.fields) {
            if (selected.contains(field.name)) {
                out.visitField(field.access, field.name, field.desc, null, field.value).visitEnd();
            }
        }
        for (MethodNode method : node.methods) {
            if (selected.contains(method.name)) {
                method.accept(out);
            }
        }
        for (MethodNode lambda : lambdas) {
            lambda.accept(out);
        }
        out.visitEnd();
        return digest(out.toByteArray());
    }

    private static String digest(byte[] code) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(code));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
