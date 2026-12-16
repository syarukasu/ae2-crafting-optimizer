package com.syaru.ae2craftingoptimizer.mixin;

import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.util.IConfigManager;
import appeng.helpers.patternprovider.PatternProviderTarget;
import com.syaru.ae2craftingoptimizer.compat.AdvProviderAccess;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** AdvancedAE's pattern provider's own push members, for its bulk port ({@link AdvProviderAccess}). */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic", remap = false)
public interface AdvPatternProviderAccessor extends AdvProviderAccess {
    @Override
    @Invoker("getActiveSides")
    Set<Direction> aco$advActiveSides();

    @Override
    @Invoker("findAdapter")
    PatternProviderTarget aco$advFindAdapter(Direction side);

    @Override
    @Invoker("addToSendList")
    void aco$advAppendToSendList(AEKey what, long amount);

    @Override
    @Invoker("sendStacksOut")
    boolean aco$advSendStacksOut();

    @Override
    @Accessor("sendDirection")
    void aco$advSetSendDirection(Direction side);

    @Override
    @Accessor("directionMap")
    void aco$advSetDirectionMap(HashMap<AEKey, Direction> map);

    @Override
    @Accessor("roundRobinIndex")
    int aco$advRoundRobin();

    @Override
    @Accessor("roundRobinIndex")
    void aco$advSetRoundRobin(int index);

    @Override
    @Accessor("mainNode")
    IManagedGridNode aco$advMainNode();

    @Override
    @Accessor("host")
    AdvPatternProviderLogicHost aco$advHost();

    @Override
    @Invoker("isBusy")
    boolean aco$advBusy();

    @Override
    @Invoker("isBlocking")
    boolean aco$advBlocking();

    @Override
    @Invoker("getCraftingLockedReason")
    LockCraftingMode aco$advLockReason();

    @Override
    @Invoker("getConfigManager")
    IConfigManager aco$advConfig();

    @Override
    @Invoker("getAvailablePatterns")
    List<IPatternDetails> aco$advPatterns();

    @Override
    @Invoker("resetCraftingLock")
    void aco$advResetCraftingLock();
}
