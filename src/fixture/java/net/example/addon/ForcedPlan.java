package net.example.addon;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import java.util.Map;

/** An add-on's own kind of plan: {@code plan}, started although it lacks {@code byHand}, which a player brings. */
public record ForcedPlan(ICraftingPlan plan, KeyCounter byHand) implements ICraftingPlan {
    @Override
    public GenericStack finalOutput() {
        return plan.finalOutput();
    }

    @Override
    public long bytes() {
        return plan.bytes();
    }

    @Override
    public boolean simulation() {
        return false;
    }

    @Override
    public boolean multiplePaths() {
        return plan.multiplePaths();
    }

    @Override
    public KeyCounter usedItems() {
        return plan.usedItems();
    }

    @Override
    public KeyCounter emittedItems() {
        return plan.emittedItems();
    }

    @Override
    public KeyCounter missingItems() {
        return new KeyCounter();
    }

    @Override
    public Map<IPatternDetails, Long> patternTimes() {
        return plan.patternTimes();
    }
}
