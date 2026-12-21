package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEKey;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.api.ProviderAccess;
import java.util.Set;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** M4: the pattern provider's own target search, send list and host, for bulk replay. */
@Mixin(value = PatternProviderLogic.class, remap = false)
public interface PatternProviderAccessor extends ProviderAccess {
    @Override
    @Invoker("getActiveSides")
    Set<Direction> aco$activeSides();

    @Override
    @Invoker("findAdapter")
    PatternProviderTarget aco$findAdapter(Direction side);

    @Override
    @Invoker("addToSendList")
    void aco$appendToSendList(AEKey what, long amount);

    @Override
    @Accessor("host")
    PatternProviderLogicHost aco$host();

    @Override
    @Invoker("isBusy")
    boolean aco$sendsPending();

    @Override
    @Accessor("sendDirection")
    Direction aco$sendDirection();

    @Override
    @Accessor("sendDirection")
    void aco$setSendDirection(Direction side);

    @Override
    @Accessor("mainNode")
    IManagedGridNode aco$mainNode();

    @Override
    @Invoker("sendStacksOut")
    boolean aco$sendStacksOut();

    @Override
    @Accessor("roundRobinIndex")
    int aco$roundRobin();

    @Override
    @Accessor("roundRobinIndex")
    void aco$setRoundRobin(int index);

    @Override
    @Invoker("onPushPatternSuccess")
    void aco$onPushPatternSuccess(IPatternDetails details);

    @Override
    @Accessor("patternInputs")
    Set<AEKey> aco$patternInputs();
}
