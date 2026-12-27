package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectOpenHashSet;
import java.util.ArrayDeque;

/**
 * The questions a calculation of a key will ask, put ahead on the server thread ({@link PlanWorld}), once per
 * provider generation and key. The recipe graph ({@link RecipeDiscovery}) makes a node for each slot's primary input
 * or for a fuzzy craftable the slot takes ({@code findCraftedStack}), expands the patterns of every node the network
 * does not emit, and takes a slot's substitutes from every key of its possible inputs' families that the stock holds,
 * that a pattern makes or that a slot leaves as a container ({@link RecipeLedger}). The walk asks the same questions
 * of each such node, pattern and slot. A question it leaves out (a key the stock gains later) is answered when a
 * plan meets it.
 */
final class PlanWalk {
    private final PlanWorld world;
    private final ArrayDeque<AEKey> queue = new ArrayDeque<>();
    private final ObjectOpenHashSet<Object> seen = new ObjectOpenHashSet<>();
    private final ObjectArrayList<IPatternDetails.IInput> slots = new ObjectArrayList<>();
    private final Object2ObjectOpenHashMap<Object, ObjectArrayList<AEKey>> made = new Object2ObjectOpenHashMap<>();

    private PlanWalk(PlanWorld world) {
        this.world = world;
    }

    /** Asks every question of a calculation of {@code root} (server thread). */
    static void walk(PlanWorld world, AEKey root) {
        PlanWalk walk = new PlanWalk(world);
        walk.enqueue(root);
        while (!walk.queue.isEmpty()) {
            walk.node(walk.queue.poll());
        }
        for (IPatternDetails.IInput input : walk.slots) {
            walk.templates(input);
        }
    }

    private void enqueue(AEKey key) {
        if (seen.add(key)) {
            queue.add(key);
        }
    }

    private void node(AEKey key) {
        PlanAnswers.KeyFacts facts = world.askFacts(key);
        if (facts.emits()) {
            return;
        }
        for (IPatternDetails details : facts.patterns()) {
            if (seen.add(details)) {
                pattern(details);
            }
        }
    }

    private void pattern(IPatternDetails details) {
        for (GenericStack output : details.getOutputs()) {
            made(output.what());
        }
        for (IPatternDetails.IInput input : details.getInputs()) {
            slot(input);
        }
    }

    /** The slot's node: its primary input, or a fuzzy craftable of a possible input that the slot takes. */
    private void slot(IPatternDetails.IInput input) {
        GenericStack[] possible = input.getPossibleInputs();
        if (possible.length == 0 || !seen.add(input)) {
            return;
        }
        slots.add(input);
        AEKey primary = possible[0].what();
        enqueue(primary);
        made(world.askRemainder(input, primary));
        world.askUses(input, primary);
        for (GenericStack stack : possible) {
            for (AEKey candidate : world.askFamily(stack.what())) {
                craftable(input, candidate);
            }
        }
    }

    private void craftable(IPatternDetails.IInput input, AEKey candidate) {
        if (world.askValid(input, candidate)) {
            enqueue(candidate);
            made(world.askRemainder(input, candidate));
            world.askUses(input, candidate);
        }
    }

    /** The slot's templates: each possible input and every key of its family the stock holds or a pattern makes. */
    private void templates(IPatternDetails.IInput input) {
        for (GenericStack stack : input.getPossibleInputs()) {
            world.askTemplates(input, stack.what());
            ObjectArrayList<AEKey> family = made.get(stack.what().getPrimaryKey());
            for (int i = 0; family != null && i < family.size(); i++) {
                world.askTemplate(input, family.get(i));
            }
        }
    }

    private void made(AEKey key) {
        if (key != null) {
            made.computeIfAbsent(key.getPrimaryKey(), primary -> new ObjectArrayList<>()).add(key);
        }
    }
}
