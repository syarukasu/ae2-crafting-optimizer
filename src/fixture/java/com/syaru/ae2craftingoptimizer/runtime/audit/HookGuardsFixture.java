package com.syaru.ae2craftingoptimizer.runtime.audit;

import com.syaru.ae2craftingoptimizer.runtime.FixtureSupport;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Which questions of a foreign hook on a provider's push stand for the hook ({@link HookGuards}): a getter asked of the
 * provider itself, of an interface it has. Every hook here is {@code if (!x.flagged()) return; act();}.
 * <ul>
 *   <li>Asked of {@code this}, cast, through variables or not, through an interface the mixin gives or the provider has: kept, and answered as the
 *       provider says.</li>
 *   <li>Asked of another object, or of one that is the provider on one way only: the hook acts. Kept, it would be asked of the
 *       provider before every push, which is not of that type.</li>
 *   <li>An interface the provider does not have, or a getter that does more than hand out a field: the hook acts.</li>
 * </ul>
 */
public final class HookGuardsFixture {
    private static final String MIXIN = "fixture/ForeignMixin";
    private static final String FLAGGED = Type.getInternalName(Flagged.class);
    private static final String MARKED = Type.getInternalName(Marked.class);
    private static final String CALLBACK = "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;";
    private static final Set<String> GUARDED = Set.of("pushPattern");

    private HookGuardsFixture() {
    }

    /** An interface the mixin gives the provider. */
    public interface Flagged {
        boolean flagged();
    }

    /** One the mixin does not name. */
    public interface Marked {
        boolean marked();
    }

    /** A provider with the mixin applied. */
    public static class Provider implements Flagged {
        private boolean on;

        @Override
        public boolean flagged() {
            return on;
        }
    }

    /** One that another mod gave {@link Marked}. */
    public static final class MarkedProvider extends Provider implements Marked {
        @Override
        public boolean marked() {
            return false;
        }
    }

    public static void main(String[] args) {
        ofThis();
        ofOthers();
        interfaces();
        getters();
        System.out.println("Hook guards fixture passed (a getter asked of this, cast or through variables, stands for the hook and is answered by the provider;"
                + " asked of another object, of either of two, through an interface the provider has not, or doing more than"
                + " hand out a field, the hook acts)");
    }

    private static void ofThis() {
        Consumer<MethodNode> plain = hook -> {
            hook.visitVarInsn(Opcodes.ALOAD, 0);
            ask(hook, FLAGGED, "flagged");
        };
        Consumer<MethodNode> cast = hook -> {
            hook.visitVarInsn(Opcodes.ALOAD, 0);
            hook.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Object");
            hook.visitTypeInsn(Opcodes.CHECKCAST, FLAGGED);
            hook.visitLabel(new Label()); // the call stands on a line of its own
            ask(hook, FLAGGED, "flagged");
        };
        for (Consumer<MethodNode> asked : List.of(plain, cast, HookGuardsFixture::throughVariables)) {
            List<HookGuards.Question> questions = questions(asked, Provider.class, true);
            FixtureSupport.check(questions != null && questions.size() == 1 && questions.get(0).ofProvider(),
                    "a getter asked of this is a question of the provider: " + questions);
            Provider provider = new Provider();
            FixtureSupport.check(questions.get(0).no(provider), "off, the hook does nothing");
            provider.on = true;
            FixtureSupport.check(!questions.get(0).no(provider), "on, it acts");
        }
    }

    /**
     * {@code if (!(this instanceof Flagged f)) return; if (!f.flagged()) ...}, as javac writes it: {@code this} goes through two
     * variables, the first of which holds something else later on.
     */
    private static void throughVariables(MethodNode hook) {
        Label other = new Label();
        Label call = new Label();
        hook.visitVarInsn(Opcodes.ALOAD, 0);
        hook.visitVarInsn(Opcodes.ASTORE, 4);
        hook.visitVarInsn(Opcodes.ALOAD, 4);
        hook.visitTypeInsn(Opcodes.INSTANCEOF, FLAGGED);
        hook.visitJumpInsn(Opcodes.IFEQ, other);
        hook.visitVarInsn(Opcodes.ALOAD, 4);
        hook.visitTypeInsn(Opcodes.CHECKCAST, FLAGGED);
        hook.visitVarInsn(Opcodes.ASTORE, 3);
        hook.visitJumpInsn(Opcodes.GOTO, call);
        hook.visitLabel(other);
        hook.visitInsn(Opcodes.RETURN);
        hook.visitLabel(call);
        hook.visitVarInsn(Opcodes.ALOAD, 1);
        hook.visitVarInsn(Opcodes.ASTORE, 4);
        hook.visitVarInsn(Opcodes.ALOAD, 3);
        ask(hook, FLAGGED, "flagged");
    }

