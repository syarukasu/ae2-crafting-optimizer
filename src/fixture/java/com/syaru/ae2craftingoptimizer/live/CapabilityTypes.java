package com.syaru.ae2craftingoptimizer.live;

import java.io.IOException;
import java.io.InputStream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

/**
 * Forge's {@code CapabilityToken}, whose type the game's own launch writes into each token. Here a token is named by its
 * class: each capability is one of its own, which is all its users ask.
 */
final class CapabilityTypes {
    static final String TOKEN = "net/minecraftforge/common/capabilities/CapabilityToken.class";

    private CapabilityTypes() {
    }

    static byte[] token() throws IOException {
        ClassNode node = new ClassNode();
        try (InputStream in = ClassLoader.getSystemResourceAsStream(TOKEN)) {
            new ClassReader(in).accept(node, 0);
        }
        for (MethodNode method : node.methods) {
            if ("getType".equals(method.name)) {
                InsnList named = new InsnList();
                named.add(new VarInsnNode(Opcodes.ALOAD, 0));
                named.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/Object", "getClass", "()Ljava/lang/Class;"));
                named.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/Class", "getName", "()Ljava/lang/String;"));
                named.add(new InsnNode(Opcodes.ARETURN));
                method.instructions = named;
                method.tryCatchBlocks.clear();
                method.localVariables = null;
            }
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
