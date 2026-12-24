package com.syaru.ae2craftingoptimizer.compat.shape;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Broken builds of one class, derived from a {@link ClassShape} and the real class: each removes exactly one thing
 * the shape requires (the class, a field's type, a method's descriptor, one required instruction, a property of a
 * body, an inherited member, the confinement of a change), so each must turn the optimization off. Also the
 * unrelated edits (a new method, one more instruction in a method the shape does not name) that must not.
 */
public final class ShapeMutations {
    /** A changed build of {@code owner}: its bytes, or null for the class gone. */
    public record Mutation(String what, byte[] bytes) {
    }

    private static final String CHANGED = "Lzz/Changed;";

    private ShapeMutations() {
    }

    public static List<Mutation> broken(ClassShape shape, ClassNode original) {
        List<Mutation> out = new ArrayList<>();
        out.add(new Mutation("class missing", null));
        for (ClassShape.Member member : shape.members()) {
            member(out, member, original);
        }
        for (ClassShape.Confined rule : shape.confined()) {
            if (!lacksField(rule, original)) {
                out.add(intruder(rule, original));
            }
        }
        return out;
    }

    /** Whether the rule is on writes of a field this build does not have (one of a later build of the same shape). */
    private static boolean lacksField(ClassShape.Confined rule, ClassNode original) {
        String field = rule.what().substring("writes ".length() - 1).trim();
        return rule.what().startsWith("writes ") && original.fields.stream().noneMatch(one -> one.name.equals(field));
    }

    /** Edits the shape does not care about: each must keep the optimization on. */
    public static List<Mutation> unrelated(ClassShape shape, ClassNode original) {
        List<Mutation> out = new ArrayList<>();
        out.add(edit("an added method", original, node -> node.methods.add(trivial("acoUnrelated", "()V"))));
        for (MethodNode method : original.methods) {
            if (!named(shape, method) && method.instructions.size() > 0) {
                out.add(edit("one more instruction in " + method.name, original,
                        node -> find(node, method).instructions.insert(new InsnNode(Opcodes.NOP))));
                break;
            }
        }
        return out;
    }

    private static void member(List<Mutation> out, ClassShape.Member member, ClassNode original) {
        switch (member.kind()) {
            case FIELD -> out.add(edit("field " + member.name() + " retyped", original,
                    node -> field(node, member).desc = CHANGED));
            case METHOD -> method(out, member, original);
            case OPTIONAL -> optional(out, member, original);
            case ABSENT -> out.add(edit(member.name() + " declared", original,
                    node -> node.methods.add(trivial(member.name(), member.desc()))));
            case ANY -> stripEverywhere(out, member, original);
        }
    }

    private static void method(List<Mutation> out, ClassShape.Member member, ClassNode original) {
        if (member.desc() == null) {
            out.add(edit(member.name() + " renamed", original,
                    node -> matching(node, member).forEach(method -> method.name = "acoRenamed")));
            needs(out, member, original);
            return;
        }
        out.add(edit(member.name() + " retyped", original, node -> {
            for (MethodNode method : matching(node, member)) {
                method.desc = "(" + CHANGED + method.desc.substring(1);
            }
        }));
        needs(out, member, original);
    }

    private static void optional(List<Mutation> out, ClassShape.Member member, ClassNode original) {
        if (!matching(original, member).isEmpty()) {
            needs(out, member, original);
            return;
        }
        out.add(edit(member.name() + " declared with another answer", original, node -> {
            MethodNode method = trivial(member.name(), member.desc());
            method.instructions.clear();
            method.instructions.add(new InsnNode(Opcodes.NOP));
            method.instructions.add(new InsnNode(Opcodes.ICONST_0));
            method.instructions.add(new InsnNode(Opcodes.IRETURN));
            node.methods.add(method);
        }));
    }

    private static void needs(List<Mutation> out, ClassShape.Member member, ClassNode original) {
        for (Need need : member.needs()) {
            if (need.insn() == null) {
                Mutation broken = breaker(member, need, original);
                if (broken != null) {
                    out.add(broken);
                }
                continue;
            }
            out.add(edit(member.name() + " without " + need.what(), original,
                    node -> matching(node, member).forEach(method -> strip(method, need))));
            if (need.body() != null) {
                ordered(out, member, need, original);
            }
        }
    }

    /**
     * A need on an instruction and the body around it (once; after another): its instruction doubled, or moved to
     * the front of the body. The ones that break it are kept; one of them must.
     */
    private static void ordered(List<Mutation> out, ClassShape.Member member, Need need, ClassNode original) {
        List<Mutation> tries = List.of(
                edit(member.name() + " with " + need.what() + " twice", original,
                        node -> matching(node, member).forEach(method -> duplicate(method, need))),
                edit(member.name() + " out of order: " + need.what(), original,
                        node -> matching(node, member).forEach(method -> first(method, need))));
        int kept = 0;
        for (Mutation mutation : tries) {
            if (breaks(member, need, mutation, original)) {
                out.add(mutation);
                kept++;
            }
        }
        if (kept == 0) {
            throw new AssertionError("no generic break for " + original.name + "." + member.name() + ": " + need.what());
        }
    }

    private static boolean breaks(ClassShape.Member member, Need need, Mutation mutation, ClassNode original) {
        ClassNode changed = Bytecode.read(name -> new java.io.ByteArrayInputStream(mutation.bytes()), original.name);
        return changed != null && !need.test(Bytecode.method(changed, member.name(), member.desc()));
    }

