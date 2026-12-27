package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.stacks.AEKey;
import com.syaru.ae2craftingoptimizer.api.ControlPatterns;
import com.syaru.ae2craftingoptimizer.api.KeyVariants;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.world.level.Level;

/**
 * The crafting service's and the patterns' answers of one provider generation ({@link RecipeCache#generation}), put to
 * them on the server thread only and read by the planner threads ({@link PlanWorld}). AE2 asks these questions only
 * while the server thread waits for its calculation: a pattern's {@code isValid} and {@code getRemainingKey} fill a
 * test frame the pattern shares and cache the answer in it, and the crafting service sorts a key's patterns on lookup
 * and changes its maps whenever a provider changes. Each answer is the one the pattern or the service gave, so a plan
 * read from them is the plan AE2's questions would make. Services are held weakly; a service without a generation
 * gets answers of its own for each calculation, and a generation's answers start over past {@link #MAX_ANSWERS}.
 */
final class PlanAnswers {
    private static final long MAX_ANSWERS = 500_000;
    private static final Object NONE = new Object();
    private static final Map<ICraftingService, Generation> CACHE = Collections.synchronizedMap(new WeakHashMap<>());
    private final ConcurrentHashMap<AEKey, KeyFacts> keys = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Object, List<AEKey>> families = new ConcurrentHashMap<>();
    private final Slots slots = new Slots();
    private final Set<AEKey> roots = ConcurrentHashMap.newKeySet();
    private final AtomicLong size = new AtomicLong();

    /**
     * What the crafting service says of a key: whether the network emits it, and its patterns in AE2's order, without
     * those a provider only advertises ({@link ControlPatterns}).
     */
    record KeyFacts(boolean emits, List<IPatternDetails> patterns) {
    }

    /** A question to one slot of a pattern about one key. */
    record SlotKey(IPatternDetails.IInput input, AEKey key) {
    }

    /** A tool and what one use leaves of it. */
    private record Worn(AEKey tool, AEKey left) {
    }

    /** The patterns' slots' answers. */
    private static final class Slots {
        private final ConcurrentHashMap<SlotKey, Boolean> valid = new ConcurrentHashMap<>();
        private final ConcurrentHashMap<SlotKey, Object> remainders = new ConcurrentHashMap<>();
        /** How many crafts a tool lasts, by the tool and what its first use leaves: the same in every slot. */
        private final ConcurrentHashMap<Worn, Long> uses = new ConcurrentHashMap<>();
        /** The pattern of each slot answered for so far, where a slot's answer depends on it (server thread). */
        private final Reference2ObjectOpenHashMap<IPatternDetails.IInput, IPatternDetails> owners =
                new Reference2ObjectOpenHashMap<>();
    }

    private record Generation(long value, PlanAnswers answers) {
    }

    /** The answers of {@code service}'s current provider generation (server thread). */
    static PlanAnswers of(ICraftingService service) {
        long generation = RecipeCache.generation(service);
        if (generation < 0) {
            return new PlanAnswers();
        }
        return CACHE.compute(service, (owner, old) -> old != null && old.value() == generation && !old.answers().full()
                ? old : new Generation(generation, new PlanAnswers())).answers();
    }

    private boolean full() {
        return size.get() > MAX_ANSWERS;
    }

    /** The facts of {@code key}, or null when not asked yet. */
    KeyFacts facts(AEKey key) {
        return keys.get(key);
    }

    /** The fuzzy craftables of {@code key}'s family in the service's order, or null when not asked yet. */
    List<AEKey> family(AEKey key) {
        return families.get(key.getPrimaryKey());
    }

    /** Whether the slot takes {@code key}, or null when not asked yet. */
    Boolean valid(IPatternDetails.IInput input, AEKey key) {
        return slots.valid.get(new SlotKey(input, key));
    }

    /** The slot's answer for the container it leaves of {@code key} ({@link #container}), or null when not asked yet. */
    Object remainder(IPatternDetails.IInput input, AEKey key) {
        return slots.remainders.get(new SlotKey(input, key));
    }

    /** The container a {@link #remainder} answer names, null for none. */
    static AEKey container(Object answer) {
        return answer == NONE ? null : (AEKey) answer;
    }

