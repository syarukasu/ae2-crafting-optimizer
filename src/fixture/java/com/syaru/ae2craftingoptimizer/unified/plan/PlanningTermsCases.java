package com.syaru.ae2craftingoptimizer.unified.plan;

import static com.syaru.ae2craftingoptimizer.runtime.FixtureSupport.check;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingService;
import com.google.common.collect.ImmutableSet;
import com.moakiee.thunderbolt.api.crafting.ICraftingPlanningService;
import com.moakiee.thunderbolt.api.crafting.PlanningChoice;
import com.moakiee.thunderbolt.core.crafting.plan.LoopCraftingPlan;
import com.syaru.ae2craftingoptimizer.compat.ae2mrp.CompositePatterns;
import com.syaru.ae2craftingoptimizer.runtime.audit.PlanningGate;
import com.syaru.ae2craftingoptimizer.runtime.audit.PlanningTerm;
import com.syaru.ae2craftingoptimizer.v3.api.v5.AcoPlannerPolicySpi;
import com.syaru.ae2mrp.pattern.CompositeServiceAccess;
import java.lang.reflect.Proxy;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;

/**
 * What each network answers to what other mods' mixins ask of it ({@link PlanningTerms}): Thunderbolt's choice of AE2's
 * calculation alone, no composite pattern, both where both are asked; a network that does not answer is AE2's.
 */
public final class PlanningTermsCases {
    private static final PlanningChoice ENGINE =
            new PlanningChoice(PlanningChoice.Kind.ENGINE, ResourceLocation.tryParse("thunderbolt:v2"));

    private PlanningTermsCases() {
    }

    public static void run() {
        thunderbolt();
        composites();
        policies();
        together();
        finished();
        System.out.println("  orders are ACO's only on networks where every term holds, asked at every order");
    }

    private static void thunderbolt() {
        PlanningGate gate = gate(PlanningTerm.THUNDERBOLT_STANDARD);
        check(PlanningTerms.allow(gate, chosen(List.of(PlanningChoice.VANILLA))), "AE2's calculation alone: ACO plans");
        check(!PlanningTerms.allow(gate, chosen(List.of(ENGINE, PlanningChoice.VANILLA))), "an engine first: not ACO's");
        check(!PlanningTerms.allow(gate, chosen(List.of(ENGINE))), "an engine alone: not ACO's");
        check(!PlanningTerms.allow(gate, chosen(List.of(PlanningChoice.VANILLA, ENGINE))), "an engine after: not ACO's");
        check(!PlanningTerms.allow(gate, chosen(List.of())), "nothing chosen: not ACO's");
        check(!PlanningTerms.allow(gate, chosen(null)), "no answer: not ACO's");
        check(!PlanningTerms.allow(gate, grid(() -> null, null)), "no planning service: not ACO's");
        check(!PlanningTerms.allow(gate, grid(() -> {
            throw new IllegalArgumentException("Service is not registered");
        }, null)), "an unregistered service: not ACO's");
        check(!PlanningTerms.allow(gate, grid(() -> {
            throw new NoClassDefFoundError("another Thunderbolt");
        }, null)), "another shape of Thunderbolt: not ACO's");
        List<PlanningChoice>[] now = lists(List.of(PlanningChoice.VANILLA));
        IGrid changing = grid(() -> service(() -> now[0]), null);
        check(PlanningTerms.allow(gate, changing), "before a player chooses an engine");
        now[0] = List.of(ENGINE, PlanningChoice.VANILLA);
        check(!PlanningTerms.allow(gate, changing), "the next order after the choice is not ACO's");
    }

    private static void composites() {
        PlanningGate gate = gate(PlanningTerm.NO_COMPOSITES);
        check(PlanningTerms.allow(gate, grid(() -> null, crafting(() -> false))), "no composite pattern: ACO plans");
        check(!PlanningTerms.allow(gate, grid(() -> null, crafting(() -> true))), "a composite pattern: not ACO's");
        check(!PlanningTerms.allow(gate, grid(() -> null, proxy(ICraftingService.class))), "a service that does not say");
        check(!PlanningTerms.allow(gate, grid(() -> null, null)), "no crafting service");
        check(!PlanningTerms.allow(gate, grid(() -> null, crafting(() -> {
            throw new NoSuchMethodError("another ae2mrp");
        }))), "another shape of ae2mrp: not ACO's");
    }

