package com.syaru.ae2craftingoptimizer.compat.gtceu;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.api.stacks.KeyCounter;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.runtime.bulk.PatternProviderPorts;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.SplitTarget;
import com.syaru.ae2craftingoptimizer.v3.core.AmountMath;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.BitSet;
import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;

/**
 * A GTCEu machine with several input tanks beside a pattern provider ({@link GtTanks}). A craft with more of a fluid than
 * one tank holds, but not more than all of them, goes into as many as it needs, once all of it has room ({@link
 * #begins}): AE2 alone fills one tank, keeps the rest in the provider for good, and the machine never starts. Made for one
 * push.
 */
public final class GtSplitTarget implements SplitTarget {
    private final PatternProviderTarget plain;
    private final GtTanks tanks;
    /** The machine's item slots on the face pushed into; null without any. */
    private final IItemHandler slots;
    /** The push under way goes into several tanks. */
    private boolean splitting;

    GtSplitTarget(PatternProviderTarget plain, GtTanks tanks, IItemHandler slots) {
        this.plain = plain;
        this.tanks = tanks;
        this.slots = slots;
    }

    /** {@code plain}, AE2's adapter on side {@code side} of {@code provider}, or this over it for such a machine. */
    public static PatternProviderTarget of(PatternProviderTarget plain, BlockEntity provider, Direction side) {
        Level level = plain == null ? null : provider.getLevel();
        BlockEntity block = level == null ? null : level.getBlockEntity(provider.getBlockPos().relative(side));
        GtTanks tanks = block == null ? null : GtTanks.of(block, side.getOpposite());
        return tanks == null ? plain : new GtSplitTarget(plain, tanks, slots(block, side.getOpposite()));
    }

    private static IItemHandler slots(BlockEntity block, Direction face) {
        LazyOptional<IItemHandler> slots = block.getCapability(ForgeCapabilities.ITEM_HANDLER, face);
        return slots.isPresent() ? slots.orElseThrow(IllegalStateException::new) : null;
    }

    @Override
    public PatternProviderTarget plain() {
        return plain;
    }

    /**
     * {@inheritDoc} Of several crafts that ExtendedAE Plus pushes as one, the size of one decides: a recipe that fits a
     * tank is pushed as ever.
     */
    @Override
    public boolean splits(IPatternDetails details) {
        return details != null && tooSmall(PatternProviderPorts.listed(details)) && tanks.hold(copy(details), true);
    }

    private boolean tooSmall(IPatternDetails details) {
        for (IPatternDetails.IInput input : details.getInputs()) {
            GenericStack first = input.getPossibleInputs()[0];
            if (first.what() instanceof AEFluidKey key && tanks.tooSmall(key, amount(input))) {
                return true;
            }
        }
        return false;
    }

    private static long amount(IPatternDetails.IInput input) {
        return AmountMath.saturatingMultiply(input.getPossibleInputs()[0].amount(), input.getMultiplier());
    }

    private static CopyInputs copy(IPatternDetails details) {
        CopyInputs copy = new CopyInputs();
        for (IPatternDetails.IInput input : details.getInputs()) {
            copy.add(input.getPossibleInputs()[0].what(), amount(input));
        }
        return copy;
    }

    private static CopyInputs copy(KeyCounter[] inputs) {
        CopyInputs copy = new CopyInputs();
        for (KeyCounter slot : inputs) {
            for (Object2LongMap.Entry<AEKey> input : slot) {
                copy.add(input.getKey(), input.getLongValue());
            }
        }
        return copy;
    }

    /** Begins the push of a craft that {@link #splits}: whether all of it has room, so that nothing is left over. */
    public boolean begins(KeyCounter[] inputs) {
        splitting = takes(copy(inputs));
        return splitting;
    }

    @Override
    public boolean takes(CopyInputs copy) {
        return tanks.hold(copy, false) && othersFit(copy);
    }

    /** Whether everything but the fluids has room as well: items beside each other, as they go in slot by slot. */
    private boolean othersFit(CopyInputs copy) {
        BitSet given = new BitSet();
        for (int i = 0; i < copy.size(); i++) {
            if (!fits(copy.key(i), copy.amount(i), given)) {
                return false;
            }
        }
        return true;
    }

    private boolean fits(AEKey key, long amount, BitSet given) {
        if (key instanceof AEItemKey item && slots != null) {
            return itemFits(item, amount, given);
        }
        return key instanceof AEFluidKey || plain.insert(key, amount, Actionable.SIMULATE) >= amount;
    }

    /** Room for {@code amount} of {@code item} in slot order; the empty slots it takes are {@code given}. */
    private boolean itemFits(AEItemKey item, long amount, BitSet given) {
        ItemStack rest = item.toStack((int) Math.min(amount, Integer.MAX_VALUE));
        for (int slot = 0; slot < slots.getSlots() && !rest.isEmpty(); slot++) {
            int before = rest.getCount();
            rest = given.get(slot) ? rest : slots.insertItem(slot, rest, true);
            if (rest.getCount() < before && slots.getStackInSlot(slot).isEmpty()) {
                given.set(slot);
            }
        }
        return rest.isEmpty() && amount <= Integer.MAX_VALUE;
    }

    /** AE2's own insert, but for the fluids of a craft {@link #begins} let in. */
    @Override
    public long insert(AEKey what, long amount, Actionable mode) {
        boolean spread = splitting && mode == Actionable.MODULATE;
        return spread && what instanceof AEFluidKey fluid ? tanks.fill(fluid, amount) : plain.insert(what, amount, mode);
    }

    @Override
    public boolean containsPatternInput(Set<AEKey> patternInputs) {
        return plain.containsPatternInput(patternInputs);
    }
}
