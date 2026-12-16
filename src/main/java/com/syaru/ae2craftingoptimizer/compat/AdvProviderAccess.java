package com.syaru.ae2craftingoptimizer.compat;

import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IManagedGridNode;
import appeng.api.stacks.AEKey;
import appeng.api.util.IConfigManager;
import appeng.helpers.patternprovider.PatternProviderTarget;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;
import net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogicHost;

/**
 * AdvancedAE's pattern provider ({@code AdvPatternProviderLogic}) as its bulk port reads and changes it,
 * through its own members (an invoker mixin): the gates of its {@code pushPattern}, its targets, and the
 * state a push leaves (send list and side, direction map, round robin).
 */
public interface AdvProviderAccess {
    Set<Direction> aco$advActiveSides();

    PatternProviderTarget aco$advFindAdapter(Direction side);

    /** Its {@code addToSendList}: appends to the send list (and wakes the provider) without setting a side. */
    void aco$advAppendToSendList(AEKey what, long amount);

    boolean aco$advSendStacksOut();

    void aco$advSetSendDirection(Direction side);

    void aco$advSetDirectionMap(HashMap<AEKey, Direction> map);

    int aco$advRoundRobin();

    void aco$advSetRoundRobin(int index);

    IManagedGridNode aco$advMainNode();

    AdvPatternProviderLogicHost aco$advHost();

    boolean aco$advBusy();

    boolean aco$advBlocking();

    LockCraftingMode aco$advLockReason();

    IConfigManager aco$advConfig();

    List<IPatternDetails> aco$advPatterns();

    void aco$advResetCraftingLock();

    /** Whether a crafting machine faces {@code side} (its push goes there first); not known counts as yes. */
    default boolean aco$advMachineAt(Direction side) {
        return AdvPatternProviderPorts.machineAt(aco$advHost(), side);
    }
}
