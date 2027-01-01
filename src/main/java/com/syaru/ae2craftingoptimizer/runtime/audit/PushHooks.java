package com.syaru.ae2craftingoptimizer.runtime.audit;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;

/**
 * What other mods' mixins on a pattern provider's push leave of it for a batch to stand for.
 * <ul>
 *   <li>{@link #NONE}: nothing changes the push: a batch stands for every copy.</li>
 *   <li>{@link #EDGED}: hooks that act on a run of equal pushes at its ends only: the first copy (a machine set up for
 *       the pattern, a pattern the provider would not list) and the last (a card that completes the craft at its last
 *       push), or in blocking mode. A batch stands for the copies between a first and a last that go through the
 *       provider's own push, with every hook, and for none in blocking mode.</li>
 *   <li>{@link #KEPT}: hooks nobody read: every copy goes through the provider's own push.</li>
 * </ul>
 * Hooks are read off the mixin as applied, whatever the add-on's version: those that only wrap the pattern list's look-up
 * or the blocking check are {@code EDGED} from any mod, all others from the mods whose hooks were read.
 */
public final class PushHooks {
    public static final int NONE = 0;
    public static final int EDGED = 1;
    public static final int KEPT = 2;
    private static final Logger LOG = LogUtils.getLogger();
    private static final String PUSH = "pushPattern";
    /**
     * Pattern decoding and returned stacks (Lightning Tech). Its {@code sendStacksOut} only marks its own thread while the
     * send list goes out.
     */
    private static final Set<String> BESIDE = Set.of("com.moakiee.ae2lt.mixin.PatternProviderLogicMixin",
            "com.moakiee.ae2lt.mixin.PatternMigrationProviderBatchMixin");
    /**
     * Mods whose push hooks were read: ExtendedAE Plus (virtual crafting card, scaled patterns, advanced blocking), Modern
     * AE2 Additions (its P2P tunnels told of blocking mode), Programmed Circuit Card (the machine's circuit set at a push),
     * Expanded AE (AE2's push with more blocking modes, auto-complete card), NeoECOAE (the last push's target), AE2
     * Utility (redstone card: the outputs each push awaits, {@link #counts}), AE2 Machines (a provider in a factory cell
     * refuses while its factory holds work, which the first copy asks; one of a captured assembly finds its machines
     * elsewhere and is never batched, {@code runtime.bulk.FactoryProviders}).
     */
    private static final Set<String> READ = Set.of("com.extendedae_plus.mixin", "stone.mae2.mixins",
            "yuuki1293.pccard.mixins", "lu.kolja.expandedae", "cn.dancingsnow.neoecoae", "com.lhy.ae2utility",
            "com.syaru.ae2machines");
    private static final Set<String> SUCCESS = Set.of("onPushPatternSuccess");
    /**
     * AE2 Machines' hooks: the push and the busy question of a provider in the world of a factory cell, and the look-ups of
     * one it hosts itself ({@code runtime.bulk.FactoryProviders}).
     */
    private static final String FACTORIES = "com.syaru.ae2machines";
    private static final List<String> POINTS = List.of("Ljava/util/List;contains(", ";containsPatternInput(");

    private PushHooks() {
    }

    /**
     * When the foreign hooks on the methods {@code guarded} of the class named {@code className} do nothing outside blocking
     * mode ({@link Idle}); null where one of them may act on any push.
     */
    public static Idle idle(String className, Set<String> guarded) {
        List<HookGuards.Question> asked = new ObjectArrayList<>();
        boolean factories = false;
        for (AppliedMixins.Applied mixin : acting(className, guarded)) {
            boolean factory = FACTORIES.equals(FrontMixins.root(mixin.name()));
            List<HookGuards.Question> questions = factory ? List.of() : HookGuards.of(mixin.node(), guarded);
            if (questions == null) {
                LOG.info("ACO keeps the first and last copy apart in {}: {} acts on any push", className, mixin.name());
                return null;
            }
            factories |= factory;
            asked.addAll(questions);
        }
        return new Idle(asked.toArray(new HookGuards.Question[0]), factories);
    }

