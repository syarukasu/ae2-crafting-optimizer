package com.syaru.ae2craftingoptimizer.runtime.bulk;

import appeng.api.config.Actionable;
import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.blockentity.crafting.IMolecularAssemblerSupportedPattern;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import com.syaru.ae2craftingoptimizer.runtime.target.CopyInputs;
import com.syaru.ae2craftingoptimizer.runtime.target.SplitTarget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * Whether AE2's pattern provider would take one copy of a pattern now, asked as its {@code pushPattern} goes through its
 * gates and sides, with nothing pushed. For diagnostics alone: no push asks here. Server thread only.
 */
public final class ProviderProbe {
    private static final String ASSEMBLER = "appeng.blockentity.crafting.MolecularAssemblerBlockEntity";

    private ProviderProbe() {
    }

    /** What a provider, or one side of it, says; of several sides the last in this order counts. */
    public enum Answer {
        /** Its node is not active: no power or no channel. */
        OFFLINE,
        /** No side has room for some of every input. */
        FULL,
        /** It still holds an earlier push's remainder, is locked, or blocks for a machine that holds inputs. */
        BUSY,
        /** It does not say. */
        UNKNOWN,
        TAKES;

        public Answer or(Answer other) {
            return compareTo(other) >= 0 ? this : other;
        }
    }

    public static Answer ask(PatternProviderLogic logic, IPatternDetails details, CopyInputs copy) {
        if (!(logic instanceof ProviderAccess access)) {
            return Answer.UNKNOWN;
        }
        if (!access.aco$mainNode().isActive()) {
            return Answer.OFFLINE;
        }
        if (logic.isBusy() || logic.getCraftingLockedReason() != LockCraftingMode.NONE) {
            return Answer.BUSY;
        }
        Answer found = Answer.FULL;
        for (Direction side : access.aco$activeSides()) {
            found = found.or(side(logic, access, side, details, copy));
        }
        return found;
    }

    private static Answer side(PatternProviderLogic logic, ProviderAccess access, Direction side, IPatternDetails details,
            CopyInputs copy) {
        BlockEntity host = access.aco$host().getBlockEntity();
        if (!loaded(host, side)) {
            return Answer.UNKNOWN;
        }
        ICraftingMachine machine = machine(host, side);
        if (machine != null && machine.acceptsPlans()) {
            return machine(machine, details);
        }
        PatternProviderTarget target = details.supportsPushInputsToExternalInventory() ? access.aco$findAdapter(side) : null;
        if (target == null) {
            return Answer.FULL;
        }
        boolean blocked = logic.isBlocking() && target.containsPatternInput(access.aco$patternInputs());
        return blocked ? Answer.BUSY : target(target, details, copy);
    }

    private static Answer target(PatternProviderTarget target, IPatternDetails details, CopyInputs copy) {
        boolean takes = target instanceof SplitTarget split && split.splits(details) ? split.takes(copy) : takes(target, copy);
        return takes ? Answer.TAKES : Answer.FULL;
    }

    /** A free assembler takes what it can assemble and nothing else; another mod's machine does not say. */
    private static Answer machine(ICraftingMachine machine, IPatternDetails details) {
        if (!ASSEMBLER.equals(machine.getClass().getName())) {
            return Answer.UNKNOWN;
        }
        return details instanceof IMolecularAssemblerSupportedPattern ? Answer.TAKES : Answer.FULL;
    }

    /** AE2's {@code adapterAcceptsAll}: whether {@code target} takes some of every input. */
    public static boolean takes(PatternProviderTarget target, CopyInputs copy) {
        for (int i = 0; i < copy.size(); i++) {
            if (target.insert(copy.key(i), copy.amount(i), Actionable.SIMULATE) <= 0L) {
                return false;
            }
        }
        return true;
    }

    /** Whether the block on side {@code side} is one the provider pushes into. */
    public static boolean faces(ProviderAccess access, Direction side) {
        BlockEntity host = access.aco$host().getBlockEntity();
        return loaded(host, side) && (machine(host, side) != null || access.aco$findAdapter(side) != null);
    }

    private static boolean loaded(BlockEntity host, Direction side) {
        Level level = host.getLevel();
        return level != null && level.isLoaded(host.getBlockPos().relative(side));
    }

    private static ICraftingMachine machine(BlockEntity host, Direction side) {
        Level level = host.getLevel();
        BlockPos pos = host.getBlockPos().relative(side);
        return ICraftingMachine.of(level, pos, side.getOpposite(), level.getBlockEntity(pos));
    }
}
