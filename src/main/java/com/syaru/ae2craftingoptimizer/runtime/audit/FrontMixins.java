package com.syaru.ae2craftingoptimizer.runtime.audit;

import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.slf4j.Logger;

/**
 * What other mods' mixins on a CPU logic mean for running its standard crafts on the v3 engine. Such a job starts
 * through the logic's own {@code trySubmitJob} and ends through its own {@code finishJob}, and the logic keeps an AE2
 * job that shows it meanwhile ({@code ShownJob}), wherever another mod looks at the logic at all ({@link #watched}): so
 * a mixin that hooks the submit, the end, the saved state or the getters acts on it as on AE2's own, whatever mod and
 * version it is of. Only three things keep a logic's crafts on it ({@link #vetoed}), as no v3 job goes through them:
 * <ul>
 *   <li>a change inside {@code insert} or {@code postChange} (an injection at their ends still runs);</li>
 *   <li>an overwrite of any method but the push loop, or a hook that cannot be read;</li>
 *   <li>a change of how AE2 takes a pattern's inputs ({@code CraftingCpuHelper.extractPatternInputs}).</li>
 * </ul>
 * An unknown mod that drives the push loop itself keeps the crafts its own providers serve ({@link #loopOwners}). The answers are
 * concurrent maps read by any thread; a lookup allocates nothing.
 */
public final class FrontMixins {
    private static final Logger LOG = LogUtils.getLogger();
    private static final Set<String> LOOP = Set.of("executeCrafting", "tickCraftingLogic");
    private static final Set<String> ARRIVAL = Set.of("insert", "postChange");
    private static final String HELPER = "appeng.crafting.execution.CraftingCpuHelper";
    private static final Set<String> INPUTS = Set.of("extractPatternInputs", "getValidItemTemplates", "extractTemplates",
            "reinjectPatternInputs");
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";
    private static final String OVERWRITE = "Lorg/spongepowered/asm/mixin/Overwrite;";
    /** The leading parts of a class name that name a mod: {@code com.mod_author.mod}. */
    private static final int ROOT_PARTS = 3;
    /**
     * Mixins whose hooks act only while their mod's own job runs on the logic and pass every other call
     * through: Advanced Quantum Engineering's exact jobs (submitted with a plan of no patterns, which the
     * v3 engine leaves to the logic) and AE2 Utility's for what a provider with an NBT tear card gives back, which ACO
     * matches itself ({@code compat.extendedae.TearCards}).
     */
    private static final Set<String> OWN_JOBS_ONLY = Set.of(
            "com.syaru.advancedquantumengineering.mixin.AdvCraftingExactLogicMixin", ForeignMixins.TEAR_LOGIC);
    private static final ConcurrentHashMap<String, Verdict> CACHE = new ConcurrentHashMap<>();
    private static final Verdict UNSEEN = new Verdict(false, false, Set.of());

    private FrontMixins() {
    }

    /** What the foreign mixins of one logic class mean. */
    private record Verdict(boolean vetoed, boolean watched, Set<String> loopOwners) {
    }

    /** Whether the CPU logic class {@code type} must keep its standard crafts. */
    public static boolean vetoed(Class<?> type) {
        return verdict(type).vetoed();
    }

    /** Whether another mod's mixin, an accessor included, looks at the logic class {@code type}, its job or its tasks. */
    public static boolean watched(Class<?> type) {
        return verdict(type).watched();
    }

    /** The mods, by the root of their class names, that hook the logic's push loop; mostly none. */
    public static Set<String> loopOwners(Class<?> type) {
        return verdict(type).loopOwners();
    }

    /** The root a mod's class names share ({@link #loopOwners}). */
    public static String root(String className) {
        int end = -1;
        for (int part = 0; part < ROOT_PARTS; part++) {
            int next = className.indexOf('.', end + 1);
            if (next < 0) {
                return className;
            }
            end = next;
        }
        return className.substring(0, end);
    }

    /**
     * A class not answered yet is scanned outside the map's locks, and the first answer stored wins (two threads at once
     * reach the same answer).
     */
    private static Verdict verdict(Class<?> type) {
        if (!ForeignMixins.serviceRunning()) {
            return UNSEEN;
        }
        String name = type.getName();
        Verdict known = CACHE.get(name);
        if (known != null) {
            return known;
        }
        Verdict found = scan(name, type.getPackageName() + ".ExecutingCraftingJob");
        Verdict first = CACHE.putIfAbsent(name, found);
        return first != null ? first : found;
    }

    private static Verdict scan(String logic, String job) {
        boolean veto = ForeignMixins.methodsVetoed(HELPER, INPUTS);
        ObjectOpenHashSet<String> owners = new ObjectOpenHashSet<>();
        boolean watched = foreign(job) | foreign(job + "$TaskProgress") | foreign(logic);
        for (AppliedMixins.Applied mixin : AppliedMixins.of(logic)) {
            if (compatible(mixin)) {
                own(mixin, owners);
            } else {
                LOG.info("ACO keeps standard crafts of {} on its own logic because of mixin {}", logic,
                        mixin.name());
                veto = true;
            }
        }
        return new Verdict(veto, watched, Set.copyOf(owners));
    }

    private static boolean foreign(String className) {
        for (AppliedMixins.Applied mixin : AppliedMixins.of(className)) {
            if (!ForeignMixins.own(mixin.name())) {
                return true;
            }
        }
        return false;
    }

    private static void own(AppliedMixins.Applied mixin, Set<String> owners) {
        if (!ForeignMixins.own(mixin.name()) && !mixin.accessorOnly()
                && MixinTouch.touches(mixin.node(), LOOP)) {
            owners.add(root(mixin.name()));
        }
    }

    private static boolean compatible(AppliedMixins.Applied mixin) {
        String name = mixin.name();
        return ForeignMixins.knownCpuMixin(name) || OWN_JOBS_ONLY.contains(name) || mixin.accessorOnly()
                || passes(mixin.node());
    }

    /** Whether every hook of the mixin runs for a v3 job too, or has nothing to do for one. */
    static boolean passes(ClassNode mixin) {
        for (MethodNode method : mixin.methods) {
            if (!passes(method, method.visibleAnnotations) || !passes(method, method.invisibleAnnotations)) {
                return false;
            }
        }
        return true;
    }

    private static boolean passes(MethodNode method, List<AnnotationNode> annotations) {
        for (int i = 0; annotations != null && i < annotations.size(); i++) {
            AnnotationNode annotation = annotations.get(i);
            if (OVERWRITE.equals(annotation.desc) && !LOOP.contains(method.name)
                    || PlanningVetoes.injector(annotation.desc) && !passes(annotation)) {
                return false;
            }
        }
        return true;
    }

    /** An injector passes into any method but the arrival ones, and into those as a callback only. */
    private static boolean passes(AnnotationNode injector) {
        List<String> targets = MixinTargets.methods(injector);
        for (String target : targets) {
            if (!MixinTouch.plain(target) || ARRIVAL.contains(target) && !INJECT.equals(injector.desc)) {
                return false;
            }
        }
        return !targets.isEmpty();
    }
}
