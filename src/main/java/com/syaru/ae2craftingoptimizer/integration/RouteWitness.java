package com.syaru.ae2craftingoptimizer.integration;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import net.minecraftforge.common.capabilities.Capability;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

public final class RouteWitness {
    private static final String PROVIDER = "net/blay09/mods/balm/forge/capability/ForgeBalmCapabilities$BlockEntityCapabilityProvider";
    private static final String TYPE = "net/blay09/mods/balm/api/capability/CapabilityType";
    private static final String PROVIDER_DOT = PROVIDER.replace('/', '.');
    private static final String TYPE_DOT = TYPE.replace('/', '.');
    private static final String CAP = "net/minecraftforge/common/capabilities/Capability";
    private static final String LAZY = "net/minecraftforge/common/util/LazyOptional";
    private static final String GET_CAP_DESC = "(L" + CAP + ";Lnet/minecraft/core/Direction;)L" + LAZY + ";";

    private static volatile int typeState;     // 0=unseen, 1=verified, -1=rejected
    private static volatile int providerState;

    private static final ClassValue<Field> PROVIDER_FIELD = fieldCache("type");
    private static final ClassValue<Field> TYPE_FIELD = fieldCache("backingType");

    private RouteWitness() {}

    public static void observe(ClassNode targetClass, boolean ownersAllowed) {
        if (targetClass == null) return;
        if (TYPE.equals(targetClass.name)) {
            typeState = (ownersAllowed && typeState != -1 && auditType(targetClass)) ? 1 : -1;
        } else if (PROVIDER.equals(targetClass.name)) {
            providerState = (ownersAllowed && providerState != -1 && auditProvider(targetClass)) ? 1 : -1;
        }
    }

