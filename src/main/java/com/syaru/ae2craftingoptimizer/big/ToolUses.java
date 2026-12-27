package com.syaru.ae2craftingoptimizer.big;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import net.minecraft.world.item.ItemStack;

/**
 * How many crafts one tool lasts in a slot: a craft leaves the tool worn ({@code getRemainingKey}), and the slot takes it
 * again until it breaks, as AE2's calculation and its CPU go on with it. The first uses are asked one by one; of a tool
 * that lasts longer, and wears as much each time, those in between are counted by its damage, and its last ones asked
 * again. What cannot be told so (a tool that is broken by then) counts for as many uses as were asked. Server thread only, as
 * every question to a pattern.
 */
final class ToolUses {
    /** The most uses asked one by one from either end. */
    private static final int ASKED = 32;
    /** The uses before a tool should break from which they are asked again. */
    private static final int LAST = 4;
    private final IPatternDetails.IInput input;
    private final AEKey tool;

    private ToolUses(IPatternDetails.IInput input, AEKey tool) {
        this.input = input;
        this.tool = tool;
    }

    /** The crafts {@code tool} lasts in {@code input}, whose first leaves {@code worn}, the same tool. */
    static long of(IPatternDetails.IInput input, AEKey tool, AEKey worn) {
        return new ToolUses(input, tool).count(damage(worn) - damage(tool));
    }

    private long count(long wear) {
        AEKey now = tool;
        for (int uses = 1; uses <= ASKED; uses++) {
            AEKey next = next(now);
            if (next == null) {
                return uses;
            }
            if (wear <= 0 || damage(next) - damage(now) != wear) {
                return uses(now, uses);
            }
            now = next;
        }
        return far(wear);
    }

    /** The uses of a tool that wears unevenly: {@code uses} before {@code from}, and those asked from there on. */
    private long uses(AEKey from, int uses) {
        int asked = uses;
        for (AEKey now = next(from); now != null && asked < ASKED; now = next(now)) {
            asked++;
        }
        return asked;
    }

    /** The uses of a tool that wears by {@code wear} each time and lasts longer than was asked. */
    private long far(long wear) {
        long whole = (most(tool) - damage(tool) + wear - 1) / wear;
        if (whole <= ASKED) {
            return ASKED;
        }
        if (!(tool instanceof AEItemKey item)) {
            return whole;
        }
        long before = whole - LAST;
        ItemStack stack = item.toStack();
        stack.setDamageValue((int) (damage(tool) + before * wear));
        AEKey near = AEItemKey.of(stack);
        boolean there = near != null && damage(near) == damage(tool) + before * wear;
        long rest = there ? uses(near, 1) : 1;
        return rest > 1 ? before + rest : ASKED;
    }

    /** What a craft leaves of {@code now}, where it is the tool still; else null. */
    private AEKey next(AEKey now) {
        AEKey left = input.getRemainingKey(now);
        return left != null && !left.equals(now) && left.getPrimaryKey().equals(tool.getPrimaryKey()) ? left : null;
    }

    private static long damage(AEKey key) {
        return key instanceof AEItemKey item ? item.toStack().getDamageValue() : key.getFuzzySearchValue();
    }

    private static long most(AEKey key) {
        return key instanceof AEItemKey item ? item.toStack().getMaxDamage() : key.getFuzzySearchMaxValue();
    }
}