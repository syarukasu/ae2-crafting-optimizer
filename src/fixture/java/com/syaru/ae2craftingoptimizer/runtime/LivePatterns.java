package com.syaru.ae2craftingoptimizer.runtime;

import appeng.api.crafting.IPatternDetails;
import appeng.api.crafting.IPatternDetailsDecoder;
import appeng.api.crafting.PatternDetailsHelper;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;

/** Patterns of real items that decode from their definition. */
final class LivePatterns implements IPatternDetailsDecoder {
    private static final Map<AEItemKey, IPatternDetails> ENCODED = new HashMap<>();

    static {
        PatternDetailsHelper.registerDecoder(new LivePatterns());
    }

    private LivePatterns() {
    }

    /** One {@code made} of {@code amount} {@code used}, encoded on paper. */
    static IPatternDetails encoded(Item made, Item used, long amount) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("made", Item.getId(made));
        tag.putInt("of", Item.getId(used));
        AEItemKey definition = AEItemKey.of(Items.PAPER, tag);
        return ENCODED.computeIfAbsent(definition, key -> new Encoded(key, new GenericStack(AEItemKey.of(made), 1),
                new GenericStack(AEItemKey.of(used), amount)));
    }

    private record Input(AEKey what, long amount) implements IPatternDetails.IInput {
        @Override
        public GenericStack[] getPossibleInputs() {
            return new GenericStack[] {new GenericStack(what, 1)};
        }

        @Override
        public long getMultiplier() {
            return amount;
        }

        @Override
        public boolean isValid(AEKey input, Level level) {
            return what.equals(input);
        }

        @Override
        public AEKey getRemainingKey(AEKey template) {
            return null;
        }
    }

    private record Encoded(AEItemKey definition, GenericStack made, GenericStack used) implements IPatternDetails {
        @Override
        public AEItemKey getDefinition() {
            return definition;
        }

        @Override
        public IInput[] getInputs() {
            return new IInput[] {new Input(used.what(), used.amount())};
        }

        @Override
        public GenericStack[] getOutputs() {
            return new GenericStack[] {made};
        }
    }

    static AEKey key(Item item) {
        return AEItemKey.of(item);
    }

    @Override
    public boolean isEncodedPattern(ItemStack stack) {
        return ENCODED.containsKey(AEItemKey.of(stack));
    }

    @Override
    public IPatternDetails decodePattern(AEItemKey what, Level level) {
        return level == null ? null : ENCODED.get(what);
    }

    @Override
    public IPatternDetails decodePattern(ItemStack what, Level level, boolean recover) {
        return decodePattern(AEItemKey.of(what), level);
    }
}
