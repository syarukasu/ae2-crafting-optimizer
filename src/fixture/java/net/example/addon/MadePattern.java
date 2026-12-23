package net.example.addon;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import net.minecraft.world.level.Level;

/** {@code times} crafts of {@code encoded} as one, with its definition, as add-ons plan large orders (ExtendedAE Plus). */
public record MadePattern(IPatternDetails encoded, long times) implements IPatternDetails {
    @Override
    public AEItemKey getDefinition() {
        return encoded.getDefinition();
    }

    @Override
    public IInput[] getInputs() {
        IInput[] once = encoded.getInputs();
        IInput[] made = new IInput[once.length];
        for (int i = 0; i < once.length; i++) {
            made[i] = new MadeInput(once[i], times);
        }
        return made;
    }

    @Override
    public GenericStack[] getOutputs() {
        GenericStack[] once = encoded.getOutputs();
        GenericStack[] made = new GenericStack[once.length];
        for (int i = 0; i < once.length; i++) {
            made[i] = new GenericStack(once[i].what(), once[i].amount() * times);
        }
        return made;
    }

    private record MadeInput(IInput once, long times) implements IInput {
        @Override
        public GenericStack[] getPossibleInputs() {
            return once.getPossibleInputs();
        }

        @Override
        public long getMultiplier() {
            return once.getMultiplier() * times;
        }

        @Override
        public boolean isValid(AEKey input, Level level) {
            return once.isValid(input, level);
        }

        @Override
        public AEKey getRemainingKey(AEKey template) {
            return once.getRemainingKey(template);
        }
    }
}
