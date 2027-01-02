package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.syaru.ae2craftingoptimizer.big.BigPlan;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Whether a plan can run as a job runs it: a pool holding what the plan takes from the network, what emitters give
 * (as much as the job waits for) and (in a simulation) what it reports missing; crafts run in the plan's order (every key after the keys its crafts
 * take), each pattern as far as the pool lets it before the next, again until none moves, a craft running when every
 * slot finds its input in the pool (a slot takes the first key it accepts, in its order), each giving its outputs and
 * the containers its slots leave, except the order's own key, which goes to the requester as AE2's CPU sends its final
 * output (it never comes back to a slot); the
 * plan runs when every craft ran and the requester got the order. Batches run as many crafts at once as the pool affords
 * before any of them gives back, so a catalyst or a container that goes round needs its seed in the pool.
 */
final class PlanExecution {
    /** An emitter keeps emitting while the job waits for its key. */
    private static final BigInteger EMITTER = BigInteger.TEN.pow(1_100);
    private final Map<AEKey, BigInteger> pool = new LinkedHashMap<>();
    private final Map<IPatternDetails, BigInteger> left = new LinkedHashMap<>();
    /**
     * How often a slot that wears a tool still takes each kind ({@link BigPlan.Items#slots}): its tools, and the other
     * items the plan gave it there, in templates; no other kind.
     */
    private final Map<IPatternDetails.IInput, Map<Object, BigInteger>> tools = new IdentityHashMap<>();
    /** What the crafts being fed take of them. */
    private final Map<IPatternDetails.IInput, Map<Object, BigInteger>> drawn = new IdentityHashMap<>();
    private final boolean holdOwn;
    private final AEKey order;
    private final BigInteger ordered;
    private BigInteger delivered = BigInteger.ZERO;