    private static void ofOthers() {
        FixtureSupport.check(questions(hook -> {
            hook.visitVarInsn(Opcodes.ALOAD, 0);
            hook.visitVarInsn(Opcodes.ASTORE, 3);
            hook.visitVarInsn(Opcodes.ALOAD, 1);
            hook.visitVarInsn(Opcodes.ASTORE, 3);
            hook.visitVarInsn(Opcodes.ALOAD, 3);
            ask(hook, FLAGGED, "flagged");
        }, Provider.class, true) == null, "asked of a variable that held this before, it acts");
        FixtureSupport.check(questions(hook -> {
            hook.visitVarInsn(Opcodes.ALOAD, 1);
            hook.visitTypeInsn(Opcodes.CHECKCAST, FLAGGED);
            ask(hook, FLAGGED, "flagged");
        }, Provider.class, true) == null, "asked of an argument, the hook acts");
        FixtureSupport.check(questions(hook -> {
            hook.visitVarInsn(Opcodes.ALOAD, 0);
            hook.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "host", "L" + FLAGGED + ";");
            ask(hook, FLAGGED, "flagged");
        }, Provider.class, true) == null, "asked of what a field holds, it acts");
        FixtureSupport.check(questions(HookGuardsFixture::eitherOfTwo, Provider.class, true) == null,
                "asked of an argument on one way and of this on the other, it acts");
        FixtureSupport.check(questions(hook -> {
            hook.visitVarInsn(Opcodes.ALOAD, 1);
            hook.visitTypeInsn(Opcodes.CHECKCAST, MIXIN);
            hook.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "on", "Z");
        }, Provider.class, true) == null, "the flag of another provider tells nothing of this one");
    }

    /** {@code (argument != null ? argument : this).flagged()}: {@code this} is loaded right before the call, but not always. */
    private static void eitherOfTwo(MethodNode hook) {
        Label self = new Label();
        Label call = new Label();
        hook.visitVarInsn(Opcodes.ALOAD, 1);
        hook.visitJumpInsn(Opcodes.IFNULL, self);
        hook.visitVarInsn(Opcodes.ALOAD, 1);
        hook.visitTypeInsn(Opcodes.CHECKCAST, FLAGGED);
        hook.visitJumpInsn(Opcodes.GOTO, call);
        hook.visitLabel(self);
        hook.visitVarInsn(Opcodes.ALOAD, 0);
        hook.visitLabel(call);
        ask(hook, FLAGGED, "flagged");
    }

    private static void interfaces() {
        Consumer<MethodNode> marked = hook -> {
            hook.visitVarInsn(Opcodes.ALOAD, 0);
            hook.visitTypeInsn(Opcodes.CHECKCAST, MARKED);
            ask(hook, MARKED, "marked");
        };
        FixtureSupport.check(questions(marked, Provider.class, true) == null, "an interface the provider has not: the hook acts");
        List<HookGuards.Question> questions = questions(marked, MarkedProvider.class, true);
        FixtureSupport.check(questions != null && questions.size() == 1 && questions.get(0).no(new MarkedProvider()),
                "one another mod gave it is asked: " + questions);
    }

    private static void getters() {
        FixtureSupport.check(questions(hook -> {
            hook.visitVarInsn(Opcodes.ALOAD, 0);
            ask(hook, FLAGGED, "flagged");
        }, Provider.class, false) == null, "a getter that does more than hand out a field is no question");
    }

    private static void ask(MethodNode hook, String owner, String name) {
        hook.visitMethodInsn(Opcodes.INVOKEINTERFACE, owner, name, "()Z", true);
    }

    /** The questions of a hook that returns unless {@code asked} says yes, and acts then; null when it acts anyway. */
    private static List<HookGuards.Question> questions(Consumer<MethodNode> asked, Class<?> provider, boolean plainGetter) {
        ClassNode mixin = new ClassNode();
        mixin.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, MIXIN, null, "java/lang/Object", new String[] {FLAGGED});
        mixin.methods.add(getter(plainGetter));
        MethodNode hook = new MethodNode(Opcodes.ACC_PRIVATE, "hook", "(Ljava/lang/Object;" + CALLBACK + ")V", null, null);
        AnnotationVisitor inject = hook.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, "pushPattern");
        methods.visitEnd();
        inject.visitEnd();
        asked.accept(hook);
        Label act = new Label();
        hook.visitJumpInsn(Opcodes.IFNE, act);
        hook.visitInsn(Opcodes.RETURN);
        hook.visitLabel(act);
        hook.visitMethodInsn(Opcodes.INVOKESTATIC, "fixture/Other", "act", "()V", false);
        hook.visitInsn(Opcodes.RETURN);
        hook.visitMaxs(4, 6);
        mixin.methods.add(hook);
        return HookGuards.of(mixin, GUARDED, provider);
    }

    private static MethodNode getter(boolean plain) {
        MethodNode getter = new MethodNode(Opcodes.ACC_PUBLIC, "flagged", "()Z", null, null);
        if (!plain) {
            getter.visitMethodInsn(Opcodes.INVOKESTATIC, MIXIN, "counted", "()V", false);
        }
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, MIXIN, "on", "Z");
        getter.visitInsn(Opcodes.IRETURN);
        getter.visitMaxs(1, 1);
        return getter;
    }
}
