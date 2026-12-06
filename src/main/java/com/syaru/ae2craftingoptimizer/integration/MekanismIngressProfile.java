package com.syaru.ae2craftingoptimizer.integration;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

/** The optional startup verifier belongs to the system loader, outside the mod layer. */
public final class MekanismIngressProfile {
    private static final String[] CORE = {
        "appeng.helpers.patternprovider.PatternProviderLogic",
        "appeng.helpers.patternprovider.PatternProviderTargetCache",
        "appeng.helpers.patternprovider.PatternProviderTargetCache$1",
        "appeng.crafting.pattern.AEProcessingPattern",
        "appeng.api.stacks.AEItemKey",
        "appeng.api.stacks.KeyCounter",
        "appeng.me.storage.CompositeStorage",
        "appeng.me.storage.ExternalStorageFacade",
        "appeng.me.storage.ExternalStorageFacade$ItemHandlerFacade",
        "mekanism.common.capabilities.holder.ConfigHolder",
        "mekanism.common.capabilities.holder.slot.ConfigInventorySlotHolder",
        "mekanism.common.capabilities.proxy.ProxyItemHandler",
        "mekanism.common.capabilities.proxy.ProxyHandler",
        "mekanism.common.capabilities.resolver.manager.CapabilityHandlerManager",
        "mekanism.common.capabilities.resolver.manager.ItemHandlerManager",
        "mekanism.api.inventory.IMekanismInventory",
        "mekanism.common.tile.base.TileEntityMekanism",
        "mekanism.common.tile.component.config.slot.BaseSlotInfo",
        "mekanism.common.tile.component.config.slot.InventorySlotInfo",
        "mekanism.common.inventory.slot.BasicInventorySlot",
        "net.minecraft.world.item.ItemStack",
        "net.minecraftforge.items.ItemHandlerHelper"
    };
    private static final Agent AGENT = Agent.find();
    private static volatile boolean coreVerified;

    private MekanismIngressProfile() {}

    public static boolean active() {
        if (AGENT == null) return false;
        try {
            return (boolean) AGENT.active.invokeExact();
        } catch (Throwable failure) {
            return false;
        }
    }

    public static boolean hasProof() {
        if (!enabled("single")) return false;
        if (!coreVerified) {
            for (String name : CORE) {
                if (!verifiedName(name)) return false;
            }
            coreVerified = true;
        }
        return true;
    }

    public static boolean enabled(String option) {
        if (AGENT == null) return false;
        try {
            return (boolean) AGENT.enabled.invokeExact(option);
        } catch (Throwable failure) {
            return false;
        }
    }

    public static boolean verified(Class<?> type) {
        if (AGENT == null) return false;
        try {
            return (boolean) AGENT.type.invokeExact(type);
        } catch (Throwable failure) {
            return false;
        }
    }

    public static boolean verifiedName(String name) {
        if (AGENT == null) return false;
        try {
            return (boolean) AGENT.name.invokeExact(name);
        } catch (Throwable failure) {
            return false;
        }
    }

    private record Agent(MethodHandle active, MethodHandle enabled, MethodHandle name, MethodHandle type) {
        private static Agent find() {
            try {
                var agent = Class.forName("com.syaru.aco.launcher.IngressAgent", false, ClassLoader.getSystemClassLoader());
                var lookup = MethodHandles.publicLookup();
                var stringTest = MethodType.methodType(boolean.class, String.class);
                return new Agent(lookup.findStatic(agent, "active", MethodType.methodType(boolean.class)),
                        lookup.findStatic(agent, "enabled", stringTest),
                        lookup.findStatic(agent, "verified", stringTest),
                        lookup.findStatic(agent, "verified", MethodType.methodType(boolean.class, Class.class)));
            } catch (ReflectiveOperationException | LinkageError | RuntimeException unavailable) {
                return null;
            }
        }
    }
}
