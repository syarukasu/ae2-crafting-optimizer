package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import java.util.List;
import net.minecraft.world.level.Level;

/**
 * What a calculation asks of its grid: the crafting service's patterns, emitters and fuzzy craftables, and the
 * patterns' {@code isValid} and {@code getRemainingKey}. The thread that made the world (the server thread, where the
 * stock is snapshot) puts each question to the service or the pattern itself. Any other thread, a planner thread,
 * only reads the answers the server thread gave ({@link PlanAnswers}), walked ahead for the calculation's key
 * ({@link PlanWalk}); a question with no answer yet ends the attempt ({@link Miss}), the server thread answers it
 * ({@link #answerMissed}) and the calculation runs again from the start ({@link BigCalculation#retry}). A planner
 * thread so never touches a pattern or the crafting service while the server thread may use them, as AE2's own
 * calculation never does.
 */
public final class PlanWorld {
    private static final int FACTS = 0;
    private static final int FAMILY = 1;
    private static final int VALID = 2;
    private static final int REMAINDER = 3;
    private static final int USES = 4;
    private final Grid grid;
    private final PlanAnswers answers;
    private final BigStock stock;
    private final Thread owner;
    private volatile Question missed;

    private record Question(int kind, IPatternDetails.IInput input, AEKey key) {
    }

    /** The crafting service and level asked, and the provider generation the answers belong to (-1 for none). */
    private record Grid(ICraftingService service, Level level, long generation) {
    }

    private PlanWorld(Grid grid, PlanAnswers answers, BigStock stock) {
        this.grid = grid;
        this.answers = answers;
        this.stock = stock;
        this.owner = Thread.currentThread();
    }

    /** The world of a calculation of {@code root} on {@code stock}, its questions walked ahead (server thread). */
    static PlanWorld of(ICraftingService service, Level level, BigStock stock, AEKey root) {
        Grid grid = new Grid(service, level, RecipeCache.generation(service));
        PlanWorld world = new PlanWorld(grid, PlanAnswers.of(service), stock);
        if (!world.answers.walked(root)) {
            PlanWalk.walk(world, root);
            world.answers.markWalked(root);
        }
        return world;
    }

    ICraftingService service() {
        return grid.service();
    }

    /** The provider generation the answers belong to, -1 for a service without one. */
    long generation() {
        return grid.generation();
    }

    /** {@code canEmitFor}. */
    boolean emits(AEKey key) {
        return facts(key).emits();
    }

    /** {@code getCraftingFor}, in the service's order. */
    List<IPatternDetails> patterns(AEKey key) {
        return facts(key).patterns();
    }

    /** {@code getFuzzyCraftable} with {@code input.isValid} as the filter: the first craftable the slot takes. */
    AEKey fuzzyCraftable(AEKey what, IPatternDetails.IInput input) {
        for (AEKey candidate : family(what)) {
            if (valid(input, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** {@code input.isValid(key, level)}. */
    boolean valid(IPatternDetails.IInput input, AEKey key) {
        Boolean known = answers.valid(input, key);
        if (known != null) {
            return known;
        }
        if (owns()) {
            return answers.askValid(grid.service(), input, key, grid.level());
        }
        throw miss(VALID, input, key);
    }

    /** {@code input.getRemainingKey(key)}. */
    AEKey remaining(IPatternDetails.IInput input, AEKey key) {
        Object known = answers.remainder(input, key);
        if (known != null) {
            return PlanAnswers.container(known);
        }
        if (owns()) {
            return answers.askRemainder(input, key);
        }
        throw miss(REMAINDER, input, key);
    }

    /** How many crafts {@code key} lasts in the slot: a tool that is left worn, and taken again; else one. */
    long uses(IPatternDetails.IInput input, AEKey key) {
        Long known = answers.uses(input, key);
        if (known != null) {
            return known;
        }
        if (owns()) {
            return askUses(input, key);
        }
        throw miss(USES, input, key);
    }

    private PlanAnswers.KeyFacts facts(AEKey key) {        PlanAnswers.KeyFacts known = answers.facts(key);
        if (known != null) {
            return known;
        }
        if (owns()) {
            return answers.askFacts(grid.service(), key);
        }
        throw miss(FACTS, null, key);
    }

    private List<AEKey> family(AEKey key) {
        List<AEKey> known = answers.family(key);
        if (known != null) {
            return known;
        }
        if (owns()) {
            return answers.askFamily(grid.service(), key);
        }
        throw miss(FAMILY, null, key);
    }

    private boolean owns() {
        return Thread.currentThread() == owner;
    }

    private Miss miss(int kind, IPatternDetails.IInput input, AEKey key) {
        missed = new Question(kind, input, key);
        return Miss.INSTANCE;
    }

    /** Whether the last attempt ended on a question not answered yet. */
    boolean missed() {
        return missed != null;
    }

    /**
     * Answers the question the last attempt ended on (server thread): a key with every question below it, a slot's
     * question with the same question for every key of that family the stock holds.
     */
    void answerMissed() {
        Question question = missed;
        missed = null;
        if (question == null) {
            return;
        }
        switch (question.kind()) {
            case FACTS -> PlanWalk.walk(this, question.key());
            case FAMILY -> answers.askFamily(grid.service(), question.key());
            case VALID -> askTemplates(question.input(), question.key());
            case USES -> askUses(question.input(), question.key());
            default -> answers.askRemainder(question.input(), question.key());
        }
    }

    PlanAnswers.KeyFacts askFacts(AEKey key) {
        return answers.askFacts(grid.service(), key);
    }

    List<AEKey> askFamily(AEKey key) {
        return answers.askFamily(grid.service(), key);
    }

    boolean askValid(IPatternDetails.IInput input, AEKey key) {
        return answers.askValid(grid.service(), input, key, grid.level());
    }

    AEKey askRemainder(IPatternDetails.IInput input, AEKey key) {
        return answers.askRemainder(input, key);
    }

    long askUses(IPatternDetails.IInput input, AEKey key) {
        return answers.askUses(grid.service(), input, key, grid.level());
    }

    /** The slot's questions about {@code what} and every key of its family the stock holds, as its templates. */
    void askTemplates(IPatternDetails.IInput input, AEKey what) {
        askTemplate(input, what);
        for (AEKey key : stock.family(what)) {
            if (askValid(input, key)) {
                askUses(input, key);
            }
        }
    }
    /** Whether the slot takes {@code key}, and if so the container it leaves of it. */
    void askTemplate(IPatternDetails.IInput input, AEKey key) {
        if (askValid(input, key)) {
            askRemainder(input, key);
        }
    }

    /**
     * A question a planner thread asked that the server thread has not answered yet ({@link PlanWorld}): the attempt
     * ends where it stands, the question is kept, and the calculation runs again once the server thread has answered it
     * ({@link BigCalculation#retry}). Never a failure of the plan, so no branch catches it.
     */
    static final class Miss extends RuntimeException {
        static final Miss INSTANCE = new Miss();
        private static final long serialVersionUID = 1L;

        private Miss() {
            super("planner question not answered on the server thread yet", null, false, false);
        }
    }
}