    /** The first instruction {@code need} names, moved to the start of the body. */
    private static void first(MethodNode method, Need need) {
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (need.insn().test(insn)) {
                method.instructions.remove(insn);
                method.instructions.insert(insn);
                return;
            }
        }
    }

    /** The first generic breaker that makes {@code need} fail on the member: null if none does (hand-tested). */
    public static Mutation breaker(ClassShape.Member member, Need need, ClassNode original) {
        List<Consumer<MethodNode>> breakers = List.of(
                method -> method.instructions.insert(new InsnNode(Opcodes.NOP)),
                method -> method.instructions.insert(writeStatic(original.name)),
                method -> method.instructions.insert(calls(original.name, method.desc)),
                method -> method.instructions.insert(readField(original.name)),
                method -> method.instructions.insert(calls(named(need), "()V")),
                method -> method.tryCatchBlocks.clear());
        for (Consumer<MethodNode> breaker : breakers) {
            Mutation mutation = edit(member.name() + " breaking " + need.what(), original,
                    node -> matching(node, member).forEach(breaker));
            if (breaks(member, need, mutation, original)) {
                return mutation;
            }
        }
        return null;
    }

    private static void stripEverywhere(List<Mutation> out, ClassShape.Member member, ClassNode original) {
        for (Need need : member.needs()) {
            out.add(edit("no method " + need.what(), original, node -> node.methods.forEach(m -> strip(m, need))));
        }
    }

    /** A copy of an allowed method that makes the change, under a name the rule does not allow. */
    private static Mutation intruder(ClassShape.Confined rule, ClassNode original) {
        return edit("another method " + rule.what(), original, node -> {
            for (MethodNode method : List.copyOf(node.methods)) {
                if (rule.allowed().contains(method.name) && rule.change().test(method)) {
                    MethodNode copy = new MethodNode(Opcodes.ACC_PRIVATE | (method.access & Opcodes.ACC_STATIC),
                            "acoIntruder", method.desc, null, null);
                    method.accept(copy);
                    node.methods.add(copy);
                    return;
                }
            }
            throw new AssertionError("no allowed method makes the change: " + rule.what());
        });
    }

    private static void strip(MethodNode method, Need need) {
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (need.insn().test(insn)) {
                method.instructions.remove(insn);
            }
        }
    }

    private static void duplicate(MethodNode method, Need need) {
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (need.insn().test(insn)) {
                method.instructions.insertBefore(insn, insn.clone(Map.of()));
                return;
            }
        }
    }

    private static InsnList writeStatic(String owner) {
        InsnList list = new InsnList();
        list.add(new InsnNode(Opcodes.ACONST_NULL));
        list.add(new FieldInsnNode(Opcodes.PUTSTATIC, owner, "acoProbe", "Ljava/lang/Object;"));
        return list;
    }

    /** The class a "calls nothing / only ... on X" need names (its last word), or java/lang/Object. */
    private static String named(Need need) {
        int on = need.what().lastIndexOf(" on ");
        return on < 0 ? "java/lang/Object" : need.what().substring(on + 4);
    }

    /** A read of another field of {@code owner} (an output buffer, say). */
    private static InsnList readField(String owner) {
        InsnList list = new InsnList();
        list.add(new org.objectweb.asm.tree.VarInsnNode(Opcodes.ALOAD, 0));
        list.add(new FieldInsnNode(Opcodes.GETFIELD, owner, "acoProbe", "J"));
        list.add(new InsnNode(Opcodes.POP2));
        return list;
    }

    /**
     * A call to {@code owner} and to every object type (or array element type) among the parameters of {@code desc}.
     */
    private static InsnList calls(String owner, String desc) {
        InsnList list = new InsnList();
        list.add(new MethodInsnNode(Opcodes.INVOKESTATIC, owner, "acoProbe", "()V", false));
        for (Type type : Type.getArgumentTypes(desc)) {
            Type element = type.getSort() == Type.ARRAY ? type.getElementType() : type;
            if (element.getSort() == Type.OBJECT) {
                list.add(new MethodInsnNode(Opcodes.INVOKESTATIC, element.getInternalName(), "acoProbe", "()V", false));
            }
        }
        return list;
    }

    private static MethodNode trivial(String name, String desc) {
        MethodNode method = new MethodNode(Opcodes.ACC_PUBLIC, name, desc, null, null);
        method.instructions.add(new InsnNode(Opcodes.RETURN));
        return method;
    }

    private static boolean named(ClassShape shape, MethodNode method) {
        for (ClassShape.Member member : shape.members()) {
            if (Bytecode.method(single(method), member.name(), member.desc()) != null) {
                return true;
            }
        }
        for (ClassShape.Confined rule : shape.confined()) {
            if (rule.allowed().contains(method.name)) {
                return true;
            }
        }
        return method.name.startsWith("<");
    }

    private static ClassNode single(MethodNode method) {
        ClassNode node = new ClassNode();
        node.methods.add(method);
        return node;
    }

    private static List<MethodNode> matching(ClassNode node, ClassShape.Member member) {
        List<MethodNode> out = new ArrayList<>();
        for (MethodNode method : node.methods) {
            if (Bytecode.method(single(method), member.name(), member.desc()) != null) {
                out.add(method);
            }
        }
        return out;
    }

    private static FieldNode field(ClassNode node, ClassShape.Member member) {
        return Bytecode.field(node, member.name(), member.desc());
    }

    private static MethodNode find(ClassNode node, MethodNode like) {
        return Bytecode.method(node, like.name, like.desc);
    }

    /** {@code original} with {@code change} applied to a fresh copy, written back to bytes. */
    public static Mutation edit(String what, ClassNode original, Consumer<ClassNode> change) {
        ClassNode copy = new ClassNode();
        original.accept(copy);
        change.accept(copy);
        ClassWriter writer = new ClassWriter(0);
        copy.accept(writer);
        return new Mutation(what, writer.toByteArray());
    }
}