    /**
     * How many crafts {@code key} lasts in the slot (one where it leaves no worn tool it takes again), or null when not asked
     * yet.
     */
    Long uses(IPatternDetails.IInput input, AEKey key) {
        Object left = remainder(input, key);
        if (left == null) {
            return null;
        }
        AEKey worn = container(left);
        if (!wears(key, worn)) {
            return 1L;
        }
        Boolean again = valid(input, worn);
        if (again == null) {
            return null;
        }
        return again ? slots.uses.get(new Worn(key, worn)) : Long.valueOf(1L);
    }

    private static boolean wears(AEKey key, AEKey left) {
        return left != null && !left.equals(key) && left.getPrimaryKey().equals(key.getPrimaryKey());
    }

    /** Asks the slot how many crafts {@code key} lasts in it ({@link ToolUses}; server thread). */
    long askUses(ICraftingService service, IPatternDetails.IInput input, AEKey key, Level level) {
        AEKey left = askRemainder(input, key);
        if (!wears(key, left) || !askValid(service, input, left, level)) {
            return 1L;
        }
        Worn worn = new Worn(key, left);
        Long known = slots.uses.get(worn);
        return known != null ? known : keep(slots.uses, worn, ToolUses.of(input, key, left), 1);
    }

    /** Whether the questions of a calculation of {@code root} were walked already ({@link PlanWalk}). */    boolean walked(AEKey root) {
        return roots.contains(root);
    }

    void markWalked(AEKey root) {
        roots.add(root);
    }

    /** Asks the service about {@code key} (server thread). */
    KeyFacts askFacts(ICraftingService service, AEKey key) {
        KeyFacts known = keys.get(key);
        if (known != null) {
            return known;
        }
        KeyFacts facts = new KeyFacts(service.canEmitFor(key), ControlPatterns.crafting(service.getCraftingFor(key)));
        if (KeyVariants.rules().active()) {
            facts.patterns().forEach(this::own);
        }
        return keep(keys, key, facts, 1);
    }

    private void own(IPatternDetails details) {
        for (IPatternDetails.IInput input : details.getInputs()) {
            slots.owners.put(input, details);
        }
    }

    /** Asks the service for every fuzzy craftable of {@code key}'s family, in the order it tries them (server thread). */
    List<AEKey> askFamily(ICraftingService service, AEKey key) {
        List<AEKey> known = families.get(key.getPrimaryKey());
        if (known != null) {
            return known;
        }
        ObjectArrayList<AEKey> found = new ObjectArrayList<>();
        service.getFuzzyCraftable(key, candidate -> {
            found.add(candidate);
            return false;
        });
        return keep(families, key.getPrimaryKey(), List.copyOf(found), 1L + found.size());
    }

    /** Asks the slot whether it takes {@code key} in {@code service}'s network (server thread). */
    boolean askValid(ICraftingService service, IPatternDetails.IInput input, AEKey key, Level level) {
        SlotKey question = new SlotKey(input, key);
        Boolean known = slots.valid.get(question);
        if (known != null) {
            return known;
        }
        try (KeyVariants.Scope ignored = KeyVariants.rules().asking(service, slots.owners.get(input))) {
            return keep(slots.valid, question, input.isValid(key, level), 1);
        }
    }

    /** Asks the slot what container it leaves of {@code key}, null for none (server thread). */
    AEKey askRemainder(IPatternDetails.IInput input, AEKey key) {
        SlotKey question = new SlotKey(input, key);
        Object known = slots.remainders.get(question);
        if (known == null) {
            AEKey container = input.getRemainingKey(key);
            known = keep(slots.remainders, question, container == null ? NONE : container, 1);
        }
        return container(known);
    }

    /** Keeps {@code fresh} as the answer for {@code question} unless one is kept already; the answer kept. */
    private <Q, A> A keep(Map<Q, A> answers, Q question, A fresh, long weight) {
        A prior = answers.putIfAbsent(question, fresh);
        if (prior != null) {
            return prior;
        }
        size.addAndGet(weight);
        return fresh;
    }
}
