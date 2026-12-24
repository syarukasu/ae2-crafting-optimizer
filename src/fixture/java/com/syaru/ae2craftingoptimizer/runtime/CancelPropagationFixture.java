package com.syaru.ae2craftingoptimizer.runtime;

import com.syaru.ae2craftingoptimizer.unified.front.ClusterJobs;
import com.syaru.ae2craftingoptimizer.unified.front.Fronts;
import com.syaru.ae2craftingoptimizer.unified.front.StandardFront;
import com.syaru.ae2craftingoptimizer.unified.front.UnifiedJobs;
import com.syaru.ae2craftingoptimizer.unified.front.FrontProbe;
import com.syaru.ae2craftingoptimizer.unified.submit.UnifiedSubmit;
import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.CraftingLink;
import appeng.crafting.execution.CraftingCpuHelper;
import com.syaru.ae2craftingoptimizer.v3.job.UnifiedJob;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * A standard craft fronted by a quantum computer's sub-CPU logic is cancelled the ways Advanced AE cancels
 * it, each as the mixins see it:
 * <ul>
 *   <li>the crafting status screen ({@code AdvCraftingCPU.cancelJob}): the logic's {@code cancel}
 *       ({@link Fronts#cancel}), then the cluster's {@code cancelJob} with the sub-CPU's own id (no v3 job of
 *       that id), whose {@code killCpu} calls the logic's {@code cancel} again;</li>
 *   <li>the cluster's {@code cancelJob} with the v3 job's id, then the logic's {@code cancel} from
 *       {@code killCpu};</li>
 *   <li>the cluster's {@code cancelJobs}, then each sub-CPU's {@code cancel}.</li>
 * </ul>
 * Each way the job ends cancelled once: its held items return exactly once, its link is cancelled, its
 * logic shows nothing and is free (so Advanced AE retires the sub-CPU), its storage is free again, and the
 * other craft on the same quantum computer runs on to its end.
 */
public final class CancelPropagationFixture {
    private static final String INJECT = "Lorg/spongepowered/asm/mixin/injection/Inject;";

    private CancelPropagationFixture() {
    }

    public static void main(String[] args) {
        FixtureSupport.markBootstrapped();
        wiring();
        statusScreenCancel();
        clusterCancelThenLogic();
        cancelAllThenLogics();
        System.out.println("Cancel propagation fixture passed (sub-CPU cancel, cluster cancel by job id, cancel all; "
                + "each idempotent, items back once, fronts cleared, storage freed, the other craft unharmed)");
    }

    /**
     * The mixins wire these paths: the sub-CPU logic's {@code cancel} calls {@link Fronts#cancel} at HEAD
     * without cancelling Advanced AE's own body, and the cluster's {@code cancelJob} hook never cancels it.
     */
    private static void wiring() {
        String mixins = "com/syaru/ae2craftingoptimizer/mixin/";
        MethodNode logic = injector(mixins + "AdvCraftingCpuLogicCancelMixin", "cancel");
        check(logic != null && calls(logic, "com/syaru/ae2craftingoptimizer/unified/front/Fronts", "cancel")
                && !cancellable(logic), "the sub-CPU logic's cancel calls Fronts.cancel at HEAD and runs on");
        MethodNode cluster = injector(mixins + "AdvCraftingCpuClusterUnifiedMixin", "cancelJob");
        check(cluster != null && !cancellable(cluster) && !calls(cluster, "org/spongepowered/asm/mixin/injection/"
                + "callback/CallbackInfo", "cancel"), "the cluster's cancelJob hook lets Advanced AE's cleanup run");
    }

    /** The handler of {@code mixin} injected into {@code target}, or null. */
    private static MethodNode injector(String mixin, String target) {
        ClassNode node = new ClassNode();
        try (InputStream in = CancelPropagationFixture.class.getClassLoader().getResourceAsStream(mixin + ".class")) {
            check(in != null, "mixin class on the classpath: " + mixin);
            new ClassReader(in).accept(node, ClassReader.SKIP_FRAMES);
        } catch (IOException failure) {
            throw new AssertionError(mixin, failure);
        }
        for (MethodNode method : node.methods) {
            Object methods = value(method, "method");
            if (methods instanceof List<?> names && names.contains(target)) {
                return method;
            }
        }
        return null;
    }

    private static boolean cancellable(MethodNode method) {
        return Boolean.TRUE.equals(value(method, "cancellable"));
    }

    /** A value of the method's {@code @Inject} (kept in the class file, visible or not). */
    private static Object value(MethodNode method, String name) {
        Object found = value(method.visibleAnnotations, name);
        return found != null ? found : value(method.invisibleAnnotations, name);
    }

    private static Object value(List<AnnotationNode> annotations, String name) {
        for (AnnotationNode annotation : annotations == null ? List.<AnnotationNode>of() : annotations) {
            if (!INJECT.equals(annotation.desc)) {
                continue;
            }
            for (int i = 0; annotation.values != null && i + 1 < annotation.values.size(); i += 2) {
                if (name.equals(annotation.values.get(i))) {
                    return annotation.values.get(i + 1);
                }
            }
        }
        return null;
    }

    private static boolean calls(MethodNode method, String owner, String name) {
        for (AbstractInsnNode insn : method.instructions) {
            if (insn instanceof MethodInsnNode call && call.owner.equals(owner) && call.name.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** Status screen: logic cancel, cluster cancel by the sub-CPU's id, then killCpu's logic cancel. */
    private static void statusScreenCancel() {
        Pair pair = new Pair();
        BigInteger reserved = pair.reserved();
        Fronts.cancel(pair.logicB.logic);
        check(!UnifiedJobs.cancel(pair.world.cpu, UUID.randomUUID()), "the sub-CPU's own id names no v3 job");
        Fronts.cancel(pair.logicB.logic);
        pair.checkBCancelled("status screen", reserved);
        pair.checkARunsOn("status screen");
    }

    /** The cluster cancels the v3 job by its id; a repeat and the logic's cancel from killCpu do nothing. */
    private static void clusterCancelThenLogic() {
        Pair pair = new Pair();
        BigInteger reserved = pair.reserved();
        check(UnifiedJobs.cancel(pair.world.cpu, pair.jobB), "the cluster cancels the v3 job by its id");
        check(!UnifiedJobs.cancel(pair.world.cpu, pair.jobB), "a second cluster cancel finds nothing");
        Fronts.cancel(pair.logicB.logic);
        pair.checkBCancelled("cluster cancel", reserved);
        pair.checkARunsOn("cluster cancel");
    }

    /** The cluster cancels all its jobs; each sub-CPU's cancel then finds its front gone. */
    private static void cancelAllThenLogics() {
        Pair pair = new Pair();
        check(UnifiedJobs.cancel(pair.world.cpu), "cancel all cancels the v3 jobs");
        check(!UnifiedJobs.cancel(pair.world.cpu), "a second cancel all finds nothing");
        Fronts.cancel(pair.logicA.logic);
        Fronts.cancel(pair.logicB.logic);
        check(pair.logicA.front[0] == null && pair.logicB.front[0] == null, "both logics are free");
        check(pair.linkA.isCanceled() && pair.linkB.isCanceled(), "both links are cancelled");
        check(pair.world.slot.jobs().isEmpty() && pair.reserved().signum() == 0, "the CPU holds and reserves nothing");
        pair.world.stock.values().removeIf(value -> value.signum() == 0);
        check(pair.world.stock.equals(pair.initial), "every item back exactly once: " + pair.world.stock);
    }

    /** Two standard crafts of 10 top on one quantum computer, each fronted by its own sub-CPU logic. */
    private static final class Pair {
        final UnifiedJobFixture.World world = new UnifiedJobFixture.World(ClusterJobs.quantum());
        final Map<AEKey, BigInteger> initial = new HashMap<>(world.stock);
        final StandardFrontFixture.Logic logicA = new StandardFrontFixture.Logic(world.cpu);
        final StandardFrontFixture.Logic logicB = new StandardFrontFixture.Logic(world.cpu);
        final CraftingLink linkA = submit(logicA);
        final CraftingLink linkB = submit(logicB);
        final UUID jobB = linkB.getCraftingID();

        Pair() {
            check(world.slot.jobs().size() == 2, "two crafts on one quantum computer");
        }

        BigInteger reserved() {
            return world.slot.engine().accounting().reservedTotal();
        }

        private CraftingLink submit(StandardFrontFixture.Logic logic) {
            int before = world.slot.jobs().size();
            check(UnifiedSubmit.submit(world.grid, world.plan(world.top, 10), -1, 0).isAccepted(), "submitted");
            UnifiedJob job = world.slot.jobs().get(before);
            UUID jobId = job.meta().jobId();
            CraftingLink link = new CraftingLink(CraftingCpuHelper.generateLinkData(jobId, true, false),
                    (ICraftingCPU) world.cpu);
            StandardFront front = FrontProbe.front(logic.logic, link, new GenericStack(world.top, 10));
            FrontProbe.bind(world.cpu, front, jobId);
            logic.logic.aco$front(front);
            check(logic.output[0] != null && logic.output[0].amount() == 10, "the sub-CPU shows 10 top to make");
            return link;
        }

        /** B ended cancelled once (as AE2's {@code finishJob(false)}), its storage free, A still reserved. */
        void checkBCancelled(String path, BigInteger reservedBoth) {
            check(linkB.isCanceled() && !linkB.isDone(), path + ": B's link is cancelled");
            check(logicB.front[0] == null && logicB.output[0] == null, path + ": B's logic is free and shows nothing");
            check(logicB.changed[1] > 0, path + ": B's sub-CPU is marked changed for its save");
            check(world.slot.jobs().size() == 1 && !jobB.equals(world.slot.jobs().get(0).meta().jobId()),
                    path + ": only A is left");
            check(world.slot.engine().accounting().reservation(jobB) == null, path + ": B's reservation is gone");
            BigInteger left = reserved();
            check(left.signum() > 0 && left.compareTo(reservedBoth) < 0, path + ": B's storage is free, A's kept");
            check(logicA.front[0] != null && !linkA.isCanceled(), path + ": A is untouched");
        }

        /** A runs to its end; only A's items were used, B's came back exactly once. */
        void checkARunsOn(String path) {
            world.tickUntilIdle(500);
            check(!linkA.isCanceled() && logicA.front[0] == null && world.slot.jobs().isEmpty(),
                    path + ": A ran to its end uncancelled");
            check(world.stock(world.top).intValue() == 10, path + ": A delivered its 10 top");
            check(world.stock(world.leaf).intValue() == 940 && world.stock(world.subB).intValue() == 90,
                    path + ": B's items are back once, only A's used: " + world.stock);
            check(reserved().signum() == 0, path + ": the quantum computer reserves nothing");
        }
    }
}