    /** AE2 Patterns' policy leaves ACO the orders the mod hands on; another mod's says nothing of composite patterns. */
    private static void policies() {
        IGrid composite = grid(() -> null, crafting(() -> true));
        check(CompositePatterns.heeded(composite, List.of(policy("ae2mrp:composite_policy"))), "its policy is there: ACO plans");
        check(!CompositePatterns.heeded(composite, List.of(policy("other:policy"))), "another mod's policy: not ACO's");
        check(!CompositePatterns.heeded(composite, List.of()), "no policy: not ACO's");
        check(CompositePatterns.heeded(grid(() -> null, crafting(() -> false)), List.of()), "no composite, no policy: ACO plans");
    }

    private static AcoPlannerPolicySpi policy(String id) {
        return (AcoPlannerPolicySpi) Proxy.newProxyInstance(PlanningTermsCases.class.getClassLoader(),
                new Class<?>[] {AcoPlannerPolicySpi.class}, (self, method, args) -> {
                    check("id".equals(method.getName()), "only its id is asked");
                    return id;
                });
    }

    private static void together() {
        PlanningGate gate = gate(PlanningTerm.THUNDERBOLT_STANDARD, PlanningTerm.NO_COMPOSITES);
        for (boolean standard : new boolean[] {true, false}) {
            for (boolean composite : new boolean[] {true, false}) {
                IGrid grid = grid(() -> service(() -> standard ? List.of(PlanningChoice.VANILLA)
                        : List.of(ENGINE, PlanningChoice.VANILLA)), crafting(() -> composite));
                check(PlanningTerms.allow(gate, grid) == (standard && !composite),
                        "AE2's calculation chosen " + standard + ", composite pattern " + composite);
            }
        }
        IGrid silent = grid(() -> {
            throw new AssertionError("nothing is asked");
        }, null);
        check(PlanningTerms.allow(gate(), silent), "no term: the network is not asked");
        check(!PlanningTerms.allow(new PlanningGate(true, Set.of()), silent), "vetoed: neither is it");
        IGrid cpus = grid(() -> null, crafting(() -> false));
        check(PlanningTerms.allow(gate(PlanningTerm.KNOWN_CPUS), cpus), "Thunderbolt 1 without a CPU of its own");
    }

    /** ACO's plans end as Thunderbolt lets AE2's end, where its mixin is there, and only there. */
    private static void finished() {
        ICraftingPlan plan = proxy(ICraftingPlan.class);
        ICraftingPlan wrapped = proxy(ICraftingPlan.class);
        LoopCraftingPlan.wrap = made -> made == plan ? wrapped : made;
        check(PlanningTerms.finished(gate(PlanningTerm.THUNDERBOLT_STANDARD), plan) == wrapped, "Thunderbolt ends the plan");
        check(PlanningTerms.finished(gate(PlanningTerm.NO_COMPOSITES), plan) == plan, "without Thunderbolt it stays");
        LoopCraftingPlan.wrap = made -> made;
    }

    private static PlanningGate gate(PlanningTerm... terms) {
        EnumSet<PlanningTerm> asked = EnumSet.noneOf(PlanningTerm.class);
        asked.addAll(List.of(terms));
        return new PlanningGate(false, asked);
    }

    private static IGrid chosen(List<PlanningChoice> choices) {
        return grid(() -> service(() -> choices), null);
    }

    private static ICraftingPlanningService service(Supplier<List<PlanningChoice>> choices) {
        return choices::get;
    }

    private static IGrid grid(Supplier<ICraftingPlanningService> planning, ICraftingService crafting) {
        return (IGrid) Proxy.newProxyInstance(IGrid.class.getClassLoader(), new Class<?>[] {IGrid.class},
                (self, method, args) -> switch (method.getName()) {
                    case "getService" -> planning.get();
                    case "getCraftingService" -> crafting;
                    default -> throw new AssertionError("unexpected grid call " + method.getName());
                });
    }

    private static ICraftingService crafting(Supplier<Boolean> composites) {
        return (ICraftingService) Proxy.newProxyInstance(PlanningTermsCases.class.getClassLoader(),
                new Class<?>[] {ICraftingService.class, CompositeServiceAccess.class},
                (self, method, args) -> switch (method.getName()) {
                    case "ae2mrp$hasControls" -> composites.get();
                    case "getCpus" -> ImmutableSet.of();
                    default -> throw new AssertionError("unexpected crafting service call " + method.getName());
                });
    }

    private static <T> T proxy(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(PlanningTermsCases.class.getClassLoader(), new Class<?>[] {type},
                (self, method, args) -> {
                    throw new AssertionError("unexpected call " + method.getName());
                }));
    }

    @SafeVarargs
    private static List<PlanningChoice>[] lists(List<PlanningChoice>... lists) {
        return lists;
    }
}
