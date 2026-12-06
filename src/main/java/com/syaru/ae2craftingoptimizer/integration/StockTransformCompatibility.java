package com.syaru.ae2craftingoptimizer.integration;

import cpw.mods.modlauncher.api.ITransformationService;
import cpw.mods.modlauncher.api.ITransformer;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LineNumberNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.VarInsnNode;

import java.io.IOException;
import java.io.InputStream;
import java.lang.module.ModuleDescriptor;
import java.lang.module.ModuleReader;
import java.lang.module.ResolvedModule;
import java.lang.reflect.Modifier;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public final class StockTransformCompatibility {
    private static final String MIXIN_MERGED_DESC = "Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String SERVICE_API = "cpw.mods.modlauncher.api.ITransformationService";
    private static final String SUPER_ADD_TO_DESC = "(Ljava/lang/Object;J)J";

    public record AbiPin(
            String targetInternalName,
            String stockSuperInternalName,
            String addToDescriptor,
            String ownMixinClassName,
            Set<String> allowedInterfaces,
            Set<String> allowedMixinMethodKeys,
            Set<String> allowedFieldKeys) {}

    public record ServicePin(
            String moduleName,
            String serviceClassName,
            String transformerClassName,
            byte[] serviceSha256,
            byte[] transformerSha256,
            String expectedTargetClassName) {}

    private StockTransformCompatibility() {}

    public static boolean verifyPostApply(ClassNode node, AbiPin pin) {
        if (node == null || pin == null || !pin.targetInternalName().equals(node.name)
                || !pin.stockSuperInternalName().equals(node.superName)) {
            return false;
        }
        int nonClassFlags = Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT | Opcodes.ACC_ENUM | Opcodes.ACC_ANNOTATION;
        if ((node.access & Opcodes.ACC_FINAL) == 0 || (node.access & nonClassFlags) != 0) {
            return false;
        }
        List<String> ifaces = node.interfaces == null ? List.of() : node.interfaces;
        if (ifaces.size() != pin.allowedInterfaces().size() || !Set.copyOf(ifaces).equals(pin.allowedInterfaces())) {
            return false;
        }
        Set<String> seenFields = new HashSet<>();
        if (node.fields != null) {
            for (FieldNode f : node.fields) {
                if (f.access != Opcodes.ACC_PRIVATE || f.value != null) {
                    return false;
                }
                String key = f.name + ":" + f.desc;
                if (!pin.allowedFieldKeys().contains(key) || !seenFields.add(key)) {
                    return false;
                }
            }
        }
        boolean seenInit = false;
        boolean seenAddTo = false;
        Set<String> seenMixinMethods = new HashSet<>();
        if (node.methods == null) {
            return false;
        }
        for (MethodNode m : node.methods) {
            if ("<init>".equals(m.name) && "()V".equals(m.desc)) {
                if (seenInit || !isStockOriginalMethod(m, Opcodes.ACC_PUBLIC) || !matchesStockInit(m, pin.stockSuperInternalName())) {
                    return false;
                }
                seenInit = true;
            } else if ("addTo".equals(m.name) && pin.addToDescriptor().equals(m.desc)) {
                int bridgeFlags = Opcodes.ACC_PUBLIC | Opcodes.ACC_BRIDGE | Opcodes.ACC_SYNTHETIC;
                if (seenAddTo || !isStockOriginalMethod(m, bridgeFlags) || !matchesStockAddTo(m, pin.stockSuperInternalName())) {
                    return false;
                }
                seenAddTo = true;
            } else {
                String key = m.name + m.desc;
                if (!pin.allowedMixinMethodKeys().contains(key) || !seenMixinMethods.add(key)
                        || countMixinMerged(m, pin.ownMixinClassName()) != 1) {
                    return false;
                }
            }
        }
        return seenInit && seenAddTo && seenFields.equals(pin.allowedFieldKeys()) && seenMixinMethods.equals(pin.allowedMixinMethodKeys());
    }

    public static boolean verifyClasses(
            ModuleLayer serviceLayer, ServicePin pin, Class<?> targetClass, Class<?> stockParentClass) {
        if (serviceLayer == null || pin == null || targetClass == null || stockParentClass == null
                || pin.serviceSha256() == null || pin.transformerSha256() == null
                || pin.serviceSha256().length != 32 || pin.transformerSha256().length != 32) {
            return false;
        }
        if (!pin.expectedTargetClassName().equals(targetClass.getName())
                || targetClass.getSuperclass() != stockParentClass) {
            return false;
        }
        Module matched = null;
        for (Module m : serviceLayer.modules()) {
            if (pin.moduleName().equals(m.getName())) {
                if (matched != null) {
                    return false;
                }
                matched = m;
            }
        }
        if (matched == null || !hasExactServiceProvider(matched.getDescriptor(), pin.serviceClassName())) {
            return false;
        }
        Class<?> serviceCls = Class.forName(matched, pin.serviceClassName());
        Class<?> transformerCls = Class.forName(matched, pin.transformerClassName());
        if (serviceCls == null || transformerCls == null
                || serviceCls.getModule() != matched || transformerCls.getModule() != matched
                || !ITransformationService.class.isAssignableFrom(serviceCls)
                || !ITransformer.class.isAssignableFrom(transformerCls)
                || serviceCls.isInterface() || Modifier.isAbstract(serviceCls.getModifiers())
                || transformerCls.isInterface() || Modifier.isAbstract(transformerCls.getModifiers())) {
            return false;
        }
        Optional<ResolvedModule> resolved = serviceLayer.configuration().findModule(pin.moduleName());
        if (resolved.isEmpty()) {
            return false;
        }
        try (ModuleReader reader = resolved.get().reference().open()) {
            return matchesSha256(reader, toResource(pin.serviceClassName()), pin.serviceSha256())
                    && matchesSha256(reader, toResource(pin.transformerClassName()), pin.transformerSha256());
        } catch (IOException | NoSuchAlgorithmException | SecurityException e) {
            return false;
        }
    }

    private static boolean isStockOriginalMethod(MethodNode m, int expectedAccess) {
        return m.access == expectedAccess && countAnyMixinMerged(m) == 0
            && (m.tryCatchBlocks == null || m.tryCatchBlocks.isEmpty()) && (m.exceptions == null || m.exceptions.isEmpty());
    }

    private static boolean matchesStockInit(MethodNode m, String superName) {
        List<AbstractInsnNode> insns = realInsns(m);
        if (insns.size() != 3) {
            return false;
        }
        return insns.get(0) instanceof VarInsnNode v0 && v0.getOpcode() == Opcodes.ALOAD && v0.var == 0
                && insns.get(1) instanceof MethodInsnNode mi && mi.getOpcode() == Opcodes.INVOKESPECIAL
                && !mi.itf && superName.equals(mi.owner) && "<init>".equals(mi.name) && "()V".equals(mi.desc)
                && insns.get(2) instanceof InsnNode ret && ret.getOpcode() == Opcodes.RETURN;
    }

    private static boolean matchesStockAddTo(MethodNode m, String superName) {
        List<AbstractInsnNode> insns = realInsns(m);
        if (insns.size() != 5) {
            return false;
        }
        return insns.get(0) instanceof VarInsnNode v0 && v0.getOpcode() == Opcodes.ALOAD && v0.var == 0
                && insns.get(1) instanceof VarInsnNode v1 && v1.getOpcode() == Opcodes.ALOAD && v1.var == 1
                && insns.get(2) instanceof VarInsnNode v2 && v2.getOpcode() == Opcodes.LLOAD && v2.var == 2
                && insns.get(3) instanceof MethodInsnNode mi && mi.getOpcode() == Opcodes.INVOKESPECIAL
                && !mi.itf && superName.equals(mi.owner) && "addTo".equals(mi.name) && SUPER_ADD_TO_DESC.equals(mi.desc)
                && insns.get(4) instanceof InsnNode ret && ret.getOpcode() == Opcodes.LRETURN;
    }

    private static List<AbstractInsnNode> realInsns(MethodNode m) {
        List<AbstractInsnNode> out = new ArrayList<>();
        for (AbstractInsnNode n = m.instructions.getFirst(); n != null; n = n.getNext()) {
            if (!(n instanceof LabelNode || n instanceof LineNumberNode || n instanceof FrameNode)) {
                out.add(n);
            }
        }
        return out;
    }

    private static int countAnyMixinMerged(MethodNode m) {
        return countMixinMerged(m, null);
    }

    private static int countMixinMerged(MethodNode m, String expectedMixin) {
        int count = 0;
        for (List<AnnotationNode> list : List.of(
                m.visibleAnnotations == null ? List.<AnnotationNode>of() : m.visibleAnnotations,
                m.invisibleAnnotations == null ? List.<AnnotationNode>of() : m.invisibleAnnotations)) {
            for (AnnotationNode a : list) {
                if (MIXIN_MERGED_DESC.equals(a.desc)) {
                    if (expectedMixin == null) {
                        count++;
                    } else if (expectedMixin.equals(annotationValue(a, "mixin"))) {
                        count++;
                    } else {
                        return -1;
                    }
                }
            }
        }
        return count;
    }

    private static Object annotationValue(AnnotationNode a, String key) {
        if (a.values == null) {
            return null;
        }
        for (int i = 0; i + 1 < a.values.size(); i += 2) {
            if (key.equals(a.values.get(i))) {
                return a.values.get(i + 1);
            }
        }
        return null;
    }

    private static boolean hasExactServiceProvider(ModuleDescriptor desc, String serviceClassName) {
        int matched = 0;
        for (ModuleDescriptor.Provides p : desc.provides()) {
            if (SERVICE_API.equals(p.service())) {
                if (!List.of(serviceClassName).equals(p.providers())) {
                    return false;
                }
                matched++;
            }
        }
        return matched == 1;
    }

    private static String toResource(String className) {
        return className.replace('.', '/') + ".class";
    }

    private static boolean matchesSha256(ModuleReader reader, String resource, byte[] expected)
            throws IOException, NoSuchAlgorithmException {
        Optional<InputStream> stream = reader.open(resource);
        if (stream.isEmpty()) {
            return false;
        }
        try (InputStream in = stream.get()) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[4096];
            int r;
            while ((r = in.read(buf)) != -1) {
                md.update(buf, 0, r);
            }
            return MessageDigest.isEqual(md.digest(), expected);
        }
    }
}