    /** The foreign mixins of the class that do more on the methods {@code guarded} than look. */
    private static List<AppliedMixins.Applied> acting(String className, Set<String> guarded) {
        List<AppliedMixins.Applied> acting = new ObjectArrayList<>();
        for (AppliedMixins.Applied mixin : ForeignMixins.serviceRunning() ? AppliedMixins.of(className) : acting) {
            boolean known = ForeignMixins.own(mixin.name()) || BESIDE.contains(mixin.name()) || mixin.accessorOnly();
            if (!known && MixinTouch.touches(mixin.node(), guarded) && !looksOnly(mixin.node(), guarded)) {
                acting.add(mixin);
            }
        }
        return acting;
    }

    /** Whether hooks on a provider's push do nothing now: asked again before each batch. */
    public static final class Idle {
        private final HookGuards.Question[] questions;
        private final boolean factories;

        private Idle(HookGuards.Question[] questions, boolean factories) {
            this.questions = questions;
            this.factories = factories;
        }

        /** Whether none acts on a push of {@code provider}, out of blocking mode, standing in dimension {@code namespace}. */
        public boolean now(Object provider, String namespace) {
            for (HookGuards.Question question : questions) {
                if (!question.no(provider)) {
                    return false;
                }
            }
            return !(factories && "ae2machines".equals(namespace));
        }
    }
    /** What the foreign mixins on the class named {@code className} leave of its methods {@code guarded}, scanned now. */
    public static int of(String className, Set<String> guarded) {
        int worst = NONE;
        if (ForeignMixins.serviceRunning()) {
            for (AppliedMixins.Applied mixin : AppliedMixins.of(className)) {
                worst = Math.max(worst, of(className, mixin, guarded));
            }
        }
        return worst;
    }

    /**
     * Whether a foreign mixin hooks what AE2 runs after each push on the class named {@code className}: a batch then runs it
     * once per copy.
     */
    public static boolean counts(String className) {
        if (ForeignMixins.serviceRunning()) {
            for (AppliedMixins.Applied mixin : AppliedMixins.of(className)) {
                if (!ForeignMixins.own(mixin.name()) && MixinTouch.touches(mixin.node(), SUCCESS)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static int of(String className, AppliedMixins.Applied mixin, Set<String> guarded) {
        String name = mixin.name();
        if (ForeignMixins.own(name) || BESIDE.contains(name) || mixin.accessorOnly()
                || !MixinTouch.touches(mixin.node(), guarded)) {
            return NONE;
        }
        boolean edged = READ.contains(FrontMixins.root(name)) || looksOnly(mixin.node(), guarded);
        LOG.info("ACO pushes {} into {} because of foreign mixin {}",
                edged ? "the first and last copy of each batch one by one" : "copy by copy", className, name);
        return edged ? EDGED : KEPT;
    }

    /** Whether all the mixin changes of {@code guarded} is what {@code pushPattern} makes of {@link #POINTS}. */
    static boolean looksOnly(ClassNode mixin, Set<String> guarded) {
        for (MethodNode method : mixin.methods) {
            if (!looks(method.visibleAnnotations, guarded) || !looks(method.invisibleAnnotations, guarded)
                    || guarded.contains(method.name) && MixinTouch.merged(method)) {
                return false;
            }
        }
        return !MixinTouch.softens(mixin);
    }

    private static boolean looks(List<AnnotationNode> annotations, Set<String> guarded) {
        for (int i = 0; annotations != null && i < annotations.size(); i++) {
            AnnotationNode annotation = annotations.get(i);
            if (MixinTouch.injects(annotation, guarded)
                    && !(List.of(PUSH).equals(MixinTargets.methods(annotation)) && MixinTargets.at(annotation, POINTS))) {
                return false;
            }
        }
        return true;
    }
}