    public static Capability<?> eligible(Object provider) {
        if (provider == null || typeState != 1 || providerState != 1) return null;
        try {
            Class<?> pc = provider.getClass();
            if (!PROVIDER_DOT.equals(pc.getName()) || pc.getClassLoader() != Capability.class.getClassLoader()
                || !Modifier.isFinal(pc.getModifiers())) return null;
            Field pf = PROVIDER_FIELD.get(pc);
            Object typeObj = pf == null ? null : pf.get(provider);
            if (typeObj == null) return null;
            Class<?> tc = typeObj.getClass();
            if (!TYPE_DOT.equals(tc.getName()) || tc.getClassLoader() != pc.getClassLoader()
                || !isPublicFinal(tc.getModifiers())) return null;
            Field tf = TYPE_FIELD.get(tc);
            Object cap = tf == null ? null : tf.get(typeObj);
            return cap instanceof Capability<?> c ? c : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean auditType(ClassNode cn) {
        if (!checkRecordClass(cn, "backingType", "Ljava/lang/Object;")) return false;
        MethodNode m = findMethod(cn, "backingType", "()Ljava/lang/Object;");
        if (m == null) return false;
        AbstractInsnNode n = nextOp(m.instructions.getFirst());
        if (!isVar(n, Opcodes.ALOAD, 0)) return false;
        n = nextOp(n.getNext());
        if (!isField(n, Opcodes.GETFIELD, TYPE, "backingType", "Ljava/lang/Object;")) return false;
        n = nextOp(n.getNext());
        return n != null && n.getOpcode() == Opcodes.ARETURN && nextOp(n.getNext()) == null;
    }

    private static boolean auditProvider(ClassNode cn) {
        if (!checkRecordClass(cn, "type", "L" + TYPE + ";")) return false;
        MethodNode m = findMethod(cn, "getCapability", GET_CAP_DESC);
        if (m == null) return false;
        AbstractInsnNode n = nextOp(m.instructions.getFirst());
        if (!isVar(n, Opcodes.ALOAD, 0)) return false;
        n = nextOp(n.getNext());
        if (!isField(n, Opcodes.GETFIELD, PROVIDER, "type", "L" + TYPE + ";")) return false;
        n = nextOp(n.getNext());
        if (!isMethod(n, Opcodes.INVOKEVIRTUAL, TYPE, "backingType", "()Ljava/lang/Object;", false)) return false;
        n = nextOp(n.getNext());
        if (!(n instanceof TypeInsnNode t) || t.getOpcode() != Opcodes.CHECKCAST || !CAP.equals(t.desc)) return false;
        n = nextOp(n.getNext());
        if (!isVar(n, Opcodes.ASTORE, 3)) return false;
        n = nextOp(n.getNext());
        if (!isVar(n, Opcodes.ALOAD, 1)) return false;
        n = nextOp(n.getNext());
        if (!isVar(n, Opcodes.ALOAD, 3)) return false;
        n = nextOp(n.getNext());
        if (!(n instanceof JumpInsnNode j) || j.getOpcode() != Opcodes.IF_ACMPNE
            || j.label == null || !m.instructions.contains(j.label)) return false;
        AbstractInsnNode miss = nextOp(j.label);
        if (!isMethod(miss, Opcodes.INVOKESTATIC, LAZY, "empty", "()L" + LAZY + ";", false)) return false;
        miss = nextOp(miss.getNext());
        return miss != null && miss.getOpcode() == Opcodes.ARETURN;
    }

    private static boolean checkRecordClass(ClassNode cn, String fieldName, String fieldDesc) {
        if (!isFinalRecord(cn) || cn.fields == null) return false;
        for (FieldNode f : cn.fields) {
            if (fieldName.equals(f.name) && fieldDesc.equals(f.desc)
                && (f.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL | Opcodes.ACC_STATIC)) == (Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL)) {
                return true;
            }
        }
        return false;
    }

    private static MethodNode findMethod(ClassNode cn, String name, String desc) {
        if (cn.methods == null) return null;
        for (MethodNode m : cn.methods) {
            if (name.equals(m.name) && desc.equals(m.desc)) {
                int bad = Opcodes.ACC_STATIC | Opcodes.ACC_SYNCHRONIZED | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE;
                return ((m.access & bad) == 0 && (m.tryCatchBlocks == null || m.tryCatchBlocks.isEmpty())) ? m : null;
            }
        }
        return null;
    }

    private static AbstractInsnNode nextOp(AbstractInsnNode n) {
        while (n != null && n.getOpcode() < 0) {
            if (!(n instanceof LabelNode || n instanceof LineNumberNode || n instanceof FrameNode)) return null;
            n = n.getNext();
        }
        return n;
    }

    private static boolean isFinalRecord(ClassNode cn) {
        return "java/lang/Record".equals(cn.superName)
                && (cn.access & Opcodes.ACC_RECORD) != 0
                && (cn.access & (Opcodes.ACC_FINAL | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT))
                        == Opcodes.ACC_FINAL;
    }

    private static boolean isPublicFinal(int mod) {
        return (mod & (Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL)) == (Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL);
    }

    private static boolean isVar(AbstractInsnNode n, int op, int idx) {
        return n instanceof VarInsnNode v && v.getOpcode() == op && v.var == idx;
    }

    private static boolean isField(AbstractInsnNode n, int op, String owner, String name, String desc) {
        return n instanceof FieldInsnNode f && f.getOpcode() == op && owner.equals(f.owner) && name.equals(f.name) && desc.equals(f.desc);
    }

    private static boolean isMethod(AbstractInsnNode n, int op, String owner, String name, String desc, boolean itf) {
        return n instanceof MethodInsnNode m && m.getOpcode() == op && m.itf == itf && owner.equals(m.owner) && name.equals(m.name) && desc.equals(m.desc);
    }

    private static ClassValue<Field> fieldCache(String name) {
        return new ClassValue<>() {
            @Override protected Field computeValue(Class<?> type) {
                try {
                    Field f = type.getDeclaredField(name);
                    int m = f.getModifiers();
                    if (!Modifier.isPrivate(m) || !Modifier.isFinal(m) || Modifier.isStatic(m)) return null;
                    f.setAccessible(true);
                    return f;
                } catch (Throwable t) {
                    return null;
                }
            }
        };
    }
}