    private PlanExecution(BigPlan plan, boolean holdOwn) {
        this.holdOwn = holdOwn;
        this.order = plan.what();
        this.ordered = plan.amount();
        BigPlan.Items items = plan.items();
        for (var counter : List.of(items.used(), items.missing())) {
            for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : counter.entries()) {
                pool.merge(entry.getKey(), entry.getValue(), BigInteger::add);
            }
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : items.emitted().entries()) {
            pool.merge(entry.getKey(), EMITTER, BigInteger::add);
        }
        left.putAll(items.crafts());
        items.slots().forEach((pattern, slots) -> {
            for (int slot = 0; slot < slots.length; slot++) {
                wears(pattern.getInputs()[slot], slots[slot].entries());
            }
        });
    }

    /**
     * Where the plan has slot {@code input} wear a tool, of each kind it takes only what the plan gave it: how often, of its
     * tools (below zero), and the templates of the items the plan gave it, of anything else it took there.
     */
    private void wears(IPatternDetails.IInput input, Iterable<Object2ObjectMap.Entry<AEKey, BigInteger>> takes) {
        boolean tool = false;
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : takes) {
            tool |= entry.getValue().signum() < 0;
        }
        if (!tool) {
            return;
        }
        for (Object2ObjectMap.Entry<AEKey, BigInteger> entry : takes) {
            BigInteger amount = entry.getValue();
            BigInteger times = amount.signum() < 0 ? amount.negate() : amount.divide(template(input, entry.getKey()));
            tools.computeIfAbsent(input, ignored -> new HashMap<>()).merge(entry.getKey().getPrimaryKey(), times,
                    BigInteger::add);
        }
    }

    /** What one template of slot {@code input} holds of {@code key}'s kind. */
    private static BigInteger template(IPatternDetails.IInput input, AEKey key) {
        for (GenericStack stack : input.getPossibleInputs()) {
            if (stack.what().getPrimaryKey().equals(key.getPrimaryKey())) {
                return BigInteger.valueOf(stack.amount());
            }
        }
        return BigInteger.ONE;
    }

    /** Null when {@code plan} runs and leaves {@code amount} of {@code what}; else why not. */
    static String check(BigPlan plan, AEKey what, BigInteger amount) {
        String first = check(plan, what, amount, true);
        return first == null ? null : check(plan, what, amount, false);
    }

    /**
     * One run. Where a slot has a choice the plan does not say which key it meant, so a run that holds back keys a
     * slot's own craft makes ({@code holdOwn}) and one that does not are both tried: the plan runs if either does.
     */
    private static String check(BigPlan plan, AEKey what, BigInteger amount, boolean holdOwn) {
        PlanExecution run = new PlanExecution(plan, holdOwn);
        String stuck = run.run();
        if (stuck != null) {
            return stuck;
        }
        BigInteger made = run.delivered.add(run.pool.getOrDefault(what, BigInteger.ZERO));
        return made.compareTo(amount) >= 0 ? null : "the jobs leave " + made + " of " + amount + " ordered";
    }

    private String run() {
        boolean progress = true;
        while (progress && !left.isEmpty()) {
            progress = pass(!holdOwn) || pass(true);
        }
        return left.isEmpty() ? null : "crafts that never find their inputs: " + left + " pool " + pool;
    }

    /**
     * Every pattern in turn, as far as it goes; a slot with a choice takes what its own craft makes only when
     * {@code own} (a pass that does so runs only once no other moves).
     */
    private boolean pass(boolean own) {
        boolean progress = false;
        for (IPatternDetails pattern : new ArrayList<>(left.keySet())) {
            while (left.containsKey(pattern) && batch(pattern, own)) {
                progress = true;
            }
        }
        return progress;
    }

    private boolean batch(IPatternDetails pattern, boolean own) {
        BigInteger crafts = left.get(pattern).min(affordable(pattern));
        Map<AEKey, BigInteger> taken = crafts.signum() > 0 ? allocate(pattern, crafts, own) : null;
        if (taken == null && crafts.compareTo(BigInteger.ONE) > 0) {
            crafts = BigInteger.ONE;
            taken = allocate(pattern, crafts, own);
        }
        if (taken == null) {
            return false;
        }
        drawn.forEach((input, kinds) -> kinds.forEach((kind, times) -> tools.get(input).merge(kind, times.negate(), BigInteger::add)));
        Map<AEKey, BigInteger> containers = new LinkedHashMap<>();
        for (Map.Entry<AEKey, BigInteger> entry : taken.entrySet()) {
            pool.merge(entry.getKey(), entry.getValue().negate(), BigInteger::add);
        }
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            returned(input, taken, containers);
        }
        containers.forEach(this::give);
        for (GenericStack output : pattern.getOutputs()) {
            give(output.what(), BigInteger.valueOf(output.amount()).multiply(crafts));
        }
        BigInteger rest = left.get(pattern).subtract(crafts);
        if (rest.signum() == 0) {
            left.remove(pattern);
        } else {
            left.put(pattern, rest);
        }
        return true;
    }

    /** A craft's product: the order's key to the requester, any other key to the pool. */
    private void give(AEKey key, BigInteger amount) {
        if (key.equals(order)) {
            delivered = delivered.add(amount);
        } else {
            pool.merge(key, amount, BigInteger::add);
        }
    }

    /**
     * What {@code crafts} crafts take from the pool, slots that accept one key in the pool first, or null when the pool
     * does not hold it.
     */
    private Map<AEKey, BigInteger> allocate(IPatternDetails pattern, BigInteger crafts, boolean own) {
        Map<AEKey, BigInteger> taken = new LinkedHashMap<>();
        drawn.clear();
        for (int pass = 0; pass < 2; pass++) {
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                boolean single = options(input) <= 1;
                boolean strict = crafts.compareTo(BigInteger.ONE) > 0;
                if (single == (pass == 0) && !take(input, crafts.multiply(BigInteger.valueOf(input.getMultiplier())),
                        taken, strict, own ? null : pattern)) {
                    return null;
                }
            }
        }
        return taken;
    }

    /**
     * What the pool holds of {@code key} beyond what the order and the crafts still left need of it in slots that take
     * it alone: a
     * slot with a choice takes the key it leaves the least short (the plan meant its substitutes for what the primary
     * input would not cover).
     */
    private BigInteger slack(AEKey key) {
        BigInteger need = key.equals(order) ? ordered : BigInteger.ZERO;
        for (Map.Entry<IPatternDetails, BigInteger> craft : left.entrySet()) {
            for (IPatternDetails.IInput input : craft.getKey().getInputs()) {
                GenericStack[] possible = input.getPossibleInputs();
                if (possible.length == 1 && possible[0].what().equals(key)) {
                    need = need.add(craft.getValue().multiply(BigInteger.valueOf(input.getMultiplier()
                            * possible[0].amount())));
                }
            }
        }
        return pool.getOrDefault(key, BigInteger.ZERO).subtract(need);
    }

    private int options(IPatternDetails.IInput input) {
        int count = 0;
        for (GenericStack stack : input.getPossibleInputs()) {
            count += accepted(input, stack).size();
        }
        return count;
    }

    /** The containers the slot's keys taken leave. */
    private void returned(IPatternDetails.IInput input, Map<AEKey, BigInteger> taken,
            Map<AEKey, BigInteger> containers) {
        for (Map.Entry<AEKey, BigInteger> entry : taken.entrySet()) {
            for (GenericStack stack : input.getPossibleInputs()) {
                boolean one = entry.getKey().getPrimaryKey().equals(stack.what().getPrimaryKey());
                AEKey container = one && input.isValid(entry.getKey(), null) ? input.getRemainingKey(entry.getKey()) : null;
                if (container != null) {
                    containers.merge(container, entry.getValue().divide(BigInteger.valueOf(stack.amount())), BigInteger::add);
                    break;
                }
            }
        }
    }

    /** How many crafts the pool affords at once (one when a slot would take two keys). */
    private BigInteger affordable(IPatternDetails pattern) {
        BigInteger most = null;
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            BigInteger units = BigInteger.valueOf(input.getMultiplier());
            BigInteger slot = templates(input).divide(units);
            most = most == null ? slot : most.min(slot);
        }
        return most == null ? BigInteger.ONE : most;
    }

    /** Whole templates of the slot in the pool, over every key it accepts. */
    private BigInteger templates(IPatternDetails.IInput input) {
        BigInteger total = BigInteger.ZERO;
        for (GenericStack stack : input.getPossibleInputs()) {
            for (AEKey key : accepted(input, stack)) {
                total = total.add(pool.getOrDefault(key, BigInteger.ZERO).divide(BigInteger.valueOf(stack.amount())));
            }
        }
        return total;
    }

    /** The pool's keys the slot accepts for {@code stack}: the stack's own key first, then its family. */
    private List<AEKey> accepted(IPatternDetails.IInput input, GenericStack stack) {
        List<AEKey> keys = new ArrayList<>();
        if (pool.containsKey(stack.what()) && input.isValid(stack.what(), null)) {
            keys.add(stack.what());
        }
        for (AEKey key : pool.keySet()) {
            boolean family = key.getPrimaryKey().equals(stack.what().getPrimaryKey());
            if (family && input.isValid(key, null) && !keys.contains(key)) {
                keys.add(key);
            }
        }
        return keys;
    }

    /**
     * Takes {@code units} templates of the slot into {@code taken}, beyond what it already holds; false if short. A slot
     * with a choice first takes each key up to its slack (in its order, the primary input first), then (in a single craft, never in a
     * batch, whose later crafts would use what earlier ones give back) the rest from any.
     */
    private boolean take(IPatternDetails.IInput input, BigInteger units, Map<AEKey, BigInteger> taken,
            boolean strict, IPatternDetails pattern) {
        BigInteger open = units;
        List<GenericStack> stacks = new ArrayList<>(List.of(input.getPossibleInputs()));
        boolean choice = options(input) > 1;
        IPatternDetails holder = pattern != null && othersThan(input, pattern) ? pattern : null;
        int phases = choice && strict ? 1 : 2;
        for (int phase = choice ? 0 : 1; phase < phases && open.signum() > 0; phase++) {
            for (GenericStack stack : stacks) {
                for (AEKey key : accepted(input, stack)) {
                    boolean own = choice && holder != null && makes(holder, key);
                    BigInteger most = own ? BigInteger.ZERO : open.min(uses(input, key, open));
                    BigInteger got = takeKey(key, stack.amount(), most, taken, phase == 0);
                    open = open.subtract(got);
                    if (tools.containsKey(input)) {
                        drawn.computeIfAbsent(input, ignored -> new HashMap<>()).merge(key.getPrimaryKey(), got, BigInteger::add);
                    }
                }
            }
        }
        return open.signum() == 0;
    }

    /** How often the slot still takes {@code key}: {@code any} where it is no tool it leaves worn. */
    private BigInteger uses(IPatternDetails.IInput input, AEKey key, BigInteger any) {
        Map<Object, BigInteger> kinds = tools.get(input);
        BigInteger now = drawn.getOrDefault(input, Map.of()).getOrDefault(key.getPrimaryKey(), BigInteger.ZERO);
        return kinds == null ? any : kinds.getOrDefault(key.getPrimaryKey(), BigInteger.ZERO).subtract(now);
    }

    /** Whether the slot accepts a key in the pool that {@code pattern} does not make. */
    private boolean othersThan(IPatternDetails.IInput input, IPatternDetails pattern) {
        for (GenericStack stack : input.getPossibleInputs()) {
            for (AEKey key : accepted(input, stack)) {
                if (!makes(pattern, key)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Whether {@code pattern} makes {@code key} (a slot with a choice never takes what its own craft makes). */
    private static boolean makes(IPatternDetails pattern, AEKey key) {
        for (GenericStack output : pattern.getOutputs()) {
            if (output.what().equals(key)) {
                return true;
            }
        }
        return false;
    }

    private BigInteger takeKey(AEKey key, long template, BigInteger open, Map<AEKey, BigInteger> taken,
            boolean withinSlack) {
        BigInteger each = BigInteger.valueOf(template);
        BigInteger free = pool.get(key).subtract(taken.getOrDefault(key, BigInteger.ZERO));
        if (withinSlack) {
            free = free.min(slack(key).max(BigInteger.ZERO));
        }
        BigInteger whole = free.divide(each).min(open);
        if (whole.signum() > 0) {
            taken.merge(key, whole.multiply(each), BigInteger::add);
            return whole;
        }
        return BigInteger.ZERO;
    }
}
