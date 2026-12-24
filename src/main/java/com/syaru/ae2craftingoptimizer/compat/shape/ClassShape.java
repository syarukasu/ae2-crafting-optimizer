package com.syaru.ae2craftingoptimizer.compat.shape;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * What one optimization needs of one class, checked by structure instead of a fingerprint: the fields and methods
 * it shadows, injects into or calls (name and descriptor), the instructions its equivalence rests on ({@link Need}),
 * a member that must stay inherited, and the methods that alone may change a field it relies on. Anything else in
 * the class may change (other members, line numbers, constant pool order, javac's lambda numbers) without turning
 * the optimization off; a missing class, a changed descriptor or a missing assumption turns it off.
 */
public final class ClassShape {
    /** How a member is required. */
    enum Kind { FIELD, METHOD, OPTIONAL, ABSENT, ANY, PARENT }

    /** A required member: for {@link Kind#ANY}, some method meeting {@code needs}, described by {@code name}. */
    record Member(Kind kind, String name, String desc, List<Need> needs) {
    }

    /** Only the methods {@code allowed} (and none else) may contain {@code change}. */
    record Confined(String what, Need change, List<String> allowed) {
    }

    private final String owner;
    private final List<Member> members = new ArrayList<>();
    private final List<Confined> confined = new ArrayList<>();

    public ClassShape(String owner) {
        this.owner = owner;
    }

    String owner() {
        return owner;
    }

    List<Member> members() {
        return List.copyOf(members);
    }

    /** Adds the names of the methods this shape requires, forbids or confines a change to. */
    void collectMethods(Set<String> names) {
        for (Member member : members) {
            if (member.kind() == Kind.METHOD || member.kind() == Kind.OPTIONAL || member.kind() == Kind.ABSENT) {
                names.add(member.name());
            }
        }
        for (Confined rule : confined) {
            names.addAll(rule.allowed());
        }
    }

    List<Confined> confined() {
        return List.copyOf(confined);
    }

    public ClassShape field(String name, String desc) {
        members.add(new Member(Kind.FIELD, name, desc, List.of()));
        return this;
    }

    /** A method ({@code desc} null: any descriptor) whose body meets every one of {@code needs}. */
    public ClassShape method(String name, String desc, Need... needs) {
        members.add(new Member(Kind.METHOD, name, desc, List.of(needs)));
        return this;
    }

    /** A method that may be inherited instead; when declared here, its body meets {@code needs}. */
    public ClassShape optional(String name, String desc, Need... needs) {
        members.add(new Member(Kind.OPTIONAL, name, desc, List.of(needs)));
        return this;
    }

    /** A method (or field) this class must not declare: the inherited one is the one relied on. */
    public ClassShape absent(String name, String desc) {
        members.add(new Member(Kind.ABSENT, name, desc, List.of()));
        return this;
    }

    /** Some method (a synthetic lambda, say) whose body meets every one of {@code needs}. */
    public ClassShape any(String what, Need... needs) {
        members.add(new Member(Kind.ANY, what, null, List.of(needs)));
        return this;
    }

    /** The class extends {@code superName} directly (internal name). */
    public ClassShape parent(String superName) {
        members.add(new Member(Kind.PARENT, superName, null, List.of()));
        return this;
    }

    /** No method but {@code allowed} (constructors included only when named) contains {@code change}. */
    public ClassShape confine(String what, Need change, String... allowed) {
        confined.add(new Confined(what, change, List.of(allowed)));
        return this;
    }

    /** Why the class {@code lookup} serves breaks this shape, or "" when it does not. */
    public String problem(Function<String, InputStream> lookup) {
        ClassNode node = Bytecode.read(lookup, owner);
        if (node == null) {
            return "unavailable: " + owner;
        }
        for (Member member : members) {
            String broken = problem(node, member);
            if (!broken.isEmpty()) {
                return "changed: " + owner + broken;
            }
        }
        for (Confined rule : confined) {
            String other = intruder(node, rule);
            if (other != null) {
                return "changed: " + owner + "." + other + " also " + rule.what();
            }
        }
        return "";
    }

    /** The first problem of {@code shapes}, or "". */
    public static String problem(List<ClassShape> shapes, Function<String, InputStream> lookup) {
        for (ClassShape shape : shapes) {
            String problem = shape.problem(lookup);
            if (!problem.isEmpty()) {
                return problem;
            }
        }
        return "";
    }

    private static String problem(ClassNode node, Member member) {
        return switch (member.kind()) {
            case FIELD -> Bytecode.field(node, member.name(), member.desc()) == null ? signature(member) : "";
            case METHOD -> declared(node, member, signature(member));
            case OPTIONAL -> declared(node, member, "");
            case ABSENT -> absent(node, member);
            case ANY -> anyMeets(node, member.needs()) ? "" : ": no method " + member.name();
            case PARENT -> member.name().equals(node.superName) ? "" : " no longer extends " + member.name();
        };
    }

    /** The member's unmet need, or {@code missing} when the class does not declare it. */
    private static String declared(ClassNode node, Member member, String missing) {
        MethodNode method = Bytecode.method(node, member.name(), member.desc());
        return method == null ? missing : unmet(method, member);
    }

    private static String absent(ClassNode node, Member member) {
        boolean declared = Bytecode.method(node, member.name(), member.desc()) != null
                || Bytecode.field(node, member.name(), member.desc()) != null;
        return declared ? signature(member) + " is declared, not inherited" : "";
    }

    private static String signature(Member member) {
        return "." + member.name() + " " + (member.desc() == null ? "" : member.desc());
    }

    private static String unmet(MethodNode method, Member member) {
        for (Need need : member.needs()) {
            if (!need.test(method)) {
                return "." + member.name() + " no longer " + need.what();
            }
        }
        return "";
    }

    private static boolean anyMeets(ClassNode node, List<Need> needs) {
        for (MethodNode method : node.methods) {
            if (meetsAll(method, needs)) {
                return true;
            }
        }
        return false;
    }

    private static boolean meetsAll(MethodNode method, List<Need> needs) {
        for (Need need : needs) {
            if (!need.test(method)) {
                return false;
            }
        }
        return true;
    }

    private static String intruder(ClassNode node, Confined rule) {
        for (MethodNode method : node.methods) {
            if (!rule.allowed().contains(method.name) && rule.change().test(method)) {
                return method.name;
            }
        }
        return null;
    }
}
